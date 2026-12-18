package com.ssdaudio.android.core

/**
 * 증분 재스캔 순수 로직 (Android 의존 없음 — JVM 단위 테스트 대상).
 *
 * - [FolderScan] 은 현재 SSD 에서 실제로 존재하는 폴더마다 그 폴더의 마지막 수정 시각과
 *   직속 파일 목록이다.
 * - 이전 캐시([LibraryIndexCache])의 `folderMtimes` 와 비교해 수정 시각이 같은 폴더는
 *   캐시에 저장된 곡 목록을 그대로 재사용하고, 새로 생겼거나 수정 시각이 바뀐 폴더만
 *   파일을 다시 검사해 곡을 만든다.
 * - 현재 존재하지 않는(삭제된) 폴더의 캐시 곡은 결과에서 자동으로 정리된다.
 */
object IncrementalScanBuilder {

    /** 폴더 하나의 현재 상태 (mtime·직속 파일 목록·접근 오류 여부) */
    data class FolderScan(
        val folderPath: String,
        val mtime: Long?,
        val files: List<ScannedFile>,
        val error: String? = null
    )

    data class Result(
        val tracks: List<TrackItem>,
        val cachedTracks: List<CachedTrack>,
        val lrcCount: Int,
        val skipped: List<SkippedFile>,
        val folderMtimes: Map<String, Long>,
        val rescannedFolders: List<String>,
        val reusedFolders: List<String>
    )

    private data class PendingAudio(
        val id: String,
        val docId: String,
        val name: String,
        val title: String,
        val folderPath: String,
        val ext: String,
        val baseKey: String,
        val dir: String,
        val artist: String?
    )

    private data class LrcEntry(val relPath: String, val docId: String)

