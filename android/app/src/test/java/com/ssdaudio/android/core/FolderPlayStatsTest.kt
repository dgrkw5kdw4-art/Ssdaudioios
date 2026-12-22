package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FolderPlayStatsTest {

    @Test
    fun extractsTopLevelFolderKey() {
        assertEquals("아이유", FolderPlayHistory.topLevelFolderKey("아이유"))
        assertEquals("OST", FolderPlayHistory.topLevelFolderKey("OST/영화/인터스텔라"))
        assertNull(FolderPlayHistory.topLevelFolderKey(SSD_ROOT_FOLDER_PATH))
        assertNull(FolderPlayHistory.topLevelFolderKey(""))
        assertNull(FolderPlayHistory.topLevelFolderKey("   "))
    }

    @Test
    fun recordIncrementsPlayCountAndUpdatesLastPlayedAt() {
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "아이유", 1_000L)
        stats = FolderPlayHistory.record(stats, "아이유", 2_000L)
        stats = FolderPlayHistory.record(stats, "김광석", 1_500L)
        assertEquals(2, stats.records["아이유"]?.playCount)
        assertEquals(2_000L, stats.records["아이유"]?.lastPlayedAt)
        assertEquals(1, stats.records["김광석"]?.playCount)
        // 빈 키는 무시
        assertEquals(stats, FolderPlayHistory.record(stats, "  ", 3_000L))
    }

    @Test
    fun recommendsOnlyUnplayedFoldersFirst() {
        val folders = listOf("아이유", "김광석", "이문세", "박정현")
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "아이유", 1_000L)
        stats = FolderPlayHistory.record(stats, "김광석", 2_000L)

        val random = Random(42)
        val picked = (1..50).map { FolderPlayHistory.recommend(folders, stats, random) }
        assertTrue(picked.all { it == "이문세" || it == "박정현" })
        assertTrue(picked.contains("이문세"))
        assertTrue(picked.contains("박정현"))
    }

    @Test
    fun recommendsOldestPlayedFolderWhenAllPlayed() {
        val folders = listOf("아이유", "김광석", "이문세")
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "아이유", 3_000L)
        stats = FolderPlayHistory.record(stats, "김광석", 1_000L)
        stats = FolderPlayHistory.record(stats, "이문세", 2_000L)
        assertEquals("김광석", FolderPlayHistory.recommend(folders, stats, Random(1)))
        assertEquals("김광석", FolderPlayHistory.recommend(folders, stats, Random(999)))
    }

    @Test
    fun recommendsRandomlyAmongTiedOldestFolders() {
        val folders = listOf("A", "B", "C")
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "A", 5_000L)
        stats = FolderPlayHistory.record(stats, "B", 1_000L)
        stats = FolderPlayHistory.record(stats, "C", 1_000L)
        val random = Random(7)
        val picked = (1..50).map { FolderPlayHistory.recommend(folders, stats, random) }.toSet()
        assertEquals(setOf("B", "C"), picked)
    }

    @Test
    fun recommendReturnsNullForEmptyFoldersAndCountsUnplayed() {
        assertNull(FolderPlayHistory.recommend(emptyList(), FolderPlayStats()))
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "A", 1L)
        assertEquals(2, FolderPlayHistory.unplayedCount(listOf("A", "B", "C", "B"), stats))
        assertEquals(0, FolderPlayHistory.unplayedCount(emptyList(), stats))
    }

    @Test
    fun encodesAndDecodesStatsAsJson() {
        var stats = FolderPlayStats()
        stats = FolderPlayHistory.record(stats, "아이유", 1_234L)
        stats = FolderPlayHistory.record(stats, "김광석", 5_678L)
        val encoded = FolderPlayHistory.encode(stats)
        assertTrue(encoded.contains("아이유"))
        val decoded = FolderPlayHistory.decode(encoded)
        assertEquals(stats, decoded)
        // 깨진 JSON·빈 값은 빈 통계로 안전 복구
        assertEquals(FolderPlayStats(), FolderPlayHistory.decode("{broken"))
        assertEquals(FolderPlayStats(), FolderPlayHistory.decode(null))
        assertEquals(FolderPlayStats(), FolderPlayHistory.decode(""))
    }

    @Test
    fun capsEntriesToMax() {
        var stats = FolderPlayStats()
        for (i in 0 until FolderPlayHistory.MAX_ENTRIES + 10) {
            stats = FolderPlayHistory.record(stats, "F$i", i.toLong() + 1L)
        }
        assertEquals(FolderPlayHistory.MAX_ENTRIES, stats.records.size)
        assertTrue(stats.records.containsKey("F${FolderPlayHistory.MAX_ENTRIES + 9}"))
        assertTrue(!stats.records.containsKey("F0"))
    }
}
