package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {

    @Test
    fun computesEndTimeAndRemaining() {
        val endAt = SleepTimer.endAtFor(15, nowMs = 1_000_000L)
        assertEquals(1_000_000L + 15 * 60_000L, endAt)
        assertEquals(15 * 60_000L, SleepTimer.remainingMs(endAt, 1_000_000L))
        assertEquals(60_000L, SleepTimer.remainingMs(endAt, 1_000_000L + 14 * 60_000L))
        // 지난 시각은 0 으로 제한
        assertEquals(0L, SleepTimer.remainingMs(endAt, endAt + 5_000L))
    }

    @Test
    fun offers15To60MinuteOptionsAndEndOfTrack() {
        assertEquals(listOf(15, 30, 45, 60), SleepTimer.MINUTE_OPTIONS)
        assertEquals("15분", SleepTimer.optionLabel(15))
        assertEquals("60분", SleepTimer.optionLabel(60))
        assertEquals(SleepTimerMode.END_OF_TRACK, SleepTimerMode.valueOf("END_OF_TRACK"))
    }

    @Test
    fun fadeFactorStaysFullUntilLast10SecondsThenFadesLinearly() {
        assertEquals(1f, SleepTimer.fadeFactor(60_000L), 0f)
        assertEquals(1f, SleepTimer.fadeFactor(SleepTimer.FADE_MS), 0f)
        assertEquals(0.5f, SleepTimer.fadeFactor(5_000L), 0.0001f)
        assertEquals(0.1f, SleepTimer.fadeFactor(1_000L), 0.0001f)
        assertEquals(0f, SleepTimer.fadeFactor(0L), 0f)
        // 남은 시간이 음수여도 0
        assertEquals(0f, SleepTimer.fadeFactor(-500L), 0f)
    }

    @Test
    fun fadeFactorIsMonotonicallyDecreasing() {
        var prev = 1f
        for (remaining in longArrayOf(10_000L, 8_000L, 6_000L, 4_000L, 2_000L, 500L, 0L)) {
            val f = SleepTimer.fadeFactor(remaining)
            assertTrue("expected $f <= $prev", f <= prev)
            prev = f
        }
    }

    @Test
    fun formatsCountdown() {
        assertEquals("15:00", SleepTimer.formatCountdown(15 * 60_000L))
        assertEquals("14:59", SleepTimer.formatCountdown(14 * 60_000L + 59_000L))
        assertEquals("00:10", SleepTimer.formatCountdown(10_000L))
        assertEquals("00:00", SleepTimer.formatCountdown(0L))
        assertEquals("1:00:00", SleepTimer.formatCountdown(60 * 60_000L))
        assertEquals("00:00", SleepTimer.formatCountdown(-100L))
        // 0.5초 남았을 때는 00:01 로 올림 표시
        assertEquals("00:01", SleepTimer.formatCountdown(500L))
    }
}
