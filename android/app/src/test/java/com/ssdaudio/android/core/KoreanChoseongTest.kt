package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoreanChoseongTest {

    @Test
    fun extractsChoseongFromHangulSyllables() {
        assertEquals("ㅇㅇㅇ", KoreanChoseong.toChoseong("아이유"))
        assertEquals("ㄱㄱㅅ", KoreanChoseong.toChoseong("김광석"))
        assertEquals("ㅇㅁㅅ", KoreanChoseong.toChoseong("이문세"))
        assertEquals("ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ", KoreanChoseong.toChoseong("가까나다따라마바빠사싸아자짜차카타파하"))
    }

    @Test
    fun keepsNonHangulCharsAsIs() {
        assertEquals("ㅇㅇㅇ IU", KoreanChoseong.toChoseong("아이유 IU"))
        assertEquals("BTS 123", KoreanChoseong.toChoseong("BTS 123"))
        assertEquals('ㅇ', KoreanChoseong.choseongOf('아'))
        assertEquals(null, KoreanChoseong.choseongOf('A'))
    }

    @Test
    fun detectsChoseongOnlyQuery() {
        assertTrue(KoreanChoseong.isChoseongQuery("ㅇㅇ"))
        assertTrue(KoreanChoseong.isChoseongQuery("ㄱㄱ"))
        assertTrue(KoreanChoseong.isChoseongQuery(" ㅇㅎㅈ "))
        assertFalse(KoreanChoseong.isChoseongQuery("아이유"))
        assertFalse(KoreanChoseong.isChoseongQuery("아이ㅇ"))
        assertFalse(KoreanChoseong.isChoseongQuery("ㅇㅇ1"))
        assertFalse(KoreanChoseong.isChoseongQuery("IU"))
        assertFalse(KoreanChoseong.isChoseongQuery(""))
        assertFalse(KoreanChoseong.isChoseongQuery("   "))
        // 모음 자모(ㅏ, ㅣ)는 초성이 아니다.
        assertFalse(KoreanChoseong.isChoseongQuery("ㅏㅣ"))
    }

    @Test
    fun choseongQueryMatchesArtistNames() {
        assertTrue(KoreanChoseong.matches("ㅇㅇ", "아이유"))
        assertTrue(KoreanChoseong.matches("ㄱㄱ", "김광석"))
        assertTrue(KoreanChoseong.matches("ㄱㄱ", "김광석 베스트"))
        assertTrue(KoreanChoseong.matches("ㅇㅁㅅ", "이문세"))
    }

    @Test
    fun choseongQueryDoesNotMatchMismatchedChoseong() {
        assertFalse(KoreanChoseong.matches("ㅇㅎㅈ", "이문세"))
        assertFalse(KoreanChoseong.matches("ㄱㄱ", "아이유"))
        assertFalse(KoreanChoseong.matches("ㅇㅇ", "김광석"))
    }

    @Test
    fun normalAndMixedQueriesKeepContainsBehaviour() {
        assertTrue(KoreanChoseong.matches("아이", "아이유"))
        assertTrue(KoreanChoseong.matches("iu", "IU - 좋은 날"))
        assertTrue(KoreanChoseong.matches("BTS 1", "BTS 1집"))
        assertFalse(KoreanChoseong.matches("아이ㅇ", "아이유")) // 혼합 쿼리는 일반 검색(초성 확장 없음)
        assertFalse(KoreanChoseong.matches("ㅂㅌㅅ", "BTS")) // 영어는 초성 매칭 대상이 아니다
        assertFalse(KoreanChoseong.matches("", "아이유"))
        assertFalse(KoreanChoseong.matches("아이", null))
    }

    @Test
    fun matchesIgnoresWhitespaceInChoseongQuery() {
        assertTrue(KoreanChoseong.matches("ㅇ ㅇ", "아이유"))
        assertTrue(KoreanChoseong.matches("ㅇㅇ", "아이 유"))
    }

    @Test
    fun librarySearchIntegratesChoseongForArtistsFoldersAndTitles() {
        fun track(path: String, folder: String, artist: String?): TrackItem {
            val file = path.substringAfterLast('/')
            return TrackItem(
                id = path,
                uri = "content://ssd/$path",
                name = file,
                title = file.substringBeforeLast('.'),
                folderPath = folder,
                ext = file.substringAfterLast('.').uppercase(),
                artist = artist
            )
        }
        val tracks = listOf(
            track("아이유/밤편지.flac", "아이유", "아이유"),
            track("아이유/좋은 날.flac", "아이유", "아이유"),
            track("김광석/서른 즈음에.flac", "김광석", "김광석"),
            track("이문세/광화문 연가.flac", "이문세", "이문세"),
            track("기타/깊은 밤.flac", "기타", "어떤가수")
        )
        val grouping = ArtistIndex.groupTracks(tracks)
        val artists = ArtistIndex.summaries(grouping.idsByKey, grouping.nameByKey)
        val tree = FolderTree.buildFolderTree(FolderTree.groupTracksByFolder(tracks))

        val iu = LibrarySearch.search(tracks, artists, tree, "ㅇㅇ")
        assertEquals(listOf("아이유"), iu.artists.map { it.name })
        assertEquals(listOf("아이유/밤편지.flac", "아이유/좋은 날.flac"), iu.artistTracks.map { it.id })
        assertTrue(iu.folders.any { it.path == "아이유" })

        val kim = LibrarySearch.search(tracks, artists, tree, "ㄱㄱ")
        assertEquals(listOf("김광석"), kim.artists.map { it.name })
        assertEquals(listOf("김광석/서른 즈음에.flac"), kim.artistTracks.map { it.id })

        val titleChoseong = LibrarySearch.search(tracks, artists, tree, "ㄱㅇㅂ")
        assertTrue(titleChoseong.titleTracks.any { it.id == "기타/깊은 밤.flac" })

        val noMatch = LibrarySearch.search(tracks, artists, tree, "ㅇㅎㅈ")
        // 이문세 = ㅇㅁㅅ 이므로 ㅇㅎㅈ 와 불일치
        assertTrue(noMatch.artists.isEmpty())
        assertTrue(noMatch.tracks.isEmpty())
    }
}
