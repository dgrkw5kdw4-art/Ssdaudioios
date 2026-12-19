package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {

    private fun makeTrack(
        relativePath: String,
        folderPath: String,
        artist: String? = null
    ): TrackItem {
        val fileName = relativePath.substringAfterLast('/')
        val title = if (fileName.contains('.')) fileName.substringBeforeLast('.') else fileName
        val ext = if (fileName.contains('.')) fileName.substringAfterLast('.').uppercase() else ""
        return TrackItem(
            id = relativePath,
            uri = "content://ssd/$relativePath",
            name = fileName,
            title = title,
            folderPath = folderPath,
            ext = ext,
            lrcUri = null,
            lrcLines = emptyList(),
            artist = artist
        )
    }

    @Test
    fun artistSearchShowsArtistFolderFirstThenArtistTracksBeforeTitleMatches() {
        val tracks = listOf(
            makeTrack("BTS/앨범1/봄날.mp3", "BTS/앨범1", "BTS"),
            makeTrack("BTS/앨범1/Dynamite.mp3", "BTS/앨범1", "BTS"),
            makeTrack("기타/아이유 - 밤편지.mp3", "기타", "아이유"),
            makeTrack("기타/bts 커버 모음.mp3", "기타", "다른가수"),
            makeTrack("기타/평범한 곡.mp3", "기타", null)
        )
        val grouping = ArtistIndex.groupTracks(tracks)
        val artists = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))

        val result = LibrarySearch.search(tracks, artists, tree, "bts")

        // ① 가수 폴더: 가수 요약 + 가수 폴더 노드가 먼저 잡힌다.
        assertEquals(listOf("BTS"), result.artists.map { it.name })
        assertEquals(listOf("BTS", "BTS/앨범1"), result.folders.map { it.path })
        assertTrue(result.artistFolderCount > 0)

        // ② 가수 곡: 아티스트 일치 곡(가수 이름이 'bts')이 제목 일치 곡보다 앞에 온다.
        assertEquals(
            listOf("BTS/앨범1/봄날.mp3", "BTS/앨범1/Dynamite.mp3"),
            result.artistTracks.map { it.id }
        )
        assertEquals(listOf("기타/bts 커버 모음.mp3"), result.titleTracks.map { it.id })
        assertEquals(
            listOf(
                "BTS/앨범1/봄날.mp3",
                "BTS/앨범1/Dynamite.mp3",
                "기타/bts 커버 모음.mp3"
            ),
            result.tracks.map { it.id }
        )
        // 가수 일치 곡은 제목 일치 목록에 중복으로 들어가지 않는다.
        assertTrue(result.titleTracks.none { it.id in result.artistTracks.map { t -> t.id } })
    }

    @Test
    fun artistNameMatchIsCaseInsensitiveAndTitleMatchKeepsLibraryOrder() {
        val tracks = listOf(
            makeTrack("A/01 문.mp3", "A", "IU"),
            makeTrack("A/02 아이유 팬클럽.mp3", "A", "IU"),
            makeTrack("B/03 아이유.mp3", "B", "someone"),
            makeTrack("C/04 좋은 날.mp3", "C", "아이유"),
            makeTrack("B/05 다른 곡.mp3", "B", "IU")
        )
        val grouping = ArtistIndex.groupTracks(tracks)
        val artists = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))

        val byArtist = LibrarySearch.search(tracks, artists, tree, "아이유")
        assertEquals(listOf("아이유"), byArtist.artists.map { it.name })
        // 아티스트명이 '아이유'인 곡이 제목 일치 곡보다 앞에 온다.
        assertEquals(listOf("C/04 좋은 날.mp3"), byArtist.artistTracks.map { it.id })
        assertEquals(
            listOf("A/02 아이유 팬클럽.mp3", "B/03 아이유.mp3"),
            byArtist.titleTracks.map { it.id }
        )
        assertEquals(
            listOf("C/04 좋은 날.mp3", "A/02 아이유 팬클럽.mp3", "B/03 아이유.mp3"),
            byArtist.tracks.map { it.id }
        )

        val byIu = LibrarySearch.search(tracks, artists, tree, "iu")
        assertEquals(listOf("IU"), byIu.artists.map { it.name })
        assertEquals(3, byIu.artistTracks.size)
        assertTrue(byIu.titleTracks.isEmpty())
    }

    @Test
    fun emptyQueryAndLimitTruncationAreHandled() {
        val tracks = (1..5).map { makeTrack("A/song$it.mp3", "A", "BTS") }
        val grouping = ArtistIndex.groupTracks(tracks)
        val artists = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))

        val empty = LibrarySearch.search(tracks, artists, tree, "   ")
        assertFalse(empty.truncated)
        assertTrue(empty.tracks.isEmpty())
        assertTrue(empty.artists.isEmpty())
        assertTrue(empty.folders.isEmpty())

        val limited = LibrarySearch.search(tracks, artists, tree, "bts", trackLimit = 2)
        assertEquals(2, limited.tracks.size)
        assertTrue(limited.truncated)
    }

    @Test
    fun scanProgressActiveOnlyWhileConnectingOrScanning() {
        assertFalse(ScanProgress().isActive)
        assertTrue(ScanProgress(phase = ScanPhase.CONNECTING).isActive)
        val scanning = ScanProgress(
            phase = ScanPhase.SCANNING,
            currentFolder = "BTS/앨범1",
            trackCount = 120,
            folderCount = 4,
            skippedCount = 1
        )
        assertTrue(scanning.isActive)
        assertEquals("BTS/앨범1", scanning.currentFolder)
        assertEquals(120, scanning.trackCount)
        assertFalse(ScanProgress(phase = ScanPhase.FINISHED, trackCount = 1802).isActive)
        assertFalse(ScanProgress(phase = ScanPhase.FAILED).isActive)
    }
}
