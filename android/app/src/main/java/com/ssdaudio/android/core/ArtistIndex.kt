package com.ssdaudio.android.core

/** 가수 목록 화면·검색에 쓰는 요약 한 줄 (표시 이름 + 곡 수) */
data class ArtistSummary(
    val name: String,
    val trackCount: Int
) {
    val key: String get() = ArtistIndex.key(name)
}

/**
 * 가수(아티스트) 추론·그룹화·검색 순수 함수 모음.
 * iOS AudioPlayerStore 의 가수 인덱스 규칙과 동일하게 동작한다.
 */
object ArtistIndex {

    /** 대소문자·앞뒤 공백을 무시한 아티스트 그룹 키 */
    fun key(name: String): String = name.trim().lowercase()

    /**
     * 파일명(base, 확장자 제외)이 `가수 - 제목` 형태면 가수 부분을 돌려준다.
     * 예: "BTS - Dynamite" -> "BTS", "아이유 - 밤편지" -> "아이유".
     * 구분자가 없거나 가수/제목이 비면 null.
     */
    fun inferFromFileName(baseName: String): String? {
        val sep = baseName.indexOf(" - ")
        if (sep <= 0) return null
        val artist = baseName.substring(0, sep).trim()
        val title = baseName.substring(sep + 3).trim()
        if (artist.isEmpty() || title.isEmpty()) return null
        return artist
    }

    /** 곡 목록에서 가수별 곡 id 목록과 표시 이름을 만든다. (id 는 라이브러리 순서) */
    class Grouping(
        val idsByKey: HashMap<String, MutableList<String>>,
        val nameByKey: HashMap<String, String>
    )

    fun groupTracks(tracks: List<TrackItem>): Grouping {
        val ids = HashMap<String, MutableList<String>>()
        val names = HashMap<String, String>()
        for (track in tracks) {
            val artist = track.artist?.trim().orEmpty()
            if (artist.isEmpty()) continue
            val k = key(artist)
            if (!names.containsKey(k)) names[k] = artist
            ids.getOrPut(k) { ArrayList() }.add(track.id)
        }
        return Grouping(ids, names)
    }

    /** 그룹핑 결과를 이름순 [ArtistSummary] 목록으로 바꾼다. */
    fun summaries(
        idsByKey: Map<String, List<String>>,
        nameByKey: Map<String, String>
    ): List<ArtistSummary> =
        nameByKey.entries
            .map { ArtistSummary(name = it.value, trackCount = idsByKey[it.key]?.size ?: 0) }
            .sortedWith { a, b -> FolderTree.naturalCompare(a.name, b.name) }

    /**
     * 가수 이름에서 검색어를 찾는다. (대소문자 무시, 최대 [limit]명)
     * 검색어가 초성으로만 이뤄져 있으면(예: `ㅇㅇ`) 가수 이름의 초성으로도 찾는다.
     */
    fun searchArtists(
        artists: List<ArtistSummary>,
        rawQuery: String,
        limit: Int = 50
    ): List<ArtistSummary> {
        val query = rawQuery.trim()
        if (query.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<ArtistSummary>(minOf(limit, 16))
        for (artist in artists) {
            if (KoreanChoseong.matches(query, artist.name)) {
                out.add(artist)
                if (out.size >= limit) break
            }
        }
        return out
    }
}
