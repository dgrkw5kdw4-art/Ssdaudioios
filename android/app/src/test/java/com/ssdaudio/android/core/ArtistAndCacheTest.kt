package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistAndCacheTest {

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
    fun infersArtistFromFileName() {
        assertEquals("BTS", ArtistIndex.inferFromFileName("BTS - Dynamite"))
        assertEquals("아이유", ArtistIndex.inferFromFileName("아이유 - 밤편지"))
        // 여러 구분자가 있으면 첫 구분자만 가수로 사용한다.
        assertEquals("A", ArtistIndex.inferFromFileName("A - B - C"))
        // 구분자가 없거나 가수/제목이 비면 null
        assertNull(ArtistIndex.inferFromFileName("Track01"))
        assertNull(ArtistIndex.inferFromFileName("가수-제목"))
        assertNull(ArtistIndex.inferFromFileName(" - 제목"))
        assertNull(ArtistIndex.inferFromFileName("가수 - "))
        assertNull(ArtistIndex.inferFromFileName(""))
    }

    @Test
    fun searchTracksMatchesArtistCaseInsensitively() {
        val tracks = listOf(
            makeTrack("K-Pop/a.mp3", "K-Pop", artist = "BTS"),
            makeTrack("K-Pop/b.mp3", "K-Pop", artist = "아이유"),
            makeTrack("Jazz/c.mp3", "Jazz", artist = "Miles Davis"),
            makeTrack("Jazz/d.mp3", "Jazz", artist = null)
        )

        val bts = FolderTree.searchTracks(tracks, "bts", 200)
        assertEquals(listOf("K-Pop/a.mp3"), bts.first.map { it.id })
        assertFalse(bts.second)

        val korean = FolderTree.searchTracks(tracks, "아이유", 200)
        assertEquals(listOf("K-Pop/b.mp3"), korean.first.map { it.id })

        // 가수 + 파일명/제목 어느 쪽으로도 매칭된다.
        val davis = FolderTree.searchTracks(tracks, "davis", 200)
        assertEquals(listOf("Jazz/c.mp3"), davis.first.map { it.id })

        // artist 가 null 인 곡이 섞여 있어도 안전하다.
        val none = FolderTree.searchTracks(tracks, "존재하지않음", 200)
        assertTrue(none.first.isEmpty())
    }

    @Test
    fun groupsTracksByArtistAndBuildsSummaries() {
        val tracks = listOf(
            makeTrack("1/a.mp3", "1", artist = "BTS"),
            makeTrack("1/b.mp3", "1", artist = "bts"),      // 대소문자만 다르면 같은 가수로 묶는다.
            makeTrack("2/c.mp3", "2", artist = "아이유"),
            makeTrack("2/d.mp3", "2", artist = null),
            makeTrack("2/e.mp3", "2", artist = "  ")
        )

        val grouping = ArtistIndex.groupTracks(tracks)
        assertEquals(2, grouping.idsByKey.size)
        val btsKey = ArtistIndex.key("BTS")
        assertEquals(listOf("1/a.mp3", "1/b.mp3"), grouping.idsByKey[btsKey])
        assertEquals("BTS", grouping.nameByKey[btsKey])

        val summaries = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        assertEquals(2, summaries.size)
        val bts = summaries.first { it.name.equals("BTS", ignoreCase = true) }
        assertEquals(2, bts.trackCount)
        val iu = summaries.first { it.name == "아이유" }
        assertEquals(1, iu.trackCount)

        // 검색: 대소문자 무시 + limit
        val found = ArtistIndex.searchArtists(summaries, "bt", 10)
        assertEquals(listOf(bts), found)
        val limited = ArtistIndex.searchArtists(summaries, "ㅇ", 10)
        assertTrue(limited.isEmpty())
        assertTrue(ArtistIndex.searchArtists(summaries, "   ", 10).isEmpty())
        assertTrue(ArtistIndex.searchArtists(summaries, "b", 0).isEmpty())
    }

    @Test
    fun searchFoldersFindsArtistFoldersByNameAndPath() {
        val tracks = listOf(
            makeTrack("BTS/앨범1/01.mp3", "BTS/앨범1", "BTS"),
            makeTrack("BTS/앨범2/02.mp3", "BTS/앨범2", "BTS"),
            makeTrack("Jazz/Ballad/a.mp3", "Jazz/Ballad", "Miles Davis"),
            makeTrack("Classical/Piano/b.mp3", "Classical/Piano", "Bach")
        )
        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))

        // 가수 이름의 폴더와 그 하위 폴더(경로에 가수명 포함)가 함께 찾아진다.
        val bts = FolderTree.searchFolders(tree, "bts", 50)
        assertEquals(listOf("BTS", "BTS/앨범1", "BTS/앨범2"), bts.map { it.path })

        // 폴더 '이름' 매칭 (Jazz/Ballad 의 Ballad)
        val ballad = FolderTree.searchFolders(tree, "ballad", 50)
        assertEquals(listOf("Jazz/Ballad"), ballad.map { it.path })

        // 폴더 '경로' 매칭 (jazz/b)
        val pathMatch = FolderTree.searchFolders(tree, "jazz/b", 50)
        assertEquals(listOf("Jazz/Ballad"), pathMatch.map { it.path })

        // 대소문자 무시 + 상한
        val limited = FolderTree.searchFolders(tree, "JAZZ", 1)
        assertEquals(listOf("Jazz"), limited.map { it.path })
        assertEquals(listOf("Jazz", "Jazz/Ballad"), FolderTree.searchFolders(tree, "JAZZ", 50).map { it.path })

        assertTrue(FolderTree.searchFolders(tree, "   ", 50).isEmpty())
        assertTrue(FolderTree.searchFolders(tree, "jazz", 0).isEmpty())
        assertTrue(FolderTree.searchFolders(tree, "없는폴더", 50).isEmpty())
    }

    @Test
    fun scanBuilderInfersArtistAndSkipsZeroByteFiles() {
        val audioExts = setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus")
        val files = listOf(
            ScannedFile("d1", "Pop/BTS - Dynamite.mp3", "BTS - Dynamite.mp3", size = 1234L),
            ScannedFile("d2", "Pop/broken.mp3", "broken.mp3", size = 0L),               // 0바이트 오디오
            ScannedFile("d3", "Pop/no_artist.mp3", "no_artist.mp3", size = 2048L),      // 태그 인덱싱 대상
            ScannedFile("l1", "Pop/BTS - Dynamite.lrc", "BTS - Dynamite.lrc", size = 50L),
            ScannedFile("l2", "Pop/empty.lrc", "empty.lrc", size = 0L),                 // 0바이트 LRC
            ScannedFile("d4", "Pop/zero.m4a", "zero.m4a", size = -1L)                   // 비정상 크기
        )

        val outcome = ScanBuilder.build(
            files = files,
            audioExts = audioExts,
            uriFor = { docId -> "content://ssd/$docId" }
        )

        // 정상 곡은 모두 로드된다.
        assertEquals(listOf("Pop/BTS - Dynamite.mp3", "Pop/no_artist.mp3"), outcome.tracks.map { it.id })
        assertEquals(1, outcome.lrcCount)

        val first = outcome.tracks.first { it.id == "Pop/BTS - Dynamite.mp3" }
        assertEquals("BTS", first.artist)
        assertEquals("BTS - Dynamite", first.title)
        assertEquals("content://ssd/l1", first.lrcUri)
        // 파일명에서 가수를 추론한 곡은 캐시에도 artist 가 저장된다.
        val cachedFirst = outcome.cachedTracks.first { it.id == first.id }
        assertEquals("BTS", cachedFirst.artist)
        assertTrue(cachedFirst.artistChecked)

        // 구분자가 없는 곡은 artist 가 null 이고 태그 인덱싱 대상으로 남는다.
        val second = outcome.tracks.first { it.id == "Pop/no_artist.mp3" }
        assertNull(second.artist)
        val cachedSecond = outcome.cachedTracks.first { it.id == second.id }
        assertNull(cachedSecond.artist)
        assertFalse(cachedSecond.artistChecked)

        // 불량(0바이트) 파일은 스킵되고 경로·사유가 기록된다.
        val skippedByPath = outcome.skipped.associate { it.path to it.reason }
        assertEquals("0바이트 파일", skippedByPath["Pop/broken.mp3"])
        assertEquals("0바이트 파일", skippedByPath["Pop/zero.m4a"])
        assertEquals("0바이트 LRC 파일", skippedByPath["Pop/empty.lrc"])
        assertEquals(3, outcome.skipped.size)
    }

    @Test
    fun cachedTrackDecodesLegacyJsonWithoutArtistKey() {
        // artist / artistChecked / skippedFiles 키가 없는 기존 캐시 JSON
        val legacy = """
            {
              "version": 1,
              "rootTreeUri": "content://tree/primary%3AMusic",
              "rootDocId": "primary:Music",
              "rootName": "Music",
              "savedAt": 1700000000000,
              "tracks": [
                {
                  "id": "Pop/Song.mp3",
                  "docId": "doc-1",
                  "name": "Song.mp3",
                  "title": "Song",
                  "folderPath": "Pop",
                  "ext": "MP3",
                  "lrcRelPath": null,
                  "lrcDocId": null
                }
              ]
            }
        """.trimIndent()

        val decoded = IndexCacheCodec.decode(legacy)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.tracks.size)
        val track = decoded.tracks[0]
        assertEquals("Pop/Song.mp3", track.id)
        assertNull(track.artist)
        assertFalse(track.artistChecked)
        assertTrue(decoded.skippedFiles.isEmpty())
    }

    @Test
    fun cacheRoundTripPreservesArtistAndSkippedFiles() {
        val cache = LibraryIndexCache(
            rootTreeUri = "content://tree/primary%3AMusic",
            rootDocId = "primary:Music",
            rootName = "Music",
            savedAt = 1234L,
            tracks = listOf(
                CachedTrack(
                    id = "Pop/BTS - Dynamite.mp3",
                    docId = "d1",
                    name = "BTS - Dynamite.mp3",
                    title = "BTS - Dynamite",
                    folderPath = "Pop",
                    ext = "MP3",
                    artist = "BTS",
                    artistChecked = true
                ),
                CachedTrack(
                    id = "Pop/plain.mp3",
                    docId = "d2",
                    name = "plain.mp3",
                    title = "plain",
                    folderPath = "Pop",
                    ext = "MP3",
                    artist = "방탄소년단",
                    artistChecked = true
                )
            ),
            skippedFiles = listOf(SkippedFile("Pop/broken.mp3", "0바이트 파일"))
        )

        val encoded = IndexCacheCodec.encode(cache)
        val decoded = IndexCacheCodec.decode(encoded)
        assertNotNull(decoded)
        decoded!!
        assertEquals("BTS", decoded.tracks[0].artist)
        assertTrue(decoded.tracks[0].artistChecked)
        assertEquals("방탄소년단", decoded.tracks[1].artist)
        assertEquals(listOf(SkippedFile("Pop/broken.mp3", "0바이트 파일")), decoded.skippedFiles)
        // null 필드는 생략되어 캐시 크기를 불리지 않는다.
        assertFalse(encoded.contains("\"artist\":null"))
    }
}
