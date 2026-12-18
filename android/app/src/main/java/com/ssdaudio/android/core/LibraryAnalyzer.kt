package com.ssdaudio.android.core

/** 제목이 정규화 결과 같은 중복 의심 곡 그룹 */
data class DuplicateGroup(
    val normalizedTitle: String,
    val displayTitle: String,
    val tracks: List<TrackItem>
) {
    val count: Int get() = tracks.size
}

/**
 * 라이브러리 정리 도우미 분석 결과.
 * - [duplicateGroups]: 상위 [LibraryAnalyzer.DEFAULT_MAX_GROUPS] 개 그룹만 (표시용)
 * - [totalDuplicateGroups]: 전체 중복 의심 그룹 수
 * - [totalDuplicateTracks]: 중복 그룹에 속한 전체 곡 수
 * - [noLyricsCount]: `.lrc` 가사가 없는 곡 수
 * - [noArtistCount]: 아티스트 정보가 없는 곡 수
 * - [skippedCount]: 불량 스킵 파일 수
 */
data class LibraryAnalysis(
    val duplicateGroups: List<DuplicateGroup>,
    val totalDuplicateGroups: Int,
    val totalDuplicateTracks: Int,
    val noLyricsCount: Int,
    val noArtistCount: Int,
    val skippedCount: Int,
    val totalTracks: Int
)

/**
 * 2TB(수십만 곡) 라이브러리에서도 수백 ms 이내에 끝나는 O(N) 정리 도우미.
 * `tracks` 를 딱 한 번 순회해 중복 의심 그룹과 정리 통계를 함께 산출한다.
 * 반드시 백그라운드 스레드(`Dispatchers.Default`)에서 호출한다.
 */
object LibraryAnalyzer {
    const val DEFAULT_MAX_GROUPS = 100

    /**
     * 중복 비교용 제목 정규화: 소문자로 바꾸고 공백·문장부호 등 특수문자를 제거해
     * 글자/숫자만 남긴다. (한글·영문·숫자 유지, 예: "01. Love Me - Remaster" -> "01lovemeremaster")
     */
    fun normalizeTitle(title: String): String {
        if (title.isEmpty()) return ""
        val lower = title.lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString()
    }

    fun analyze(
        tracks: List<TrackItem>,
        skippedCount: Int = 0,
        maxGroups: Int = DEFAULT_MAX_GROUPS
    ): LibraryAnalysis {
        val byKey = HashMap<String, MutableList<TrackItem>>(256)
        var noLyrics = 0
        var noArtist = 0

        for (track in tracks) {
            if (track.lrcUri == null) noLyrics++
            if (track.artist.isNullOrBlank()) noArtist++
            val key = normalizeTitle(track.title)
            if (key.isEmpty()) continue
            byKey.getOrPut(key) { ArrayList(2) }.add(track)
        }

        var totalGroups = 0
        var totalDuplicateTracks = 0
        val groups = ArrayList<DuplicateGroup>()
        for ((key, list) in byKey) {
            if (list.size >= 2) {
                totalGroups++
                totalDuplicateTracks += list.size
                groups.add(DuplicateGroup(normalizedTitle = key, displayTitle = list[0].title, tracks = list))
            }
        }
        groups.sortWith(
            compareByDescending<DuplicateGroup> { it.tracks.size }
                .thenBy { it.displayTitle.lowercase() }
                .thenBy { it.normalizedTitle }
        )
        val top = if (maxGroups <= 0 || groups.size <= maxGroups) {
            if (maxGroups <= 0) emptyList() else groups
        } else {
            ArrayList(groups.subList(0, maxGroups))
        }

        return LibraryAnalysis(
            duplicateGroups = top,
            totalDuplicateGroups = totalGroups,
            totalDuplicateTracks = totalDuplicateTracks,
            noLyricsCount = noLyrics,
            noArtistCount = noArtist,
            skippedCount = skippedCount,
            totalTracks = tracks.size
        )
    }
}
