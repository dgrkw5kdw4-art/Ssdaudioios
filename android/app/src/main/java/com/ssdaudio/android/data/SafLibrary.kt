package com.ssdaudio.android.data

import com.ssdaudio.android.core.ScanTick

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.ssdaudio.android.core.CachedTrack
import com.ssdaudio.android.core.IndexCacheCodec
import com.ssdaudio.android.core.IncrementalScanBuilder
import com.ssdaudio.android.core.LibraryIndexCache
import com.ssdaudio.android.core.SSD_ROOT_FOLDER_PATH
import com.ssdaudio.android.core.ScanBuilder
import com.ssdaudio.android.core.ScannedFile
import com.ssdaudio.android.core.ScanOutcome
import com.ssdaudio.android.core.SkippedFile
import com.ssdaudio.android.core.TrackItem
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer

/** 메타데이터 태그 읽기 결과. [failed] 는 파일 손상·접근 오류로 읽기 자체가 실패한 경우 */
data class TagReadResult(
    val artist: String?,
    val failed: Boolean = false
)

/** 현재 재생 곡 1곡의 앨범 커버. [bytes] 는 알림창/잠금화면(MediaItem artworkData)용, [bitmap] 은 화면 표시용. */
data class ArtworkData(
    val bytes: ByteArray?,
    val bitmap: Bitmap?
)

/**
 * SAF(Storage Access Framework) 외장 SSD 폴더 접근.
 * - ACTION_OPEN_DOCUMENT_TREE 로 받은 tree URI 의 영속 권한을 보관하고,
 *   다음 실행부터는 DocumentFile/파일 앱을 거치지 않고 자동으로 같은 트리를 연다.
 * - 스캔은 DocumentsContract.buildChildDocumentsUriUsingTree 로 폴더별 자식을 직접 조회해
 *   DocumentFile 래퍼보다 가볍고 빠르게 동작한다.
 * - 0바이트·접근 불가 파일은 스캔을 중단하지 않고 건너뛰어 [SkippedFile] 로 기록한다.
 */
