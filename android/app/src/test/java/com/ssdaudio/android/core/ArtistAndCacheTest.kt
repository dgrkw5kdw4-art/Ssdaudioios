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
    fun searchTracksMatchesTitleOnlyAndArtistsAreFoundSeparately() {
        val tracks = listOf(
            makeTrack("K-Pop/a.mp3", "K-Pop", artist = "BTS"),
            makeTrack("K-Pop/b.mp3", "K-Pop", artist = "아이유"),
            makeTrack("Jazz/c.mp3", "Jazz", artist = "Miles Davis"),
            makeTrack("Jazz/d.mp3", "Jazz", artist = null)
        )

        // 곡 검색(searchTracks)은 제목에만 반영: 아티스트명·폴더 경로만 맞는 곡은 곡 섹션에 섞이지 않는다.
        assertTrue(FolderTree.searchTracks(tracks, "bts", 200).first.isEmpty())
        assertTrue(FolderTree.searchTracks(tracks, "아이유", 200).first.isEmpty())
        assertTrue(FolderTree.searchTracks(tracks, "davis", 200).first.isEmpty())
        assertTrue(FolderTree.searchTracks(tracks, "k-pop", 200).first.isEmpty())
        // 제목 매칭은 그대로 동작한다.
        assertEquals(listOf("K-Pop/a.mp3"), FolderTree.searchTracks(tracks, "a", 200).first.map { it.id })

        // 아티스트는 이름 검색(searchArtists)과 가수 폴더 검색(searchFolders)으로 먼저 찾는다.
        val grouping = ArtistIndex.groupTracks(tracks)
        val summaries = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        assertEquals(listOf("BTS"), ArtistIndex.searchArtists(summaries, "bts", 10).map { it.name })
        assertEquals(listOf("아이유"), ArtistIndex.searchArtists(summaries, "아이유", 10).map { it.name })

        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))
        assertEquals(listOf("K-Pop"), FolderTree.searchFolders(tree, "k-pop", 50).map { it.path })

        assertTrue(FolderTree.searchTracks(tracks, "존재하지않음", 200).first.isEmpty())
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

        // 검색: 대소문자 무시 + limit + 초성 검색(v10: "ㅇ" → 아이유)
        val found = ArtistIndex.searchArtists(summaries, "bt", 10)
        assertEquals(listOf(bts), found)
        val choseong = ArtistIndex.searchArtists(summaries, "ㅇ", 10)
        assertEquals(listOf(iu), choseong)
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
        // folderMtimes 키가 없는 기존 캐시는 빈 맵으로 디코딩된다.
        assertTrue(decoded.folderMtimes.isEmpty())
    }

    @Test
    fun incrementalScanReusesUnchangedFoldersAndRescansChangedOnes() {
        val audioExts = setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus")
        val previous = LibraryIndexCache(
            rootTreeUri = "content://tree/primary%3AMusic",
            rootDocId = "root",
            rootName = "Music",
            savedAt = 100L,
            tracks = listOf(
                CachedTrack("A/a1.mp3", "d-a1", "a1.mp3", "a1", "A", "MP3", artist = "OldArtist", artistChecked = true),
                CachedTrack("B/b1.mp3", "d-b1", "b1.mp3", "b1", "B", "MP3"),
                CachedTrack("C/c1.mp3", "d-c1", "c1.mp3", "c1", "C", "MP3")
            ),
            skippedFiles = listOf(SkippedFile("A/bad.mp3", "0바이트 파일")),
            folderMtimes = mapOf("루트" to 100L, "A" to 111L, "B" to 222L, "C" to 333L)
        )
        // A 는 수정 시각 그대로, B 는 파일 변경으로 mtime 변경, C 폴더는 삭제됨.
        val folders = listOf(
            IncrementalScanBuilder.FolderScan("루트", 100L, emptyList()),
            IncrementalScanBuilder.FolderScan(
                "A", 111L,
                listOf(
                    ScannedFile("d-a1", "A/a1.mp3", "a1.mp3", 4L),
                    ScannedFile("d-bad", "A/bad.mp3", "bad.mp3", 0L)
                )
            ),
            IncrementalScanBuilder.FolderScan(
                "B", 299L,
                listOf(
                    ScannedFile("d-b1", "B/b1.mp3", "b1.mp3", 4L),
                    ScannedFile("d-b2", "B/BTS - New.mp3", "BTS - New.mp3", 12L)
                )
            )
        )

        val result = IncrementalScanBuilder.build(
            folders = folders,
            audioExts = audioExts,
            previousCache = previous,
            uriFor = { docId -> "content://ssd/$docId" }
        )

        assertEquals(listOf("B"), result.rescannedFolders)
        assertTrue(result.reusedFolders.contains("A"))
        assertEquals(
            setOf("A/a1.mp3", "B/b1.mp3", "B/BTS - New.mp3"),
            result.tracks.map { it.id }.toSet()
        )
        // A 는 캐시의 artist/artistChecked 를 그대로 재사용하고, B 는 새로 스캔해 가수를 추론한다.
        val a1 = result.cachedTracks.first { it.id == "A/a1.mp3" }
        assertEquals("OldArtist", a1.artist)
        assertTrue(a1.artistChecked)
        assertEquals("BTS", result.tracks.first { it.id == "B/BTS - New.mp3" }.artist)
        // 삭제된 C 폴더의 곡은 정리된다.
        assertTrue(result.tracks.none { it.folderPath == "C" })
        // 재사용한 A 폴더의 이전 불량 기록은 유지된다.
        assertTrue(result.skipped.any { it.path == "A/bad.mp3" })
        assertEquals(299L, result.folderMtimes["B"])
        assertEquals(111L, result.folderMtimes["A"])

        // 캐시가 없으면 모든 폴더를 다시 스캔한다.
        val full = IncrementalScanBuilder.build(
            folders = folders,
            audioExts = audioExts,
            previousCache = null,
            uriFor = { docId -> "content://ssd/$docId" }
        )
        assertTrue(full.rescannedFolders.containsAll(listOf("A", "B")))
        assertEquals(3, full.tracks.size)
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
