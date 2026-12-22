package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringWriter
import java.io.Writer

/**
 * 스캔 완료 직후 경로의 크래시 방어 테스트.
 * - 대용량 인덱스 JSON 스트리밍 저장(문자열 폭주 없이 Writer 로 흘려 쓰기)
 * - 특수문자 이스케이프 라운드트립
 * - 쓰기 실패(IOException) 시 예외를 삼키고 false 반환
 * - 중복 key(곡 id·불량 경로·플레이리스트 id) 제거로 LazyColumn 크래시 방지
 */
class ScanCompletionSafetyTest {

    private fun cachedTrack(i: Int): CachedTrack = CachedTrack(
        id = "가요/아이유/곡 \"$i\" \\ 제목\n$i.mp3",
        docId = "doc-$i",
        name = "곡 $i.mp3",
        title = "곡 \"$i\" 제목",
        folderPath = "가요/아이유",
        ext = "MP3",
        lrcRelPath = if (i % 2 == 0) "가요/아이유/곡 $i.lrc" else null,
        lrcDocId = if (i % 2 == 0) "lrc-$i" else null,
        artist = if (i % 3 == 0) null else "아이유",
        artistChecked = i % 2 == 0
    )

    @Test
    fun ssdIndexStreamingWriteRoundTripsSpecialCharacters() {
        val tracks = (0 until 2000).map { cachedTrack(it) }
        val skipped = listOf("가요/손상 \"파일\".mp3", "가요/0바이트\\파일.mp3")
        val mtimes = linkedMapOf<String, Long>(
            SSD_ROOT_FOLDER_PATH to 1_790_000_000_123L,
            "가요" to 1_789_999_000_456L,
            "가요/아이유" to 1_789_998_000_789L
        )
        val sw = StringWriter()
        SsdIndexSync.writeIndex(sw, tracks, skipped, mtimes, 1790000000.5)
        val decoded = SsdIndexSync.decode(sw.toString())
        assertNotNull(decoded)
        assertEquals(tracks.size, decoded!!.tracks.size)
        assertEquals(SsdIndexSync.CURRENT_VERSION, decoded.version)
        assertEquals(1790000000.5, decoded.updatedAt, 0.0001)
        assertEquals(skipped, decoded.skippedFiles)
        // 특수문자(따옴표·역슬래시·줄바꿈)가 그대로 복원되는지
        assertEquals(tracks[0].id, decoded.tracks[0].id)
        assertEquals(tracks[1].title, decoded.tracks[1].title)
        assertEquals("아이유", decoded.tracks[1].artist)
        assertNull(decoded.tracks[0].artist)
        assertTrue(decoded.tracks[0].hasLrc)
        assertEquals("가요/아이유/곡 0.lrc", decoded.tracks[0].lrcPath)
        assertFalse(decoded.tracks[1].hasLrc)
        assertNull(decoded.tracks[1].lrcPath)
        assertEquals(1790000000.123, decoded.folderMtimes[SSD_ROOT_FOLDER_PATH]!!, 0.0001)
        assertEquals(1789999000.456, decoded.folderMtimes["가요"]!!, 0.0001)
        // 감싼 makeFile/encode 경로도 같은 결과
        val viaFile = SsdIndexSync.makeFile(tracks, skipped, mtimes, 1790000000.5)
        val decodedFile = SsdIndexSync.decode(SsdIndexSync.encode(viaFile))
        assertEquals(tracks.size, decodedFile!!.tracks.size)
        assertEquals(tracks[0].id, decodedFile.tracks[0].id)
    }

    @Test
    fun localCacheStreamingWriteRoundTripsAndMatchesSerializer() {
        val cache = LibraryIndexCache(
            rootTreeUri = "content://tree/primary%3AEC99-F534",
            rootDocId = "primary:EC99-F534",
            rootName = "EC99-F534",
            savedAt = 1_790_000_000_000L,
            tracks = (0 until 500).map { cachedTrack(it) },
            skippedFiles = listOf(SkippedFile("가요/깨진 \"파일\".mp3", "0바이트 파일")),
            folderMtimes = mapOf(SSD_ROOT_FOLDER_PATH to 1_790_000_000_000L, "가요/아이유" to 1_789_999_000_000L)
        )
        val sw = StringWriter()
        IndexCacheCodec.writeTo(sw, cache)
        val decoded = IndexCacheCodec.decode(sw.toString())
        assertNotNull(decoded)
        assertEquals(cache.rootTreeUri, decoded!!.rootTreeUri)
        assertEquals(cache.savedAt, decoded.savedAt)
        assertEquals(cache.tracks.size, decoded.tracks.size)
        assertEquals(cache.tracks[0], decoded.tracks[0])
        assertEquals(cache.tracks[1], decoded.tracks[1])
        assertEquals(cache.skippedFiles, decoded.skippedFiles)
        assertEquals(cache.folderMtimes, decoded.folderMtimes)
        // 기존 kotlinx encode 결과와 디코딩 동치
        val viaKotlinx = IndexCacheCodec.decode(IndexCacheCodec.encode(cache))
        assertEquals(viaKotlinx!!.tracks, decoded.tracks)
        assertEquals(viaKotlinx.skippedFiles, decoded.skippedFiles)
    }

