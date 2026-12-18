package com.ssdaudio.android.core

/** SAF 폴더 트리 탐색에서 수집한 파일 한 개 (폴더 제외). [size] 는 아는 경우 바이트 수. */
data class ScannedFile(
    val docId: String,
    val relPath: String,
    val name: String,
    val size: Long? = null
)

data class ScanOutcome(
    val tracks: List<TrackItem>,
    val cachedTracks: List<CachedTrack>,
    val lrcCount: Int,
    /** 스캔 중 건너뛴 불량 파일 목록 (0바이트·접근 불가 등) */
    val skipped: List<SkippedFile> = emptyList(),
    /** 폴더별 마지막 수정 시각(ms). 키는 folderPath (루트는 SSD_ROOT_FOLDER_PATH) */
    val folderMtimes: Map<String, Long> = emptyMap()
)

/**
 * 수집된 파일 목록에서 곡/가사 매칭·정렬·캐시 메타데이터를 만들어낸다.
 * iOS AudioPlayerStore.scanFolder 와 같은 규칙을 따른다.
 * - 숨김 파일(이름이 '.' 으로 시작)과 지원하지 않는 확장자는 제외
 * - 0바이트(빈) 오디오/LRC 파일은 건너뛰고 [ScanOutcome.skipped] 에 기록
 * - 같은 폴더의 동일 파일명 .lrc 우선, 없으면 다른 폴더의 동일 base 이름 .lrc 로 폴백
 * - 파일명이 `가수 - 제목` 형태면 가수를 1차 추론해 artist 에 채운다
 * - folderPath → name 자연 정렬
 */
object ScanBuilder {

    private data class LrcEntry(val relPath: String, val docId: String)

    private data class PendingAudio(
        val relPath: String,
        val docId: String,
        val name: String,
        val title: String,
        val folderPath: String,
        val ext: String,
        val baseKey: String,
        val dir: String,
        val artist: String?
    )

    fun build(
        files: List<ScannedFile>,
        audioExts: Set<String>,
        uriFor: (String) -> String,
        lrcUriFor: (String) -> String = uriFor
    ): ScanOutcome {
        val lrcByDirAndBase = HashMap<String, LrcEntry>()
        val lrcByBase = HashMap<String, LrcEntry>()
        val pending = ArrayList<PendingAudio>()
        val skipped = ArrayList<SkippedFile>()

        for (file in files) {
            if (file.name.startsWith(".")) continue
            val ext = file.name.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty() || file.name.length <= ext.length) continue

            val isAudio = ext in audioExts
            val isLrc = ext == "lrc"
            if (!isAudio && !isLrc) continue

            // 0바이트(빈) 파일은 재생·가사 매칭에 쓸 수 없으므로 건너뛰고 기록한다.
            if (file.size != null && file.size <= 0L) {
                skipped.add(
                    SkippedFile(
                        path = file.relPath,
                        reason = if (isLrc) "0바이트 LRC 파일" else "0바이트 파일"
                    )
                )
                continue
            }

            val baseName = file.name.substring(0, file.name.length - ext.length - 1)
            val dir = file.relPath.substringBeforeLast('/', "")

            if (isAudio) {
                pending.add(
                    PendingAudio(
                        relPath = file.relPath,
                        docId = file.docId,
                        name = file.name,
                        title = baseName,
                        folderPath = if (dir.isEmpty()) SSD_ROOT_FOLDER_PATH else dir,
                        ext = ext.uppercase(),
                        baseKey = baseName.trim().lowercase(),
                        dir = dir,
                        artist = ArtistIndex.inferFromFileName(baseName)
                    )
                )
            } else {
                val base = baseName.trim().lowercase()
                val entry = LrcEntry(file.relPath, file.docId)
                lrcByDirAndBase["$dir::$base"] = entry
                lrcByBase.putIfAbsent(base, entry)
            }
        }

        val items = pending.map { audio ->
            val lrc = lrcByDirAndBase["${audio.dir}::${audio.baseKey}"] ?: lrcByBase[audio.baseKey]
            val track = TrackItem(
                id = audio.relPath,
                uri = uriFor(audio.docId),
                name = audio.name,
                title = audio.title,
                folderPath = audio.folderPath,
                ext = audio.ext,
                lrcUri = lrc?.let { lrcUriFor(it.docId) },
                lrcLines = emptyList(),
                artist = audio.artist
            )
            val cached = CachedTrack(
                id = audio.relPath,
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
            Pair(track, cached)
        }

        val sorted = items.sortedWith { x, y ->
            if (x.first.folderPath != y.first.folderPath) {
                FolderTree.naturalCompare(x.first.folderPath, y.first.folderPath)
            } else {
                FolderTree.naturalCompare(x.first.name, y.first.name)
            }
        }

        val tracks = sorted.map { it.first }
        val cachedTracks = sorted.map { it.second }
        val lrcCount = tracks.count { it.lrcUri != null }
        return ScanOutcome(tracks, cachedTracks, lrcCount, skipped)
    }
}
