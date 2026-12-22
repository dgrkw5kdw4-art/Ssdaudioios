package com.ssdaudio.android.core

import java.util.Locale

enum class SleepTimerMode { MINUTES, END_OF_TRACK }

/**
 * 취침 타이머 순수 계산.
 * - 분 단위 타이머: 종료 시각까지 남은 시간 계산
 * - 마지막 [FADE_MS] 동안 볼륨을 0까지 서서히 줄이는 페이드아웃 계수(선형)
 * - "현재 곡 끝" 모드도 곡의 마지막 [FADE_MS] 구간에 같은 계수를 쓴다.
 */
object SleepTimer {
    const val FADE_MS = 10_000L
    val MINUTE_OPTIONS: List<Int> = listOf(15, 30, 45, 60)

    fun endAtFor(minutes: Int, nowMs: Long): Long = nowMs + minutes.coerceAtLeast(1) * 60_000L

    fun remainingMs(endAtMs: Long, nowMs: Long): Long = (endAtMs - nowMs).coerceAtLeast(0L)

    /**
     * 남은 시간(ms)에 대한 페이드아웃 계수(0..1).
     * 남은 시간이 [fadeMs] 이상이면 1.0, [fadeMs] 이하부터 선형으로 줄어 0 이 된다.
     */
    fun fadeFactor(remainingMs: Long, fadeMs: Long = FADE_MS): Float {
        if (fadeMs <= 0L) return 1f
        if (remainingMs >= fadeMs) return 1f
        if (remainingMs <= 0L) return 0f
        return (remainingMs.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
    }

    /** 남은 시간 표시: "14:59" 또는 1시간 이상이면 "1:00:00" */
    fun formatCountdown(remainingMs: Long): String {
        val totalSec = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    /** 메뉴/시트에 보여 줄 짧은 설명 */
    fun optionLabel(minutes: Int): String = "${minutes}분"
}