class SafLibrary(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savedTreeUri(): Uri? = prefs.getString(KEY_TREE_URI, null)?.let { raw ->
        runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveTreeUri(uri: Uri) {
        prefs.edit().putString(KEY_TREE_URI, uri.toString()).apply()
    }

    fun clearTreeUri() {
        prefs.edit().remove(KEY_TREE_URI).apply()
    }

    fun hasPersistedPermission(treeUri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission }

    fun takePersistablePermission(treeUri: Uri): Boolean = try {
        // SSD 루트에 SSDAudio_library.json 을 쓰기 위해 읽기+쓰기 권한을 모두 영속화한다.
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        true
    } catch (e: SecurityException) {
        // 일부 제공자는 읽기 권한만 영속화할 수 있다. (읽기 전용 SSD 도 정상 동작)
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        } catch (e2: SecurityException) {
            false
        }
    }

    /** 읽기 외에 쓰기 권한이 영속화되어 있는지 (읽기 전용으로 연결된 SSD 구분용) */
    fun hasWritePermission(treeUri: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }

    fun rootDocumentId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    fun buildDocumentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    /** 폴더 문서의 마지막 수정 시각(ms). 증분 재스캔 판단에 쓴다. */
    private fun queryDocumentLastModified(treeUri: Uri, documentId: String): Long? = runCatching {
        val docUri = buildDocumentUri(treeUri, documentId)
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull()

    /** 캐시를 표시용으로 느슨하게 읽는다. (SSD 마운트 전에도 tree URI 로 캐시를 찾을 수 있다) */
    fun loadCacheForDisplay(treeUri: Uri): LibraryIndexCache? = runCatching {
        val file = indexCacheFile()
        if (!file.exists()) return null
        val cache = IndexCacheCodec.decode(file.readText(Charsets.UTF_8)) ?: return null
        if (cache.rootTreeUri == treeUri.toString()) return cache
        val treeDocId = runCatching { rootDocumentId(treeUri) }.getOrDefault("")
        val sameDoc = cache.rootDocId.isNotEmpty() && cache.rootDocId == treeDocId
        if (sameDoc) cache else null
    }.getOrNull()

    // MARK: - SSD 루트 공용 라이브러리 파일 (SSDAudio_library.json)

    /** SSD 루트(최상위 폴더)에서 [displayName] 파일의 문서 ID 를 찾는다. */
    private fun findRootChildDocId(treeUri: Uri, displayName: String): String? = runCatching {
        val rootDocId = rootDocumentId(treeUri)
        val children = queryChildren(treeUri, rootDocId) ?: return null
        children.firstOrNull { it.name == displayName }?.docId
    }.getOrNull()

    /** SSD 루트의 [displayName] 텍스트 파일을 읽는다. 파일이 없거나 접근 불가면 null. */
    fun readRootTextFile(treeUri: Uri, displayName: String): String? = runCatching {
        val docId = findRootChildDocId(treeUri, displayName) ?: return null
        val docUri = buildDocumentUri(treeUri, docId)
        context.contentResolver.openInputStream(docUri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    /**
     * SSD 루트의 [displayName] 텍스트 파일을 갱신한다. 없으면 새로 만든다.
     * 읽기 전용 SSD·권한 없음·USB 분리·용량 부족 등 어떤 실패에도 예외 없이 false 를 돌려준다.
     */
    fun writeRootTextFile(treeUri: Uri, displayName: String, content: String): Boolean =
        writeRootJsonFile(treeUri, displayName) { writer -> writer.write(content) }

    /**
     * SSD 루트의 JSON 파일을 [write] 로 흘려 쓴다. (문자열 전체를 메모리에 만들지 않음)
     * 쓰기 권한 없음(SecurityException), 생성 실패(null), USB 분리(IOException),
     * 메모리 부족(OOM)까지 모두 false 로 돌려줘 스캔 완료 직후 앱이 꺼지는 일을 막는다.
     */
    fun writeRootJsonFile(treeUri: Uri, displayName: String, write: (Writer) -> Unit): Boolean = try {
        val rootDocId = rootDocumentId(treeUri)
        var docId = findRootChildDocId(treeUri, displayName)
        if (docId == null) {
            val parentUri = buildDocumentUri(treeUri, rootDocId)
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                "application/json",
                displayName
            ) ?: return false
            docId = DocumentsContract.getDocumentId(created)
        }
        val docUri = buildDocumentUri(treeUri, docId)
        var written = false
        try {
            context.contentResolver.openOutputStream(docUri, "wt")?.use { raw ->
                val w = BufferedWriter(OutputStreamWriter(raw, Charsets.UTF_8), 64 * 1024)
                write(w)
                w.flush()
                written = true
            }
        } catch (e: Exception) {
            written = false
        } catch (e: OutOfMemoryError) {
            written = false
        }
        if (!written) {
            try {
                context.contentResolver.openOutputStream(docUri, "w")?.use { raw ->
                    val w = BufferedWriter(OutputStreamWriter(raw, Charsets.UTF_8), 64 * 1024)
                    write(w)
                    w.flush()
                    written = true
                }
            } catch (e: Exception) {
                written = false
            } catch (e: OutOfMemoryError) {
                written = false
            }
        }
        written
    } catch (t: Throwable) {
        false
    }

    fun rootName(treeUri: Uri): String {
        val queried = runCatching {
            val docUri = buildDocumentUri(treeUri, rootDocumentId(treeUri))
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        val segment = treeUri.lastPathSegment ?: return "SSD"
        return segment.substringAfterLast(':').ifBlank { segment }
    }

    /** 루트 문서를 실제로 조회해 SSD가 접근 가능한 상태인지 확인한다. (캐시 우선 연결에서도 이 1회 조회만 수행) */
    fun checkRootAccessible(treeUri: Uri): Boolean = runCatching {
        val docUri = buildDocumentUri(treeUri, rootDocumentId(treeUri))
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null, null, null
        )?.use { cursor -> cursor.moveToFirst() && cursor.getString(0) != null } ?: false
    }.getOrDefault(false)

    // MARK: - 로컬 인덱스 캐시 (library_index_v1.json)

    fun indexCacheFile(): File {
        val dir = File(context.filesDir, INDEX_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, INDEX_FILE_NAME)
    }

    fun loadCache(treeUri: Uri, currentRootName: String): LibraryIndexCache? = runCatching {
        val file = indexCacheFile()
        if (!file.exists()) return null
        val cache = IndexCacheCodec.decode(file.readText(Charsets.UTF_8)) ?: return null
        val treeDocId = runCatching { rootDocumentId(treeUri) }.getOrDefault("")
        val sameTree = cache.rootTreeUri == treeUri.toString()
        val sameDoc = cache.rootDocId.isNotEmpty() && cache.rootDocId == treeDocId && cache.rootName == currentRootName
        if (sameTree || sameDoc) cache else null
    }.getOrNull()

    /**
     * 로컬 인덱스 캐시를 임시 파일에 스트리밍으로 기록한 뒤 원자적으로 교체한다.
     * 수십만 곡에서 문자열 encode 로 인한 OOM 이 나지 않도록 BufferedWriter 로 흘려 쓰고,
     * 실패(IOException·OOM 등)해도 앱이 꺼지지 않게 조용히 넘긴다. 성공 여부를 반환한다.
     */
    fun saveCache(cache: LibraryIndexCache): Boolean = runCatching {
        val file = indexCacheFile()
        val tmp = File(file.parentFile, file.name + ".tmp")
        BufferedWriter(
            OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8),
            64 * 1024
        ).use { writer -> IndexCacheCodec.writeTo(writer, cache) }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        true
    }.getOrDefault(false)

    /** 캐시의 상대 경로 + 문서 ID 로 재스캔 없이 TrackItem 목록을 즉시 복원한다.
     *  SSDAudio_index.json 에서 복원한 캐시처럼 docId 가 비어 있으면 uri 를 비워 두고,
     *  재생 시점에 상대 경로로 DocumentFile URI 를 찾는다. ([resolveDocumentId]) */
    fun restoreTracks(cache: LibraryIndexCache, treeUri: Uri): List<TrackItem> =
        cache.tracks.map { cached: CachedTrack ->
            val docId = cached.docId
            TrackItem(
                id = cached.id,
                uri = if (docId.isEmpty()) "" else buildDocumentUri(treeUri, docId).toString(),
                name = cached.name,
                title = cached.title,
                folderPath = cached.folderPath,
                ext = cached.ext,
                lrcUri = cached.lrcDocId?.takeIf { it.isNotEmpty() }?.let {
                    buildDocumentUri(treeUri, it).toString()
                },
                lrcLines = emptyList(),
                artist = cached.artist?.takeIf { it.isNotBlank() },
                lrcRelPath = cached.lrcRelPath?.takeIf { it.isNotEmpty() }
            )
        }

    // MARK: - 상대 경로 → SAF 문서 URI 안전 폴백 (SSDAudio_index.json 에서 복원한 곡 재생용)

    // 상대 경로별 문서 ID 캐시 (한 번 찾은 경로·폴더는 다시 트리를 탐색하지 않는다)
    private val docIdByRelPath = HashMap<String, String>()
    // 부모 문서 ID별 자식 이름 → 문서 ID 캐시 (형제 곡 조회를 O(1) 로)
    private val childDocIdByParent = HashMap<String, Map<String, String>>()

    /**
     * SSD 루트 기준 상대 경로(예: "가요/김광석/서른즈음에.mp3")로 SAF 문서 ID 를 찾는다.
     * SSDAudio_index.json 에는 문서 ID 가 없으므로 재생·가사 로드 시점에 이 함수로 DocumentFile URI 를 찾아 캐싱한다.
     * 파일이 없거나 접근할 수 없으면 null. (반드시 백그라운드 스레드에서 호출)
     */
    fun resolveDocumentId(treeUri: Uri, relativePath: String): String? {
        val clean = relativePath.trim('/')
        if (clean.isEmpty()) return null
        val treeKey = treeUri.toString()
        val pathKey = "$treeKey::$clean"
        docIdByRelPath[pathKey]?.let { return it }
        val rootDocId = runCatching { rootDocumentId(treeUri) }.getOrNull() ?: return null
        var parentDocId = rootDocId
        var parentRel = ""
        val parts = clean.split('/')
        for ((i, part) in parts.withIndex()) {
            val childrenKey = "$treeKey::$parentDocId"
            val children = childDocIdByParent[childrenKey] ?: runCatching {
                queryChildren(treeUri, parentDocId)?.associate { it.name to it.docId }
            }.getOrNull()?.also { map ->
                // 너무 커지지 않게 폴더 수만큼만 유지한다. (경로 탐색 중 방문한 폴더 단위)
                if (childDocIdByParent.size < MAX_RESOLVED_FOLDER_CACHE) childDocIdByParent[childrenKey] = map
            }
            val docId = children?.get(part) ?: return null
            val rel = if (parentRel.isEmpty()) part else "$parentRel/$part"
            if (docIdByRelPath.size < MAX_RESOLVED_PATH_CACHE) docIdByRelPath["$treeKey::$rel"] = docId
            if (i == parts.lastIndex) return docId
            parentDocId = docId
            parentRel = rel
        }
        return null
    }

    fun documentUriString(treeUri: Uri, docId: String): String =
        buildDocumentUri(treeUri, docId).toString()

    /**
     * 백그라운드 아티스트 태그 인덱싱용: MediaMetadataRetriever 로 Artist/AlbumArtist 를 읽는다.
     * 손상된 파일·접근 오류는 예외를 삼키고 [TagReadResult.failed] = true 로 돌려준다.
     */
    fun readArtistTag(uriString: String): TagReadResult {
        if (uriString.isBlank()) return TagReadResult(null, failed = true)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                .orEmpty()
            if (artist.isNotEmpty()) {
                TagReadResult(artist, failed = false)
            } else {
                val albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim()
                    .orEmpty()
                TagReadResult(albumArtist.ifEmpty { null }, failed = false)
            }
        } catch (e: Exception) {
            TagReadResult(null, failed = true)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 현재 재생 중인 곡 1곡의 내장(embedded picture) 앨범 커버를 읽는다. (반드시 백그라운드 스레드에서 호출)
     * 파일 오류·커버 없음은 모두 null 로 안전하게 처리하고 retriever 는 반드시 release() 한다.
     */
    fun readArtwork(uriString: String): ArtworkData {
        if (uriString.isBlank()) return ArtworkData(null, null)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val bytes = retriever.embeddedPicture?.takeIf { it.isNotEmpty() }
            val bitmap = bytes?.let { b ->
                runCatching { BitmapFactory.decodeByteArray(b, 0, b.size) }.getOrNull()
            }
            ArtworkData(bytes, bitmap)
        } catch (e: Exception) {
            ArtworkData(null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * tree URI 아래의 모든 폴더를 순회하며 파일 목록을 모으고, [ScanBuilder] 로 곡·가사 매칭을 만든다.
     * 이 함수는 반드시 백그라운드 스레드에서 호출해야 한다.
     *
     * 불량 파일/폴더(0바이트, 접근 불가, 순환 참조 등)를 만나도 전체 스캔을 중단하지 않고
     * 건너뛴 항목을 [ScanOutcome.skipped] 에 기록한다. 루트 자체를 열 수 없을 때만 null.
     */
    fun scan(
        treeUri: Uri,
        audioExts: Set<String> = DEFAULT_AUDIO_EXTS,
        isCancelled: () -> Boolean = { false },
        progress: (ScanTick) -> Unit = {}
    ): ScanOutcome? {
        val rootDocId = runCatching { rootDocumentId(treeUri) }.getOrNull() ?: return null
        val files = ArrayList<ScannedFile>()
        val skipped = ArrayList<SkippedFile>()
        val folderMtimes = LinkedHashMap<String, Long>()
        val visitedDirs = HashSet<String>()
        val dirMtimeByRel = HashMap<String, Long?>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.add(Pair(rootDocId, ""))
        visitedDirs.add(rootDocId)
        queryDocumentLastModified(treeUri, rootDocId)?.let { folderMtimes[SSD_ROOT_FOLDER_PATH] = it }

        var audioFound = 0
        var foldersVisited = 0
        var lastProgressAt = 0L

        try {
            while (stack.isNotEmpty()) {
                if (isCancelled()) return null
                val (parentDocId, parentRel) = stack.removeLast()
                val isRootDir = parentRel.isEmpty()
                val folderLabel = if (isRootDir) "루트" else parentRel
                if (!isRootDir) {
                    dirMtimeByRel[parentRel]?.let { folderMtimes[parentRel] = it }
                }
                foldersVisited++
                lastProgressAt = System.currentTimeMillis()
                progress(ScanTick(folderLabel, audioFound, foldersVisited, skipped.size))
                val children = try {
                    queryChildren(treeUri, parentDocId)
                } catch (e: SecurityException) {
                    if (isRootDir) return null
                    skipped.add(SkippedFile(parentRel, "파일 접근 불가"))
                    progress(ScanTick(folderLabel, audioFound, foldersVisited, skipped.size))
                    continue
                } catch (e: Exception) {
                    if (isRootDir) return null
                    skipped.add(SkippedFile(parentRel, "파일 접근 불가"))
                    progress(ScanTick(folderLabel, audioFound, foldersVisited, skipped.size))
                    continue
                }
                if (children == null) {
                    if (isRootDir) return null
                    skipped.add(SkippedFile(parentRel, "파일 접근 불가"))
                    progress(ScanTick(folderLabel, audioFound, foldersVisited, skipped.size))
                    continue
                }
                for (child in children) {
                    if (isCancelled()) return null
                    if (child.name.startsWith(".")) continue
                    val relPath = if (parentRel.isEmpty()) child.name else "$parentRel/${child.name}"
                    if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        // 이미 방문한 문서 ID 면 순환 참조/중복 링크로 보고 다시 들어가지 않는다.
                        if (visitedDirs.add(child.docId)) {
                            dirMtimeByRel[relPath] = child.lastModified
                            stack.add(Pair(child.docId, relPath))
                        }
                        continue
                    }
                    files.add(ScannedFile(docId = child.docId, relPath = relPath, name = child.name, size = child.size))
                    val ext = child.name.substringAfterLast('.', "").lowercase()
                    if (ext in audioExts) {
                        audioFound++
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= PROGRESS_THROTTLE_MS) {
                            lastProgressAt = now
                            progress(ScanTick(folderLabel, audioFound, foldersVisited, skipped.size))
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            return null
        } catch (e: Exception) {
            return null
        }
        if (isCancelled()) return null
        progress(ScanTick("", audioFound, foldersVisited, skipped.size))

        val outcome = ScanBuilder.build(
            files = files,
            audioExts = audioExts,
            uriFor = { docId -> buildDocumentUri(treeUri, docId).toString() }
        )
        val totalSkipped = skipped.size + outcome.skipped.size
        progress(ScanTick("", outcome.tracks.size, foldersVisited, totalSkipped))
        return outcome.copy(
            skipped = skipped + outcome.skipped,
            folderMtimes = folderMtimes
        )
    }

    /**
     * 증분 재스캔: 현재 폴더 트리를 순회해 폴더별 수정 시각과 직속 파일 목록을 모으고,
     * [IncrementalScanBuilder] 로 수정 시각이 바뀐 폴더만 다시 곡을 만들고 나머지는 캐시를 재사용한다.
     * 반드시 백그라운드 스레드에서 호출해야 한다.
     */
    fun scanIncremental(
        treeUri: Uri,
        audioExts: Set<String> = DEFAULT_AUDIO_EXTS,
        previousCache: LibraryIndexCache,
        isCancelled: () -> Boolean = { false },
        progress: (ScanTick) -> Unit = {}
    ): IncrementalScanBuilder.Result? {
        val rootDocId = runCatching { rootDocumentId(treeUri) }.getOrNull() ?: return null
        val rootMtime = queryDocumentLastModified(treeUri, rootDocId)
        val folders = ArrayList<IncrementalScanBuilder.FolderScan>()
        val visitedDirs = HashSet<String>()
        val dirMtimeByRel = HashMap<String, Long?>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.add(Pair(rootDocId, ""))
        visitedDirs.add(rootDocId)
        var audioFound = 0
        var foldersVisited = 0
        var skippedErrors = 0
        var lastProgressAt = 0L
        // 증분 재스캔은 이전 캐시의 폴더 수로 전체 폴더 수를 미리 알 수 있다.
        val knownTotalFolders = previousCache.folderMtimes.keys.size

        while (stack.isNotEmpty()) {
            if (isCancelled()) return null
            val (parentDocId, parentRel) = stack.removeLast()
            val isRootDir = parentRel.isEmpty()
            val folderKey = if (isRootDir) SSD_ROOT_FOLDER_PATH else parentRel
            val folderLabel = if (isRootDir) "루트" else parentRel
            val mtime = if (isRootDir) rootMtime else dirMtimeByRel[parentRel]
            foldersVisited++
            lastProgressAt = System.currentTimeMillis()
            progress(ScanTick(folderLabel, audioFound, foldersVisited, skippedErrors, knownTotalFolders))
            val children = try {
                queryChildren(treeUri, parentDocId)
            } catch (e: SecurityException) {
                if (isRootDir) return null
                skippedErrors++
                folders.add(IncrementalScanBuilder.FolderScan(folderKey, mtime, emptyList(), "파일 접근 불가"))
                continue
            } catch (e: Exception) {
                if (isRootDir) return null
                skippedErrors++
                folders.add(IncrementalScanBuilder.FolderScan(folderKey, mtime, emptyList(), "파일 접근 불가"))
                continue
            }
            if (children == null) {
                if (isRootDir) return null
                skippedErrors++
                folders.add(IncrementalScanBuilder.FolderScan(folderKey, mtime, emptyList(), "파일 접근 불가"))
                continue
            }
            val files = ArrayList<ScannedFile>()
            for (child in children) {
                if (isCancelled()) return null
                if (child.name.startsWith(".")) continue
                val relPath = if (parentRel.isEmpty()) child.name else "$parentRel/${child.name}"
                if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (visitedDirs.add(child.docId)) {
                        dirMtimeByRel[relPath] = child.lastModified
                        stack.add(Pair(child.docId, relPath))
                    }
                    continue
                }
                files.add(ScannedFile(child.docId, relPath, child.name, child.size))
                val ext = child.name.substringAfterLast('.', "").lowercase()
                if (ext in audioExts) {
                    audioFound++
                    val now = System.currentTimeMillis()
                    if (now - lastProgressAt >= PROGRESS_THROTTLE_MS) {
                        lastProgressAt = now
                        progress(ScanTick(folderLabel, audioFound, foldersVisited, skippedErrors, knownTotalFolders))
                    }
                }
            }
            folders.add(IncrementalScanBuilder.FolderScan(folderKey, mtime, files))
        }
        if (isCancelled()) return null
        progress(ScanTick("", audioFound, foldersVisited, skippedErrors, knownTotalFolders))
        val result = IncrementalScanBuilder.build(
            folders = folders,
            audioExts = audioExts,
            previousCache = previousCache,
            uriFor = { docId -> buildDocumentUri(treeUri, docId).toString() }
        )
        progress(ScanTick("", result.tracks.size, foldersVisited, result.skipped.size, knownTotalFolders))
        return result
    }

    private data class ChildEntry(
        val docId: String,
        val name: String,
        val mime: String,
        val size: Long?,
        val lastModified: Long? = null
    )

    private fun queryChildren(
        treeUri: Uri,
        parentDocId: String
    ): List<ChildEntry>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val out = ArrayList<ChildEntry>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else null
                val modified = if (modifiedIdx >= 0 && !cursor.isNull(modifiedIdx)) cursor.getLong(modifiedIdx) else null
                out.add(ChildEntry(docId, name, mime, size, modified))
            }
        } ?: return null
        return out
    }

    companion object {
        private const val PREFS_NAME = "ssd_audio_prefs_v1"
        private const val KEY_TREE_URI = "ssd_tree_uri_v1"
        private const val INDEX_DIR_NAME = "SSDAudioIndex"
        private const val INDEX_FILE_NAME = "library_index_v1.json"
        /** 스캔 중 진행 틱 최소 간격(ms) — 100~200ms 사이로 UI 프리징 없이 실시간 곡 수를 갱신 */
        private const val PROGRESS_THROTTLE_MS = 120L
        private const val MAX_RESOLVED_PATH_CACHE = 300_000
        private const val MAX_RESOLVED_FOLDER_CACHE = 20_000

        /**
         * ExoPlayer(Media3)가 하드웨어/기본 디코더로 재생하는 형식.
         * iOS 의 mp3/m4a/wav/flac/aac 외에 ogg/opus 를 추가로 지원한다.
         */
        val DEFAULT_AUDIO_EXTS: Set<String> = setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus")
    }
}