    fun build(
        folders: List<FolderScan>,
        audioExts: Set<String>,
        previousCache: LibraryIndexCache?,
        uriFor: (String) -> String,
        lrcUriFor: (String) -> String = uriFor
    ): Result {
        val prevByFolder: Map<String, List<CachedTrack>> =
            previousCache?.tracks?.groupBy { it.folderPath } ?: emptyMap()
        val prevMtimes: Map<String, Long> = previousCache?.folderMtimes ?: emptyMap()

        val skipped = ArrayList<SkippedFile>()
        val skippedPaths = HashSet<String>()
        fun addSkipped(path: String, reason: String) {
            if (skippedPaths.add(path)) skipped.add(SkippedFile(path, reason))
        }

        val folderMtimes = LinkedHashMap<String, Long>()
        val rescanned = ArrayList<String>()
        val reused = ArrayList<String>()
        val resultCached = ArrayList<CachedTrack>()

        // 전역 LRC 후보 (모든 폴더의 직속 파일 목록에서 수집 — 크기 0 파일은 제외)
        val lrcByBase = HashMap<String, LrcEntry>()
        for (folder in folders) {
            for (file in folder.files) {
                if (file.name.startsWith(".")) continue
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (ext != "lrc") continue
                if (file.size != null && file.size <= 0L) continue
                val baseName = file.name.substring(0, file.name.length - ext.length - 1)
                val base = baseName.trim().lowercase()
                lrcByBase.putIfAbsent(base, LrcEntry(file.relPath, file.docId))
            }
        }

        for (folder in folders) {
            val folderPath = folder.folderPath
            val mtime = folder.mtime
            if (mtime != null) {
                folderMtimes[folderPath] = mtime
            } else {
                prevMtimes[folderPath]?.let { folderMtimes[folderPath] = it }
            }

            if (folder.error != null) {
                addSkipped(if (folderPath == SSD_ROOT_FOLDER_PATH) "" else folderPath, folder.error)
                prevByFolder[folderPath]?.let { resultCached.addAll(it) }
                continue
            }

            val prevMtime = prevMtimes[folderPath]
            val changed = previousCache == null || prevMtime == null || mtime == null || prevMtime != mtime
            if (!changed) {
                reused.add(folderPath)
                prevByFolder[folderPath]?.let { resultCached.addAll(it) }
                continue
            }

            rescanned.add(folderPath)

            // 이 폴더 직속의 유효한 LRC (같은 폴더 우선 매칭용)
            val lrcByDirAndBase = HashMap<String, LrcEntry>()
            for (file in folder.files) {
                if (file.name.startsWith(".")) continue
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (ext != "lrc") continue
                if (file.size != null && file.size <= 0L) {
                    addSkipped(file.relPath, "0바이트 LRC 파일")
                    continue
                }
                val baseName = file.name.substring(0, file.name.length - ext.length - 1)
                val base = baseName.trim().lowercase()
                val dir = file.relPath.substringBeforeLast('/', "")
                lrcByDirAndBase["$dir::$base"] = LrcEntry(file.relPath, file.docId)
            }

            val pending = ArrayList<PendingAudio>()
            for (file in folder.files) {
                if (file.name.startsWith(".")) continue
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (ext.isEmpty() || file.name.length <= ext.length) continue
                if (ext !in audioExts) continue
                if (file.size != null && file.size <= 0L) {
                    addSkipped(file.relPath, "0바이트 파일")
                    continue
                }
                val baseName = file.name.substring(0, file.name.length - ext.length - 1)
                val dir = file.relPath.substringBeforeLast('/', "")
                pending.add(
                    PendingAudio(
                        id = file.relPath,
                        docId = file.docId,
                        name = file.name,
                        title = baseName,
                        folderPath = folderPath,
                        ext = ext.uppercase(),
                        baseKey = baseName.trim().lowercase(),
                        dir = dir,
                        artist = ArtistIndex.inferFromFileName(baseName)
                    )
                )
            }

            for (audio in pending) {
                val lrc = lrcByDirAndBase["${audio.dir}::${audio.baseKey}"] ?: lrcByBase[audio.baseKey]
                resultCached.add(
                    CachedTrack(
                        id = audio.id,
                        docId = audio.docId,
                        name = audio.name,
                        title = audio.title,
                        folderPath = audio.folderPath,
                        ext = audio.ext,
                        lrcRelPath = lrc?.relPath,
                        lrcDocId = lrc?.docId,
                        artist = audio.artist,
                        artistChecked = audio.artist != null
                    )
                )
            }
        }

        // 수정 시각이 같아 재사용한 폴더의 이전 불량 기록은 그대로 유지한다.
        val reusedSet = reused.toHashSet()
        val prevSkipped = previousCache?.skippedFiles ?: emptyList()
        for (s in prevSkipped) {
            val dir = s.path.substringBeforeLast('/', "")
            val key = if (dir.isEmpty()) SSD_ROOT_FOLDER_PATH else dir
            if (reusedSet.contains(key) || reusedSet.contains(s.path)) {
                addSkipped(s.path, s.reason)
            }
        }

        val sorted = resultCached.sortedWith { a, b ->
            if (a.folderPath != b.folderPath) {
                FolderTree.naturalCompare(a.folderPath, b.folderPath)
            } else {
                FolderTree.naturalCompare(a.name, b.name)
            }
        }

        val tracks = sorted.map { cached ->
            val docId = cached.docId.ifEmpty { cached.id }
            TrackItem(
                id = cached.id,
                uri = uriFor(docId),
                name = cached.name,
                title = cached.title,
                folderPath = cached.folderPath,
                ext = cached.ext,
                lrcUri = cached.lrcDocId?.takeIf { it.isNotEmpty() }?.let { lrcUriFor(it) },
                lrcLines = emptyList(),
                artist = cached.artist?.takeIf { it.isNotBlank() }
            )
        }
        val lrcCount = tracks.count { it.lrcUri != null }
        return Result(
            tracks = tracks,
            cachedTracks = sorted,
            lrcCount = lrcCount,
            skipped = skipped,
            folderMtimes = folderMtimes,
            rescannedFolders = rescanned,
            reusedFolders = reused
        )
    }
}
