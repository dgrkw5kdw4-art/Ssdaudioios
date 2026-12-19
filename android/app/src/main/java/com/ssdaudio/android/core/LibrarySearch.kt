package com.ssdaudio.android.core

/**
 * 통합 검색 결과 정렬.
 *
 * 사용자 요청("가수 검색 시 가수폴더 → 가수곡 순서")에 따라 표시 순서를 고정한다.
 *  1) 가수 폴더 — 검색어와 일치하는 가수(아티스트) 요약 + 가수/폴더명이 일치하는 폴더 노드
 *  2) 가수 곡   — 아티스트명이 검색어와 일치하는 곡(가수 일치 곡)이 제목 일치 곡보다 먼저
 *
 * 순수 함수라 JVM 단위 테스트에서 그대로 검증한다.
 */
object LibrarySearch {

    data class Result(
        val artists: List<ArtistSummary>,
        val folders: List<FolderNode>,
        /** 아티스트명이 검색어와 일치하는 곡 (라이브러리 순서 유지) */
        val artistTracks: List<TrackItem>,
        /** 제목은 일치하지만 아티스트 일치는 아닌 곡 (라이브러리 순서 유지) */
        val titleTracks: List<TrackItem>,
        val truncated: Boolean = false
    ) {
        /** 가수 곡 섹션에 표시할 순서: 가수 일치 곡 → 제목 일치 곡 */
        val tracks: List<TrackItem> get() = artistTracks + titleTracks

        /** 가수 폴더 섹션 항목 수 (가수 + 폴더) */
        val artistFolderCount: Int get() = artists.size + folders.size
    }

    fun search(
        tracks: List<TrackItem>,
        artists: List<ArtistSummary>,
        folderTree: List<FolderNode>,
        rawQuery: String,
        artistLimit: Int = 50,
        folderLimit: Int = 50,
        trackLimit: Int = 200
    ): Result {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            return Result(emptyList(), emptyList(), emptyList(), emptyList())
        }

        // 1) 가수 폴더: 가수 요약 + 폴더 트리 매칭
        val matchedArtists = ArtistIndex.searchArtists(artists, query, artistLimit)
        val matchedFolders = FolderTree.searchFolders(folderTree, query, folderLimit)

        // 2) 가수 곡: 아티스트 일치 곡을 먼저, 그다음 제목 일치 곡
        val artistTracks = ArrayList<TrackItem>(minOf(trackLimit, 64))
        val titleTracks = ArrayList<TrackItem>(minOf(trackLimit, 64))
        var truncated = false

        for (track in tracks) {
            val artist = track.artist
            if (artist.isNullOrBlank() || !artist.contains(query, ignoreCase = true)) continue
            if (artistTracks.size >= trackLimit) {
                truncated = true
                break
            }
            artistTracks.add(track)
        }

        var remaining = trackLimit - artistTracks.size
        if (remaining > 0) {
            for (track in tracks) {
                val artist = track.artist
                if (!artist.isNullOrBlank() && artist.contains(query, ignoreCase = true)) continue
                if (!track.title.contains(query, ignoreCase = true)) continue
                if (remaining <= 0) {
                    truncated = true
                    break
                }
                titleTracks.add(track)
                remaining--
            }
        }
        return Result(
            artists = matchedArtists,
            folders = matchedFolders,
            artistTracks = artistTracks,
            titleTracks = titleTracks,
            truncated = truncated
        )
    }
}
