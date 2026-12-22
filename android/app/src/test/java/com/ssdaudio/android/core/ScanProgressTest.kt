package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanProgressTest {

    @Test
    fun countUsesThousandCommas() {
        assertEquals("0", ScanProgressFormat.count(0))
        assertEquals("999", ScanProgressFormat.count(999))
        assertEquals("12,345", ScanProgressFormat.count(12345))
        assertEquals("14,280", ScanProgressFormat.count(14280))
        assertEquals("1,234,567", ScanProgressFormat.count(1234567))
    }

    @Test
    fun elapsedFormatsMinutesAndHours() {
        assertEquals("00:00", ScanProgressFormat.elapsed(0))
        assertEquals("00:00", ScanProgressFormat.elapsed(-500))
        assertEquals("00:07", ScanProgressFormat.elapsed(7_400))
        assertEquals("01:23", ScanProgressFormat.elapsed(83_000))
        assertEquals("59:59", ScanProgressFormat.elapsed(3_599_000))
        assertEquals("1:01:01", ScanProgressFormat.elapsed(3_661_000))
    }

    @Test
    fun folderLineShowsKnownTotalOrCountOnly() {
        val unknown = ScanProgress(folderCount = 128)
        assertEquals("폴더 128개", ScanProgressFormat.folderLine(unknown))

        val known = ScanProgress(folderCount = 128, totalFolders = 320)
        assertEquals("폴더 128 / 320", ScanProgressFormat.folderLine(known))
    }

    @Test
    fun fractionIsNullWhenTotalUnknownAndClampedWhenKnown() {
        assertNull(ScanProgress(folderCount = 10).fraction)
        assertEquals(0.4f, ScanProgress(folderCount = 128, totalFolders = 320).fraction!!, 0.001f)
        // 새 폴더가 추가돼 방문 폴더가 예상 총량을 넘어도 1f 로 제한
        assertEquals(1f, ScanProgress(folderCount = 400, totalFolders = 320).fraction!!, 0.0001f)
    }

    @Test
    fun percentIsRoundedAndNullWhenUnknown() {
        assertNull(ScanProgressFormat.percent(ScanProgress(folderCount = 5)))
        assertEquals(40, ScanProgressFormat.percent(ScanProgress(folderCount = 128, totalFolders = 320)))
        assertEquals(100, ScanProgressFormat.percent(ScanProgress(folderCount = 400, totalFolders = 320)))
    }

    @Test
    fun summaryIncludesCommasFoldersAndSkipped() {
        val p = ScanProgress(
            phase = ScanPhase.FINISHED,
            trackCount = 14280,
            folderCount = 320,
            skippedCount = 0
        )
        assertEquals("스캔 완료 · 총 14,280곡 · 320폴더", ScanProgressFormat.summary(p))

        val withSkipped = p.copy(incremental = true, skippedCount = 3)
        assertEquals("재스캔 완료 · 총 14,280곡 · 320폴더 · 불량 3건", ScanProgressFormat.summary(withSkipped))
    }

    @Test
    fun activePhaseDetection() {
        assertTrue(ScanProgress(phase = ScanPhase.CONNECTING).isActive)
        assertTrue(ScanProgress(phase = ScanPhase.SCANNING).isActive)
        assertFalse(ScanProgress(phase = ScanPhase.IDLE).isActive)
        assertFalse(ScanProgress(phase = ScanPhase.FINISHED).isActive)
        assertFalse(ScanProgress(phase = ScanPhase.FAILED).isActive)
    }

    @Test
    fun headerStatusIsShortAndNeverContainsCounts() {
        val scanning = ScanProgress(phase = ScanPhase.SCANNING, trackCount = 14280)
        assertEquals(
            "EC99-F534 · 스캔 중",
            ScanProgressFormat.headerStatus("EC99-F534", true, scanning, "EC99-F534 스캔 중... 14280곡")
        )
        val incremental = ScanProgress(phase = ScanPhase.SCANNING, incremental = true)
        assertEquals(
            "EC99-F534 · 재스캔 중",
            ScanProgressFormat.headerStatus("EC99-F534", true, incremental, "EC99-F534 재스캔 중... 12곡")
        )
        val finished = ScanProgress(phase = ScanPhase.FINISHED, trackCount = 14280)
        assertEquals(
            "EC99-F534 연결됨",
            ScanProgressFormat.headerStatus("EC99-F534", false, finished, "EC99-F534 14280곡 스캔 완료")
        )
        // 헤더에는 곡 수(콤마 포함)가 들어가지 않아 버튼에 잘려 가려지는 일이 없다
        val header = ScanProgressFormat.headerStatus("EC99-F534", true, scanning, "EC99-F534 스캔 중... 14280곡")
        assertFalse(header.contains("14280"))
        assertFalse(header.contains(","))
        assertTrue(header.length <= 20)
    }

    @Test
    fun headerStatusHandlesDisconnectedAndFailed() {
        val failed = ScanProgress(phase = ScanPhase.FAILED)
        assertEquals(
            "스캔 실패",
            ScanProgressFormat.headerStatus("EC99-F534", false, failed, "EC99-F534 스캔 실패 · 폴더 접근을 확인해 주세요.")
        )
        val disconnectedMsg = "SSD가 연결되지 않았습니다. 연결 후 '재연결'을 눌러 주세요."
        assertEquals(
            disconnectedMsg,
            ScanProgressFormat.headerStatus("EC99-F534", false, ScanProgress(phase = ScanPhase.FINISHED), disconnectedMsg)
        )
        assertEquals(
            "SSD 스캔 중",
            ScanProgressFormat.headerStatus(null, true, ScanProgress(phase = ScanPhase.CONNECTING), "SSD 스캔 중")
        )
        assertEquals(
            "최초 1회 SSD 음악 폴더를 선택해 주세요.",
            ScanProgressFormat.headerStatus(null, false, ScanProgress(), "최초 1회 SSD 음악 폴더를 선택해 주세요.")
        )
    }
}
