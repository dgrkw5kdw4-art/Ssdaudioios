package com.ssdaudio.android.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdIndexTest {

    // ── 1. SSD 공용 인덱스 공통 JSON (SSDAudio_index.json) ─────────────────────

    @Test
    fun ssdIndexFileRoundTripMatchesSharedSchemaKeys() {
        val file = SsdIndexFile(
            version = 1,
            updatedAt = 1_790_000_000.5,
            tracks = listOf(
                SsdIndexTrack(
                    id = "가요/ㄱ/김광석/서른즈음에.mp3",
                    name = "서른즈음에.mp3",
                    title = "서른즈음에",
                    artist = "김광석",
                    ext = "MP3",
                    folderPath = "가요/ㄱ/김광석",
                    hasLrc = true,
                    lrcPath = "가요/ㄱ/김광석/서른즈음에.lrc"
                ),
                SsdIndexTrack(
                    id = "Pop/BTS - Dynamite.flac",
                    name = "BTS - Dynamite.flac",
                    title = "BTS - Dynamite",
                    artist = null,
                    ext = "FLAC",
                    folderPath = "Pop",
                    hasLrc = false,
                    lrcPath = null
                )
            ),
            skippedFiles = listOf("가요/손상된 파일.mp3"),
            folderMtimes = mapOf("루트" to 1_790_000_000.25, "가요/ㄱ/김광석" to 1_789_999_000.5)
        )
        val encoded = SsdIndexSync.encode(file)
        val root = Json.parseToJsonElement(encoded).jsonObject

        // iOS Codable(`SSDIndexFile`/`SSDIndexTrack`) 과 100% 호환되는 키 이름/타입
        assertEquals(1, root["version"]!!.jsonPrimitive.content.toInt())
        assertEquals(1_790_000_000.5, root["updatedAt"]!!.jsonPrimitive.content.toDouble(), 0.0001)
        val tracks = root["tracks"]!!.jsonArray
        assertEquals(2, tracks.size)
        val first = tracks[0].jsonObject
        assertEquals("가요/ㄱ/김광석/서른즈음에.mp3", first["id"]!!.jsonPrimitive.content)
        assertEquals("서른즈음에.mp3", first["name"]!!.jsonPrimitive.content)
        assertEquals("서른즈음에", first["title"]!!.jsonPrimitive.content)
        assertEquals("김광석", first["artist"]!!.jsonPrimitive.content)
        assertEquals("MP3", first["ext"]!!.jsonPrimitive.content)
        assertEquals("가요/ㄱ/김광석", first["folderPath"]!!.jsonPrimitive.content)
        assertTrue(first["hasLrc"]!!.jsonPrimitive.booleanOrNull == true)
        assertEquals("가요/ㄱ/김광석/서른즈음에.lrc", first["lrcPath"]!!.jsonPrimitive.content)
        // SAF 문서 ID 는 공용 인덱스에 넣지 않는다. (상대 경로 id 만 사용)
        assertFalse(first.containsKey("docId"))

        val second = tracks[1].jsonObject
        assertEquals("Pop/BTS - Dynamite.flac", second["id"]!!.jsonPrimitive.content)
        assertEquals(false, second["hasLrc"]!!.jsonPrimitive.booleanOrNull)
        // 값이 없는 선택 필드(artist, lrcPath)는 JSON 에서 생략된다.
        assertFalse(second.containsKey("artist"))
        assertFalse(second.containsKey("lrcPath"))

        val skipped = root["skippedFiles"]!!.jsonArray
        assertEquals(1, skipped.size)
        assertEquals("가요/손상된 파일.mp3", skipped[0].jsonPrimitive.content)
        val mtimes = root["folderMtimes"]!!.jsonObject
        assertEquals(2, mtimes.size)
        assertEquals(1_790_000_000.25, mtimes["루트"]!!.jsonPrimitive.content.toDouble(), 0.0001)

        // 라운드트립
        val decoded = SsdIndexSync.decode(encoded)
        assertNotNull(decoded)
        assertEquals(file, decoded)
    }

    @Test
    fun ssdIndexFileDecodesIosStyleJsonAndToleratesMissingKeys() {
        // iOS JSONEncoder(outputFormatting: .sortedKeys) 가 만든 것과 같은 형식
        val iosJson = """
            {"folderMtimes":{"Pop":1789999000.25,"루트":1790000000.5},"skippedFiles":["Pop/0바이트.mp3"],
             "tracks":[
               {"artist":"김광석","ext":"MP3","folderPath":"가요/ㄱ/김광석","hasLrc":true,"id":"가요/ㄱ/김광석/서른즈음에.mp3","lrcPath":"가요/ㄱ/김광석/서른즈음에.lrc","name":"서른즈음에.mp3","title":"서른즈음에"},
               {"ext":"FLAC","folderPath":"Pop","hasLrc":false,"id":"Pop/BTS - Dynamite.flac","name":"BTS - Dynamite.flac","title":"BTS - Dynamite"}
             ],
             "updatedAt":1790000123.25,"version":1}
        """.trimIndent()
        val decoded = SsdIndexSync.decode(iosJson)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.version)
        assertEquals(1_790_000_123.25, decoded.updatedAt, 0.0001)
        assertEquals(2, decoded.tracks.size)
        assertEquals("김광석", decoded.tracks[0].artist)
        assertTrue(decoded.tracks[0].hasLrc)
        assertEquals("가요/ㄱ/김광석/서른즈음에.lrc", decoded.tracks[0].lrcPath)
        assertNull(decoded.tracks[1].artist)
        assertFalse(decoded.tracks[1].hasLrc)
        assertNull(decoded.tracks[1].lrcPath)
        assertEquals(listOf("Pop/0바이트.mp3"), decoded.skippedFiles)
        assertEquals(1_790_000_000.5, decoded.folderMtimes["루트"] ?: -1.0, 0.0001)

        // 필드가 빠진 최소 JSON도 기본값으로 디코딩된다.
        val minimal = SsdIndexSync.decode("{}")
        assertNotNull(minimal)
        assertEquals(1, minimal!!.version)
        assertEquals(0.0, minimal.updatedAt, 0.0)
        assertTrue(minimal.tracks.isEmpty())
        assertTrue(minimal.skippedFiles.isEmpty())
        assertTrue(minimal.folderMtimes.isEmpty())

        // hasLrc 가 없어도 lrcPath 가 있으면 가사 있음으로 본다. (iOS 디코더와 동일)
        val lrcOnly = SsdIndexSync.decode("""{"tracks":[{"id":"A/a.mp3","lrcPath":"A/a.lrc"}]}""")
        assertNotNull(lrcOnly)
        assertTrue(lrcOnly!!.tracks[0].hasLrc)
        assertEquals("A/a.lrc", lrcOnly.tracks[0].lrcPath)
        assertEquals(SSD_ROOT_FOLDER_PATH, lrcOnly.tracks[0].folderPath)

        // 잘못된 JSON/빈 문자열은 null
        assertNull(SsdIndexSync.decode("not json"))
        assertNull(SsdIndexSync.decode(null))
        assertNull(SsdIndexSync.decode("   "))
    }

    // ── 2. CachedTrack → 공용 인덱스 만들기 (Android 저장) ────────────────────

    @Test
    fun ssdIndexMakeFileFromCachedTracksConvertsPathsAndMtimes() {
        val cached = listOf(
            CachedTrack(
                id = "가요/ㄱ/김광석/서른즈음에.mp3",
                docId = "primary:가요/ㄱ/김광석/서른즈음에.mp3",
                name = "서른즈음에.mp3",
                title = "서른즈음에",
                folderPath = "가요/ㄱ/김광석",
                ext = "MP3",
                lrcRelPath = "가요/ㄱ/김광석/서른즈음에.lrc",
                lrcDocId = "primary:가요/ㄱ/김광석/서른즈음에.lrc",
                artist = "김광석",
                artistChecked = true
            ),
            CachedTrack(
                id = "Pop/BTS - Dynamite.flac",
                docId = "primary:Pop/BTS - Dynamite.flac",
                name = "BTS - Dynamite.flac",
                title = "BTS - Dynamite",
                folderPath = "Pop",
                ext = "FLAC",
                artist = "  ",
                artistChecked = false
            ),
            CachedTrack(
                id = "루트곡.mp3",
                docId = "primary:루트곡.mp3",
                name = "루트곡.mp3",
                title = "루트곡",
                folderPath = SSD_ROOT_FOLDER_PATH,
                ext = "MP3"
            )
        )
        val mtimesMs = mapOf("루트" to 1_790_000_000_500L, "가요/ㄱ/김광석" to 1_789_999_000_250L)
        val file = SsdIndexSync.makeFile(
            tracks = cached,
            skippedPaths = listOf("Pop/0바이트.mp3"),
            folderMtimesMs = mtimesMs,
            updatedAt = 1_790_000_001.0
        )
        assertEquals(SsdIndexSync.CURRENT_VERSION, file.version)
        assertEquals(1_790_000_001.0, file.updatedAt, 0.0)
        assertEquals(3, file.tracks.size)

        val first = file.tracks[0]
        assertEquals("가요/ㄱ/김광석/서른즈음에.mp3", first.id)
        assertEquals("김광석", first.artist)
        assertEquals("MP3", first.ext)
        assertEquals("가요/ㄱ/김광석", first.folderPath)
        assertTrue(first.hasLrc)
        assertEquals("가요/ㄱ/김광석/서른즈음에.lrc", first.lrcPath)

        val second = file.tracks[1]
        assertNull(second.artist) // 공백 가수는 생략
        assertFalse(second.hasLrc)
        assertNull(second.lrcPath)

        assertEquals(SSD_ROOT_FOLDER_PATH, file.tracks[2].folderPath)
        assertEquals(listOf("Pop/0바이트.mp3"), file.skippedFiles)
        // 내부 캐시는 ms, 공용 인덱스는 초(epoch seconds) 단위로 기록한다.
        assertEquals(1_790_000_000.5, file.folderMtimes["루트"] ?: -1.0, 0.0001)
        assertEquals(1_789_999_000.25, file.folderMtimes["가요/ㄱ/김광석"] ?: -1.0, 0.0001)

        // 인코딩 결과에 docId 가 새지 않는다.
        val text = SsdIndexSync.encode(file)
        assertFalse(text.contains("docId"))
    }

    // ── 3. 공용 인덱스 → TrackItem/FolderTree/가수/캐시 복원 ───────────────────

    @Test
    fun ssdIndexRestoresTracksFolderTreeArtistsAndCache() {
        val file = SsdIndexFile(
            version = 1,
            updatedAt = 1_790_000_000.0,
            tracks = listOf(
                SsdIndexTrack(
                    id = "가요/ㄱ/김광석/서른즈음에.mp3",
                    name = "서른즈음에.mp3",
                    title = "서른즈음에",
                    artist = "김광석",
                    ext = "MP3",
                    folderPath = "가요/ㄱ/김광석",
                    hasLrc = true,
                    lrcPath = "가요/ㄱ/김광석/서른즈음에.lrc"
                ),
                SsdIndexTrack(
                    id = "가요/ㄱ/김광석/먼지가 되어.flac",
                    name = "먼지가 되어.flac",
                    title = "먼지가 되어",
                    ext = "FLAC",
                    folderPath = "가요/ㄱ/김광석"
                ),
                SsdIndexTrack(
                    id = "Pop/BTS - Dynamite.m4a",
                    name = "BTS - Dynamite.m4a",
                    title = "BTS - Dynamite",
                    artist = "BTS",
                    ext = "M4A",
                    folderPath = "Pop",
                    hasLrc = true,
                    lrcPath = "Pop/BTS - Dynamite.lrc"
                ),
                SsdIndexTrack(
                    id = "루트곡.mp3",
                    name = "루트곡.mp3",
                    title = "루트곡",
                    ext = "MP3",
                    folderPath = SSD_ROOT_FOLDER_PATH
                )
            ),
            skippedFiles = listOf("Pop/0바이트.mp3"),
            folderMtimes = mapOf("루트" to 1_790_000_000.0, "가요/ㄱ/김광석" to 1_789_999_000.25)
        )

        // 1) TrackItem 복원: 상대 경로 id 유지, SAF URI 는 비워 두고 재생 시점에 찾는다.
        val tracks = SsdIndexSync.toTrackItems(file)
        assertEquals(4, tracks.size)
        assertEquals(file.tracks.map { it.id }, tracks.map { it.id })
        assertTrue(tracks.all { it.uri.isEmpty() })
        assertTrue(tracks.all { it.lrcUri == null })
        assertEquals("가요/ㄱ/김광석/서른즈음에.lrc", tracks[0].lrcRelPath)
        assertEquals("서른즈음에.mp3", tracks[0].name)
        assertEquals("서른즈음에", tracks[0].title)
        assertEquals("김광석", tracks[0].artist)
        assertEquals("MP3", tracks[0].ext)
        assertEquals("가요/ㄱ/김광석", tracks[0].folderPath)
        assertNull(tracks[1].lrcRelPath)
        assertNull(tracks[1].artist)
        assertEquals("Pop/BTS - Dynamite.lrc", tracks[2].lrcRelPath)
        assertEquals(SSD_ROOT_FOLDER_PATH, tracks[3].folderPath)

        // 2) 폴더 트리: 가요 → ㄱ → 김광석(직속 2) / Pop(1), 루트 직속 곡은 합성 노드 없음
        val byFolder = FolderTree.groupTracksByFolder(tracks)
        val tree = FolderTree.buildFolderTree(byFolder)
        assertEquals(2, tree.size)
        val korean = tree.first { it.path == "가요" }
        assertEquals(2, korean.trackCount)
        assertEquals(0, korean.directTrackCount)
        val genre = korean.children.first()
        assertEquals("가요/ㄱ", genre.path)
        assertEquals("ㄱ", genre.name)
        val gwangseok = genre.children.first()
        assertEquals("가요/ㄱ/김광석", gwangseok.path)
        assertEquals("김광석", gwangseok.name)
        assertEquals(2, gwangseok.trackCount)
        assertEquals(2, gwangseok.directTrackCount)
        assertNull(FolderTree.findNode(tree, SSD_ROOT_FOLDER_PATH))

        // 3) 가수 인덱스
        val grouping = ArtistIndex.groupTracks(tracks)
        assertEquals(listOf("가요/ㄱ/김광석/서른즈음에.mp3"), grouping.idsByKey[ArtistIndex.key("김광석")])
        assertEquals("김광석", grouping.nameByKey[ArtistIndex.key("김광석")])
        assertEquals(listOf("Pop/BTS - Dynamite.m4a"), grouping.idsByKey[ArtistIndex.key("BTS")])

        // 4) 로컬 캐시 메타데이터 (docId 없음 → 다음 실행에서도 재생 시점에 URI 탐색)
        val cached = SsdIndexSync.cachedTracks(file)
        assertEquals(4, cached.size)
        assertEquals("", cached[0].docId)
        assertNull(cached[0].lrcDocId)
        assertEquals("가요/ㄱ/김광석/서른즈음에.lrc", cached[0].lrcRelPath)
        assertEquals("김광석", cached[0].artist)
        assertTrue(cached[0].artistChecked)
        assertNull(cached[1].lrcRelPath)
        assertFalse(cached[1].artistChecked)
        assertEquals(file.tracks.map { it.id }, cached.map { it.id })

        // 5) 불량 파일·폴더 수정 시각(초 → ms)
        val skipped = SsdIndexSync.skippedFiles(file)
        assertEquals(listOf("Pop/0바이트.mp3"), skipped.map { it.path })
        assertEquals(SsdIndexSync.SKIPPED_REASON_FROM_INDEX, skipped[0].reason)
        val mtimesMs = SsdIndexSync.folderMtimesMs(file)
        assertEquals(1_790_000_000_000L, mtimesMs["루트"])
        assertEquals(1_789_999_000_250L, mtimesMs["가요/ㄱ/김광석"])
    }
}
