package com.ssdaudio.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.ssdaudio.android.core.CachedTrack
import com.ssdaudio.android.core.IndexCacheCodec
import com.ssdaudio.android.core.LibraryIndexCache
import com.ssdaudio.android.core.ScanBuilder
import com.ssdaudio.android.core.ScannedFile
import com.ssdaudio.android.core.ScanOutcome
import com.ssdaudio.android.core.TrackItem
import java.io.File

/**
 * SAF(Storage Access Framework) 외장 SSD 폴더 접근.
 * - ACTION_OPEN_DOCUMENT_TREE 로 받은 tree URI 의 영속 권한을 보관하고,
 *   다음 실행부터는 DocumentFile/파일 앱을 거치지 않고 자동으로 같은 트리를 연다.
 * - 스캔은 DocumentsContract.buildChildDocumentsUriUsingTree 로 폴더별 자식을 직접 조회해
 *   DocumentFile 래퍼보다 가볍고 빠르게 동작한다.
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
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        true
    } catch (e: SecurityException) {
        false
    }

    fun rootDocumentId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    fun buildDocumentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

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

    fun saveCache(cache: LibraryIndexCache) {
        runCatching {
            val file = indexCacheFile()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(IndexCacheCodec.encode(cache), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    /** 캐시의 상대 경로 + 문서 ID 로 재스캔 없이 TrackItem 목록을 즉시 복원한다. */
    fun restoreTracks(cache: LibraryIndexCache, treeUri: Uri): List<TrackItem> =
        cache.tracks.map { cached: CachedTrack ->
            val docId = cached.docId.ifEmpty { cached.id }
            TrackItem(
                id = cached.id,
                uri = buildDocumentUri(treeUri, docId).toString(),
                name = cached.name,
                title = cached.title,
                folderPath = cached.folderPath,
                ext = cached.ext,
                lrcUri = cached.lrcDocId?.takeIf { it.isNotEmpty() }?.let {
                    buildDocumentUri(treeUri, it).toString()
                },
                lrcLines = emptyList()
            )
        }

    /**
     * tree URI 아래의 모든 폴더를 순회하며 파일 목록을 모으고, [ScanBuilder] 로 곡·가사 매칭을 만든다.
     * 이 함수는 반드시 백그라운드 스레드에서 호출해야 한다.
     */
    fun scan(
        treeUri: Uri,
        audioExts: Set<String> = DEFAULT_AUDIO_EXTS,
        isCancelled: () -> Boolean = { false },
        progress: (Int) -> Unit = {}
    ): ScanOutcome? {
        val rootDocId = runCatching { rootDocumentId(treeUri) }.getOrNull() ?: return null
        val files = ArrayList<ScannedFile>()
        val visitedDirs = HashSet<String>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.add(Pair(rootDocId, ""))
        visitedDirs.add(rootDocId)

        var audioFound = 0
        var lastProgressAt = 0L

        try {
            while (stack.isNotEmpty()) {
                if (isCancelled()) return null
                val (parentDocId, parentRel) = stack.removeLast()
                val children = queryChildren(treeUri, parentDocId) ?: return null
                for ((docId, name, mime) in children) {
                    if (isCancelled()) return null
                    if (name.startsWith(".")) continue
                    val relPath = if (parentRel.isEmpty()) name else "$parentRel/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (visitedDirs.add(docId)) stack.add(Pair(docId, relPath))
                        continue
                    }
                    files.add(ScannedFile(docId = docId, relPath = relPath, name = name))
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext in audioExts) {
                        audioFound++
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 500L) {
                            lastProgressAt = now
                            progress(audioFound)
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
        progress(audioFound)

        return ScanBuilder.build(
            files = files,
            audioExts = audioExts,
            uriFor = { docId -> buildDocumentUri(treeUri, docId).toString() }
        )
    }

    private fun queryChildren(
        treeUri: Uri,
        parentDocId: String
    ): List<Triple<String, String, String>>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val out = ArrayList<Triple<String, String, String>>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                out.add(Triple(docId, name, mime))
            }
        } ?: return null
        return out
    }

    companion object {
        private const val PREFS_NAME = "ssd_audio_prefs_v1"
        private const val KEY_TREE_URI = "ssd_tree_uri_v1"
        private const val INDEX_DIR_NAME = "SSDAudioIndex"
        private const val INDEX_FILE_NAME = "library_index_v1.json"

        /**
         * ExoPlayer(Media3)가 하드웨어/기본 디코더로 재생하는 형식.
         * iOS 의 mp3/m4a/wav/flac/aac 외에 ogg/opus 를 추가로 지원한다.
         */
        val DEFAULT_AUDIO_EXTS: Set<String> = setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus")
    }
}