    @Test
    fun writeFailuresAreSwallowedWithoutThrowing() {
        val throwingWriter = object : Writer() {
            override fun write(cbuf: CharArray, off: Int, len: Int) { throw IOException("USB 분리") }
            override fun flush() {}
            override fun close() {}
        }
        // writeSafely 는 IOException 뿐 아니라 Error 도 삼킨다
        assertFalse(JsonStream.writeSafely { SsdIndexSync.writeIndex(throwingWriter, listOf(cachedTrack(0)), emptyList(), emptyMap(), 1.0) })
        assertFalse(JsonStream.writeSafely { throw IOException("disk full") })
        assertFalse(JsonStream.writeSafely { throw OutOfMemoryError("Java heap space") })
        assertTrue(JsonStream.writeSafely { })
        // 저장 도중 실패해도 예외가 밖으로 나오지 않고 false 만 반환했는지 (위 writeSafely 가 증명)
    }

    @Test
    fun sanitizerRemovesDuplicateTrackIdsThatWouldCrashLazyColumn() {
        val base = (0 until 100).map { i ->
            TrackItem(
                id = "가요/곡 $i.mp3",
                uri = "content://doc/$i",
                name = "곡 $i.mp3",
                title = "곡 $i",
                folderPath = "가요",
                ext = "MP3"
            )
        }
        // 같은 id 가 두 번 들어온 경우 (SAF 중복 링크·병합 인덱스 등)
        val duplicated = base + base.take(30) + base.take(5)
        assertTrue(LibrarySanitizer.hasDuplicateKeys(duplicated.map { it.id }))
        val cleaned = LibrarySanitizer.uniqueTracks(duplicated)
        assertEquals(100, cleaned.size)
        assertFalse(LibrarySanitizer.hasDuplicateKeys(cleaned.map { it.id }))
        // 중복이 없으면 원본 그대로
        assertTrue(base === LibrarySanitizer.uniqueTracks(base))

        val skippedDup = listOf(
            SkippedFile("a.mp3", "0바이트"),
            SkippedFile("b.mp3", "0바이트"),
            SkippedFile("a.mp3", "0바이트")
        )
        val cleanedSkipped = LibrarySanitizer.uniqueSkipped(skippedDup)
        assertEquals(2, cleanedSkipped.size)
        assertFalse(LibrarySanitizer.hasDuplicateKeys(cleanedSkipped.map { it.path }))

        val playlists = listOf(
            Playlist(id = "p1", name = "드라이브", trackIds = listOf("a")),
            Playlist(id = "p2", name = "밤", trackIds = listOf("b")),
            Playlist(id = "p1", name = "드라이브2", trackIds = listOf("a"))
        )
        val cleanedPlaylists = LibrarySanitizer.uniquePlaylists(playlists)
        assertEquals(2, cleanedPlaylists.size)
        assertEquals("p1", cleanedPlaylists[0].id)
        assertFalse(LibrarySanitizer.hasDuplicateKeys(cleanedPlaylists.map { it.id }))
    }

    @Test
    fun sanitizerHandlesLargeIndexWithoutCrash() {
        val n = 60_000
        val tracks = (0 until n).map { i ->
            TrackItem(
                id = "가요/아이유/곡 $i.mp3",
                uri = "",
                name = "곡 $i.mp3",
                title = "곡 $i",
                folderPath = "가요/아이유",
                ext = "MP3",
                artist = "아이유"
            )
        }
        val withDup = tracks + tracks.subList(0, 1000)
        val cleaned = LibrarySanitizer.uniqueTracks(withDup)
        assertEquals(n, cleaned.size)
        assertFalse(LibrarySanitizer.hasDuplicateKeys(cleaned.map { it.id }))

        // 6만 곡 공용 인덱스 스트리밍 저장이 한 번에 문자열을 만들지 않고 흘러나가는지
        val sw = StringWriter(1024)
        SsdIndexSync.writeIndex(sw, cleaned.map { it.toCached() }, emptyList(), mapOf(SSD_ROOT_FOLDER_PATH to 1L), 1.0)
        assertTrue(sw.toString().length > 1_000_000)
        assertTrue(sw.toString().startsWith("{\"version\":1,\"updatedAt\":1.0,\"tracks\":[{\"id\":"))
        assertTrue(sw.toString().endsWith("}}"))
    }

    @Test
    fun brokenJsonDecodesToNullInsteadOfThrowing() {
        assertNull(SsdIndexSync.decode("{broken"))
        assertNull(SsdIndexSync.decode(""))
        assertNull(IndexCacheCodec.decode("{\"tracks\":\"not-a-list\"}"))
        assertNull(IndexCacheCodec.decodeSaved("{oops"))
        assertNull(LibrarySync.decode("{oops"))
    }

    private fun TrackItem.toCached(): CachedTrack = CachedTrack(
        id = id,
        docId = "",
        name = name,
        title = title,
        folderPath = folderPath,
        ext = ext,
        artist = artist,
        artistChecked = artist != null
    )
}
