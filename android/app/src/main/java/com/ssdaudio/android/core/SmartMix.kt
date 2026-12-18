package com.ssdaudio.android.core

/** 스마트 믹스(조건 재생) 필터 종류 */
enum class SmartMixFilter(val label: String) {
    ALL("전체"),
    LOSSLESS("무손실 (FLAC/WAV)"),
    HAS_LYRICS("가사 있는 곡"),
    HAS_ARTIST("아티스트 있는 곡"),
    MP3("MP3"),
    FLAC("FLAC"),
    M4A("M4A")
}

/**
 * 스마트 조건 필터 (무손실만 / 가사 있는 곡만 / 아티스트 있는 곡만 / 확장자별).
 * 라이브러리 순서를 그대로 유지하며 한 번의 순회로 골라낸다. (10만 곡 O(N))
 */
object SmartMix {
    fun filter(tracks: List<TrackItem>, filter: SmartMixFilter): List<TrackItem> {
        if (filter == SmartMixFilter.ALL) return tracks
        val out = ArrayList<TrackItem>(minOf(tracks.size, 1024))
        for (t in tracks) {
            val include = when (filter) {
                SmartMixFilter.ALL -> true
                SmartMixFilter.LOSSLESS ->
                    t.ext.equals("FLAC", ignoreCase = true) || t.ext.equals("WAV", ignoreCase = true)
                SmartMixFilter.HAS_LYRICS -> t.lrcUri != null
                SmartMixFilter.HAS_ARTIST -> !t.artist.isNullOrBlank()
                SmartMixFilter.MP3 -> t.ext.equals("MP3", ignoreCase = true)
                SmartMixFilter.FLAC -> t.ext.equals("FLAC", ignoreCase = true)
                SmartMixFilter.M4A -> t.ext.equals("M4A", ignoreCase = true)
            }
            if (include) out.add(t)
        }
        return out
    }

    /** 목록을 만들지 않고 조건에 맞는 곡 수만 센다. (칩 라벨용) */
    fun count(tracks: List<TrackItem>, filter: SmartMixFilter): Int {
        if (filter == SmartMixFilter.ALL) return tracks.size
        var count = 0
        for (t in tracks) {
            val include = when (filter) {
                SmartMixFilter.ALL -> true
                SmartMixFilter.LOSSLESS ->
                    t.ext.equals("FLAC", ignoreCase = true) || t.ext.equals("WAV", ignoreCase = true)
                SmartMixFilter.HAS_LYRICS -> t.lrcUri != null
                SmartMixFilter.HAS_ARTIST -> !t.artist.isNullOrBlank()
                SmartMixFilter.MP3 -> t.ext.equals("MP3", ignoreCase = true)
                SmartMixFilter.FLAC -> t.ext.equals("FLAC", ignoreCase = true)
                SmartMixFilter.M4A -> t.ext.equals("M4A", ignoreCase = true)
            }
            if (include) count++
        }
        return count
    }
}
