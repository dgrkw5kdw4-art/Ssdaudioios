package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryOpsTest {

    @Test
    fun playlistCrudAndReorder() {
        var playlists = emptyList<Playlist>()

        // 빈 이름은 만들지 않는다.
        val blank = LibraryOps.createPlaylist(playlists, "   ")
        assertNull(blank.second)
        assertTrue(blank.first.isEmpty())
        playlists = blank.first

        // 이름 공백 제거
        val createdRoad = LibraryOps.createPlaylist(playlists, "  드라이브  ")
        val roadTrip = createdRoad.second
        assertNotNull(roadTrip)
        assertEquals("드라이브", roadTrip!!.name)
        assertTrue(roadTrip.trackIds.isEmpty())
        playlists = createdRoad.first

        val createdFocus = LibraryOps.createPlaylist(playlists, "작업")
        val focus = createdFocus.second!!
        playlists = createdFocus.first
        assertEquals(listOf("드라이브", "작업"), playlists.map { it.name })
        assertEquals(2, playlists.map { it.id }.toSet().size)

        // 곡 담기/빼기 (토글)
        playlists = LibraryOps.toggleTrack(playlists, "A.mp3", roadTrip.id)
        playlists = LibraryOps.toggleTrack(playlists, "B.mp3", roadTrip.id)
        playlists = LibraryOps.toggleTrack(playlists, "C.mp3", roadTrip.id)
        playlists = LibraryOps.toggleTrack(playlists, "D.mp3", roadTrip.id)
        assertEquals(
            listOf("A.mp3", "B.mp3", "C.mp3", "D.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )
        playlists = LibraryOps.toggleTrack(playlists, "B.mp3", roadTrip.id)
        assertEquals(
            listOf("A.mp3", "C.mp3", "D.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )

        // 없는 플레이리스트는 무시된다.
        playlists = LibraryOps.toggleTrack(playlists, "X.mp3", "no-such-playlist")
        assertEquals(emptyList<String>(), playlists.first { it.id == focus.id }.trackIds)

        // 순서 변경: [A, C, D] 에서 2번(D)을 맨 앞으로 -> [D, A, C]
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 2, 0)
        assertEquals(
            listOf("D.mp3", "A.mp3", "C.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )

        // [D, A, C] 에서 0번(D)을 2번 위치로 -> [A, C, D]
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 0, 2)
        assertEquals(
            listOf("A.mp3", "C.mp3", "D.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )

        // 위/아래 한 칸 이동: [A, C, D] 에서 C(1)를 위로 -> [C, A, D]
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 1, 0)
        assertEquals(
            listOf("C.mp3", "A.mp3", "D.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )
        // D(2)를 위로 -> [C, D, A]
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 2, 1)
        assertEquals(
            listOf("C.mp3", "D.mp3", "A.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )
        // 범위를 벗어난 이동은 무시한다.
        val beforeInvalid = playlists
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 9, 0)
        playlists = LibraryOps.moveTrack(playlists, roadTrip.id, 0, 9)
        assertEquals(beforeInvalid, playlists)

        // 삭제: [C, D, A] 에서 1번(D) 삭제 -> [C, A]
        playlists = LibraryOps.removeTrackAt(playlists, roadTrip.id, 1)
        assertEquals(
            listOf("C.mp3", "A.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )
        // 범위를 벗어난 삭제는 무시한다.
        playlists = LibraryOps.removeTrackAt(playlists, roadTrip.id, 10)
        assertEquals(
            listOf("C.mp3", "A.mp3"),
            playlists.first { it.id == roadTrip.id }.trackIds
        )

        // 이름 변경 (공백 제거, 빈 이름·없는 id는 무시)
        playlists = LibraryOps.renamePlaylist(playlists, roadTrip.id, "  주말 드라이브  ")
        assertEquals(
            "주말 드라이브",
            playlists.first { it.id == roadTrip.id }.name
        )
        playlists = LibraryOps.renamePlaylist(playlists, roadTrip.id, "   ")
        assertEquals(
            "주말 드라이브",
            playlists.first { it.id == roadTrip.id }.name
        )
        playlists = LibraryOps.renamePlaylist(playlists, "missing-id", "무시")
        assertEquals(listOf("주말 드라이브", "작업"), playlists.map { it.name })

        // 플레이리스트 삭제
        playlists = LibraryOps.deletePlaylist(playlists, focus.id)
        assertEquals(listOf(roadTrip.id), playlists.map { it.id })
    }

    @Test
    fun favoritesAndLrcOffsetsAndSavedLibraryCodec() {
        var favorites = emptySet<String>()
        favorites = LibraryOps.toggleFavorite(favorites, "a.mp3")
        favorites = LibraryOps.toggleFavorite(favorites, "b.mp3")
        assertEquals(setOf("a.mp3", "b.mp3"), favorites)
        favorites = LibraryOps.toggleFavorite(favorites, "a.mp3")
        assertEquals(setOf("b.mp3"), favorites)

        var offsets = emptyMap<String, Double>()
        offsets = LibraryOps.nudgeLrcOffset(offsets, "a.mp3", 0.5)
        assertEquals(0.5, offsets["a.mp3"]!!, 0.0001)
        offsets = LibraryOps.nudgeLrcOffset(offsets, "a.mp3", 0.5)
        assertEquals(1.0, offsets["a.mp3"]!!, 0.0001)
        offsets = LibraryOps.nudgeLrcOffset(offsets, "a.mp3", -0.5)
        assertEquals(0.5, offsets["a.mp3"]!!, 0.0001)
        // 0.1 + 0.2 같은 부동소수 오차도 0.1초 단위로 반올림
        var rounding = emptyMap<String, Double>()
        rounding = LibraryOps.nudgeLrcOffset(rounding, "b.mp3", 0.1)
        rounding = LibraryOps.nudgeLrcOffset(rounding, "b.mp3", 0.2)
        assertEquals(0.3, rounding["b.mp3"]!!, 0.0000001)
        rounding = LibraryOps.nudgeLrcOffset(rounding, "c.mp3", -1.0)
        assertEquals(-1.0, rounding["c.mp3"]!!, 0.0001)

        // 저장/복원 JSON 왕복
        val created = LibraryOps.createPlaylist(emptyList(), "드라이브")
        var playlists = created.first
        val pl = created.second!!
        playlists = LibraryOps.toggleTrack(playlists, "a.mp3", pl.id)
        val data = SavedLibraryData(
            favorites = favorites.toList(),
            playlists = playlists,
            lrcOffsets = offsets
        )
        val encoded = IndexCacheCodec.encodeSaved(data)
        val decoded = IndexCacheCodec.decodeSaved(encoded)
        assertNotNull(decoded)
        assertEquals(favorites, decoded!!.favorites.toSet())
        assertEquals(playlists, decoded.playlists)
        assertEquals(offsets, decoded.lrcOffsets)
        assertNull(IndexCacheCodec.decodeSaved(null))
        assertNull(IndexCacheCodec.decodeSaved("not-json"))
    }
}
