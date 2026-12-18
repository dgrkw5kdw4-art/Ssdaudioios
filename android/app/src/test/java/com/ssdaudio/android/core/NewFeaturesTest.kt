package com.ssdaudio.android.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFeaturesTest {

    private fun makeTrack(
        relativePath: String,
        folderPath: String,
        artist: String? = null,
        lrcUri: String? = null,
        titleOverride: String? = null
    ): TrackItem {
        val fileName = relativePath.substringAfterLast('/')
        val title = titleOverride ?: if (fileName.contains('.')) fileName.substringBeforeLast('.') else fileName
        val ext = if (fileName.contains('.')) fileName.substringAfterLast('.').uppercase() else ""
        return TrackItem(
            id = relativePath,
            uri = "content://ssd/$relativePath",
            name = fileName,
            title = title,
            folderPath = folderPath,
            ext = ext,
            lrcUri = lrcUri,
            lrcLines = emptyList(),
            artist = artist
        )
    }

    // ── 1. SSD 보관함 공통 JSON (SSDAudio_library.json) ─────────────────────────

    @Test
    fun libraryFileRoundTripMatchesSharedSchemaKeys() {
        val file = SSDLibraryFile(
            version = 1,
            updatedAt = 1_790_000_000.5,
            favorites = listOf("A/a.mp3", "B/b.flac"),
            playlists = listOf(
                Playlist(id = "pl-1", name = "드라이브", trackIds = listOf("A/a.mp3", "B/b.flac")),
                Playlist(id = "pl-2", name = "작업", trackIds = emptyList())
            )
        )
        val encoded = LibrarySync.encode(file)
        val root = Json.parseToJsonElement(encoded).jsonObject

        // iOS Codable 과 100% 호환되는 키 이름/타입
        assertEquals(1, root["version"]!!.jsonPrimitive.content.toInt())
        assertEquals(1_790_000_000.5, root["updatedAt"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        assertEquals(2, root["favorites"]!!.jsonArray.size)
        val playlist = root["playlists"]!!.jsonArray[0].jsonObject
        assertEquals("pl-1", playlist["id"]!!.jsonPrimitive.content)
        assertEquals("드라이브", playlist["name"]!!.jsonPrimitive.content)
        assertEquals(2, playlist["trackIds"]!!.jsonArray.size)

        val decoded = LibrarySync.decode(encoded)
        assertNotNull(decoded)
        assertEquals(file, decoded)
    }

    @Test
    fun libraryFileDecodesIosStyleJsonAndToleratesMissingKeys() {
        // iOS JSONEncoder 가 만든 것과 같은 형식 (키 순서만 다름)
        val iosJson = """
            {"favorites":["Pop/BTS - Dynamite.mp3","Jazz/a.flac"],
             "playlists":[{"trackIds":["Pop/BTS - Dynamite.mp3"],"name":"출근길","id":"ios-pl-1"}],
             "updatedAt":1790000123.25,"version":1}
        """.trimIndent()
        val decoded = LibrarySync.decode(iosJson)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.version)
        assertEquals(1_790_000_123.25, decoded.updatedAt, 0.0001)
        assertEquals(listOf("Pop/BTS - Dynamite.mp3", "Jazz/a.flac"), decoded.favorites)
        assertEquals("ios-pl-1", decoded.playlists[0].id)
        assertEquals("출근길", decoded.playlists[0].name)
        assertEquals(listOf("Pop/BTS - Dynamite.mp3"), decoded.playlists[0].trackIds)

        // 필드가 빠진 최소 JSON도 기본값으로 디코딩된다.
        val minimal = LibrarySync.decode("{}")
        assertNotNull(minimal)
        assertEquals(1, minimal!!.version)
        assertEquals(0.0, minimal.updatedAt, 0.0)
        assertTrue(minimal.favorites.isEmpty())
        assertTrue(minimal.playlists.isEmpty())

        // 잘못된 JSON/빈 문자열은 null
        assertNull(LibrarySync.decode("not json"))
        assertNull(LibrarySync.decode(null))
        assertNull(LibrarySync.decode("   "))
    }

    @Test
    fun libraryMergeIsUnionOfFavoritesAndPlaylistsById() {
        val local = SSDLibraryFile(
            version = 1,
            updatedAt = 100.0,
            favorites = listOf("A.mp3", "B.mp3"),
            playlists = listOf(
                Playlist(id = "p1", name = "드라이브", trackIds = listOf("A.mp3", "B.mp3")),
                Playlist(id = "p2", name = "작업", trackIds = listOf("C.mp3"))
            )
        )
        val remote = SSDLibraryFile(
            version = 1,
            updatedAt = 200.0,
            favorites = listOf("B.mp3", "D.mp3"),
            playlists = listOf(
                // 같은 id: 곡 목록 합집합, 이름은 로컬 우선
                Playlist(id = "p1", name = "출근길", trackIds = listOf("C.mp3", "A.mp3")),
                // 원격에만 있는 플레이리스트
                Playlist(id = "p3", name = "밤", trackIds = listOf("D.mp3"))
            )
        )

        val merged = LibrarySync.merge(local, remote, now = 300.0)
        assertEquals(1, merged.version)
        assertEquals(300.0, merged.updatedAt, 0.0)
        // 즐겨찾기 합집합 (로컬 순서 유지 + 원격 신규 추가)
        assertEquals(listOf("A.mp3", "B.mp3", "D.mp3"), merged.favorites)
        // 플레이리스트: 로컬 순서 유지, p1 은 곡 합집합 + 로컬 이름 유지
        assertEquals(listOf("p1", "p2", "p3"), merged.playlists.map { it.id })
        val p1 = merged.playlists.first { it.id == "p1" }
        assertEquals("드라이브", p1.name)
        assertEquals(listOf("A.mp3", "B.mp3", "C.mp3"), p1.trackIds)
        assertEquals(listOf("C.mp3"), merged.playlists.first { it.id == "p2" }.trackIds)
        assertEquals(listOf("D.mp3"), merged.playlists.first { it.id == "p3" }.trackIds)

        // 빈 이름의 로컬 플레이리스트는 원격 이름으로 채워진다.
        val emptyName = LibrarySync.merge(
            SSDLibraryFile(playlists = listOf(Playlist(id = "x", name = "", trackIds = emptyList()))),
            SSDLibraryFile(playlists = listOf(Playlist(id = "x", name = "이름", trackIds = listOf("T.mp3")))),
            now = 1.0
        )
        assertEquals("이름", emptyName.playlists[0].name)
        assertEquals(listOf("T.mp3"), emptyName.playlists[0].trackIds)
    }

    @Test
    fun libraryAutoLoadDecisionUsesUpdatedAtOrEmptyLocal() {
        val local = SSDLibraryFile(updatedAt = 100.0, favorites = listOf("A.mp3"))
        val olderRemote = SSDLibraryFile(updatedAt = 50.0, favorites = listOf("B.mp3"))
        val newerRemote = SSDLibraryFile(updatedAt = 150.0, favorites = listOf("B.mp3"))
        val sameRemote = SSDLibraryFile(updatedAt = 100.0, favorites = listOf("B.mp3"))

        assertFalse(LibrarySync.shouldLoadRemote(local, olderRemote, localIsEmpty = false))
        assertFalse(LibrarySync.shouldLoadRemote(local, sameRemote, localIsEmpty = false))
        assertTrue(LibrarySync.shouldLoadRemote(local, newerRemote, localIsEmpty = false))
        // 로컬이 비어 있으면(첫 설치/새 기기) SSD 파일의 updatedAt 과 무관하게 불러온다.
        assertTrue(LibrarySync.shouldLoadRemote(local, olderRemote, localIsEmpty = true))
        assertTrue(LibrarySync.shouldLoadRemote(SSDLibraryFile(), olderRemote, localIsEmpty = true))

        assertTrue(LibrarySync.isEmpty(SSDLibraryFile()))
        assertFalse(LibrarySync.isEmpty(local))
        assertFalse(LibrarySync.isEmpty(SSDLibraryFile(playlists = listOf(Playlist(name = "p")))))
    }

    // ── 2. 라이브러리 정리 도우미 (중복 곡 · 통계 · 10만 곡 성능) ─────────────────

    @Test
    fun analyzerNormalizesTitlesAndGroupsDuplicates() {
        assertEquals("01lovemeremaster", LibraryAnalyzer.normalizeTitle("01. Love Me - Remaster"))
        assertEquals("봄날", LibraryAnalyzer.normalizeTitle("  봄 날! "))
        assertEquals("track2", LibraryAnalyzer.normalizeTitle("TRACK__2"))
        assertEquals("", LibraryAnalyzer.normalizeTitle(" ... "))

        val tracks = listOf(
            makeTrack("A/Love Me.mp3", "A", artist = "IU", lrcUri = "content://lrc/1"),
            makeTrack("B/LOVE ME.flac", "B", artist = null, lrcUri = null),
            makeTrack("C/love me (Remaster).wav", "C", artist = "IU", lrcUri = "content://lrc/3"),
            makeTrack("A/Unique1.mp3", "A", artist = "BTS", lrcUri = "content://lrc/4"),
            makeTrack("A/Unique2.flac", "A", artist = "BTS", lrcUri = null),
            // 같은 정규화 제목이지만 3개 그룹: "봄날"
            makeTrack("D/봄날.mp3", "D", artist = "BTS", lrcUri = "content://lrc/5"),
            makeTrack("E/봄 날!.m4a", "E", artist = "BTS", lrcUri = "content://lrc/6"),
            makeTrack("A/Unique3.mp3", "A", artist = "BTS", lrcUri = "content://lrc/7")
        )

        val analysis = LibraryAnalyzer.analyze(tracks, skippedCount = 2)
        assertEquals(tracks.size, analysis.totalTracks)
        assertEquals(2, analysis.totalDuplicateGroups)
        // "loveme" 2곡 + "봄날" 2곡 = 4곡
        assertEquals(4, analysis.totalDuplicateTracks)
        assertEquals(2, analysis.duplicateGroups.size)

        val spring = analysis.duplicateGroups.first { it.normalizedTitle == "봄날" }
        assertEquals(2, spring.count)
        assertEquals(listOf("D/봄날.mp3", "E/봄 날!.m4a"), spring.tracks.map { it.id })

        val love = analysis.duplicateGroups.first { it.normalizedTitle == "loveme" }
        // 두 곡("Love Me", "LOVE ME") 모두 잡히고 제목에 "Remaster"가 붙은 곡은 별도 키
        assertEquals(2, love.count)
        // 각 곡의 폴더 경로·확장자로 바로 구분/재생할 수 있다.
        assertEquals(listOf("A", "B"), love.tracks.map { it.folderPath })
        assertEquals(listOf("MP3", "FLAC"), love.tracks.map { it.ext })

        // 정리 통계: .lrc 없음 (B, Unique2) = 2곡, 아티스트 없음 (B) = 1곡, 불량 스킵 = 2건
        assertEquals(2, analysis.noLyricsCount)
        assertEquals(1, analysis.noArtistCount)
        assertEquals(2, analysis.skippedCount)

        // 중복 그룹 정렬: 곡 수 내림차순
        val tieTracks = listOf(
            makeTrack("X/a.mp3", "X"),
            makeTrack("Y/a.mp3", "Y"),
            makeTrack("X/b.mp3", "X"),
            makeTrack("Y/b.mp3", "Y"),
            makeTrack("Z/b.wav", "Z")
        )
        val tie = LibraryAnalyzer.analyze(tieTracks)
        assertEquals("b", tie.duplicateGroups.first().normalizedTitle)
        assertEquals(3, tie.duplicateGroups.first().count)
    }

    @Test
    fun analyzerLimitsToTop100GroupsButReportsTotals() {
        // 서로 다른 중복 그룹 150개 × 2곡 = 300곡
        val tracks = ArrayList<TrackItem>()
        for (i in 0 until 150) {
            tracks.add(makeTrack("G$i/dup$i.mp3", "G$i"))
            tracks.add(makeTrack("H$i/DUP $i.flac", "H$i"))
        }
        val analysis = LibraryAnalyzer.analyze(tracks)
        assertEquals(150, analysis.totalDuplicateGroups)
        assertEquals(300, analysis.totalDuplicateTracks)
        assertEquals(LibraryAnalyzer.DEFAULT_MAX_GROUPS, analysis.duplicateGroups.size)
        assertEquals(100, analysis.duplicateGroups.size)

        val small = LibraryAnalyzer.analyze(tracks, maxGroups = 10)
        assertEquals(10, small.duplicateGroups.size)
        assertEquals(150, small.totalDuplicateGroups)

        // 중복이 없으면 빈 목록
        val unique = LibraryAnalyzer.analyze((0 until 50).map { makeTrack("U/u$it.mp3", "U") })
        assertTrue(unique.duplicateGroups.isEmpty())
        assertEquals(0, unique.totalDuplicateGroups)
        assertEquals(50, unique.noLyricsCount)
        assertEquals(50, unique.noArtistCount)
    }

    @Test
    fun analyzerHandles100kTracksInOneLinearPass() {
        val total = 100_000
        val tracks = ArrayList<TrackItem>(total)
        for (i in 0 until total) {
            // 5,000개 제목을 20번 반복해 5,000개 중복 그룹(각 20곡) + 고유 제목 일부 구성
            val folder = "장르${i % 10}/아티스트${i % 100}"
            val title = if (i < 98_000) "Song ${i % 4900}" else "Unique $i"
            tracks.add(
                makeTrack(
                    relativePath = "$folder/$title.mp3",
                    folderPath = folder,
                    artist = if (i % 3 == 0) null else "Artist ${i % 100}",
                    lrcUri = if (i % 5 == 0) "content://lrc/$i" else null,
                    titleOverride = title
                )
            )
        }

        val start = System.nanoTime()
        val analysis = LibraryAnalyzer.analyze(tracks, skippedCount = 7)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000

        assertEquals(total, analysis.totalTracks)
        assertEquals(4_900, analysis.totalDuplicateGroups)
        assertEquals(98_000, analysis.totalDuplicateTracks)
        assertEquals(100, analysis.duplicateGroups.size)
        assertEquals(20, analysis.duplicateGroups.first().count)
        assertEquals(80_000, analysis.noLyricsCount)   // lrcUri == null 인 곡 (i % 5 != 0)
        assertEquals(7, analysis.skippedCount)
        assertEquals(33_334, analysis.noArtistCount)   // artist == null 인 곡 (i % 3 == 0, 0..99_999)

        println("[100k-analyzer] elapsed=${elapsedMs}ms groups=${analysis.totalDuplicateGroups}")
        assertTrue("analyzer too slow for 100k tracks: ${elapsedMs}ms", elapsedMs < 1500)
    }

    // ── 3. 스마트 믹스 조건 필터 ───────────────────────────────────────────────

    @Test
    fun smartMixFiltersByLosslessLyricsArtistAndExtension() {
        val tracks = listOf(
            makeTrack("A/1.flac", "A", artist = "IU", lrcUri = "content://l/1"),
            makeTrack("A/2.wav", "A", artist = null, lrcUri = null),
            makeTrack("A/3.mp3", "A", artist = "BTS", lrcUri = "content://l/3"),
            makeTrack("A/4.m4a", "A", artist = "  ", lrcUri = null),
            makeTrack("A/5.FLAC", "A", artist = "IU", lrcUri = null),
            makeTrack("A/6.Mp3", "A", artist = "IU", lrcUri = "content://l/6")
        )

        assertEquals(tracks, SmartMix.filter(tracks, SmartMixFilter.ALL))
        assertEquals(
            listOf("A/1.flac", "A/2.wav", "A/5.FLAC"),
            SmartMix.filter(tracks, SmartMixFilter.LOSSLESS).map { it.id }
        )
        assertEquals(
            listOf("A/1.flac", "A/3.mp3", "A/6.Mp3"),
            SmartMix.filter(tracks, SmartMixFilter.HAS_LYRICS).map { it.id }
        )
        assertEquals(
            listOf("A/1.flac", "A/3.mp3", "A/5.FLAC", "A/6.Mp3"),
            SmartMix.filter(tracks, SmartMixFilter.HAS_ARTIST).map { it.id }
        )
        assertEquals(
            listOf("A/3.mp3", "A/6.Mp3"),
            SmartMix.filter(tracks, SmartMixFilter.MP3).map { it.id }
        )
        assertEquals(
            listOf("A/1.flac", "A/5.FLAC"),
            SmartMix.filter(tracks, SmartMixFilter.FLAC).map { it.id }
        )
        assertEquals(
            listOf("A/4.m4a"),
            SmartMix.filter(tracks, SmartMixFilter.M4A).map { it.id }
        )
        // count() 는 filter().size 와 같다.
        for (f in SmartMixFilter.values()) {
            assertEquals(SmartMix.filter(tracks, f).size, SmartMix.count(tracks, f))
        }
    }

    @Test
    fun smartMixFilters100kTracksQuickly() {
        val total = 100_000
        val exts = listOf("FLAC", "WAV", "MP3", "M4A", "AAC")
        val tracks = (0 until total).map { i ->
            makeTrack(
                relativePath = "F${i % 50}/T$i.${exts[i % exts.size].lowercase()}",
                folderPath = "F${i % 50}",
                artist = if (i % 2 == 0) "Artist ${i % 10}" else null,
                lrcUri = if (i % 4 == 0) "content://l/$i" else null,
                titleOverride = "T$i"
            )
        }
        val start = System.nanoTime()
        val lossless = SmartMix.filter(tracks, SmartMixFilter.LOSSLESS)
        val lyrics = SmartMix.filter(tracks, SmartMixFilter.HAS_LYRICS)
        val flac = SmartMix.filter(tracks, SmartMixFilter.FLAC)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000

        assertEquals(40_000, lossless.size)  // FLAC + WAV (2/5)
        assertEquals(25_000, lyrics.size)    // i % 4 == 0
        assertEquals(20_000, flac.size)
        assertTrue("smart mix too slow: ${elapsedMs}ms", elapsedMs < 1000)
    }

    // ── 4. 크로스페이드 볼륨 엔벨로프 ──────────────────────────────────────────

    @Test
    fun crossfadeEnvelopeAndValidSeconds() {
        assertEquals(listOf(0, 2, 4, 6), Crossfade.VALID_SECONDS)
        assertEquals(4, Crossfade.normalizeSeconds(4))
        assertEquals(0, Crossfade.normalizeSeconds(3))
        assertEquals(0, Crossfade.normalizeSeconds(-2))

        // 페이드아웃: 남은 시간 2초 구간에서 1 -> 0 선형
        assertEquals(1f, Crossfade.fadeOutFactor(2_000, 2_000), 0.0001f)
        assertEquals(0.5f, Crossfade.fadeOutFactor(1_000, 2_000), 0.0001f)
        assertEquals(0.25f, Crossfade.fadeOutFactor(500, 2_000), 0.0001f)
        assertEquals(0f, Crossfade.fadeOutFactor(0, 2_000), 0.0001f)
        assertEquals(1f, Crossfade.fadeOutFactor(5_000, 2_000), 0.0001f)
        // 크로스페이드 꺼짐(0ms)이면 항상 1
        assertEquals(1f, Crossfade.fadeOutFactor(100, 0), 0.0001f)
        assertEquals(1f, Crossfade.fadeInFactor(0, 0), 0.0001f)

        // 페이드인: 시작 후 2초 동안 0 -> 1
        assertEquals(0f, Crossfade.fadeInFactor(0, 2_000), 0.0001f)
        assertEquals(0.5f, Crossfade.fadeInFactor(1_000, 2_000), 0.0001f)
        assertEquals(1f, Crossfade.fadeInFactor(2_000, 2_000), 0.0001f)
        assertEquals(1f, Crossfade.fadeInFactor(10_000, 2_000), 0.0001f)

        // 실제 볼륨 = 기본 볼륨(평준화 0.9 / 기본 1.0) × 페이드 계수
        assertEquals(0.45f, Crossfade.effectiveVolume(0.9f, fadeIn = 1f, fadeOut = 0.5f), 0.0001f)
        assertEquals(0.2f, Crossfade.effectiveVolume(1.0f, fadeIn = 0.2f, fadeOut = 0.5f), 0.0001f)
        assertEquals(0.9f, Crossfade.effectiveVolume(0.9f), 0.0001f)
    }
}
