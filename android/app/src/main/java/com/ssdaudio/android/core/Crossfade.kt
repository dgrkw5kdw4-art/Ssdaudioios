package com.ssdaudio.android.core

/**
 * 크로스페이드 볼륨 엔벨로프 순수 함수.
 * - 곡 종료 [crossfadeMs] 전부터 남은 시간에 비례해 볼륨을 부드럽게 0 까지 페이드아웃
 * - 다음 곡 시작 직후 [crossfadeMs] 동안 0 -> 1 로 페이드인
 * (단, 수동 다음/이전 곡 전환은 ViewModel 에서 즉시 기본 볼륨으로 전환한다)
 */
object Crossfade {
    val VALID_SECONDS: List<Int> = listOf(0, 2, 4, 6)

    fun normalizeSeconds(seconds: Int): Int = if (seconds in VALID_SECONDS) seconds else 0

    /** 남은 재생 시간(ms) 기준 페이드아웃 계수 (0..1). 구간 밖이면 1. */
    fun fadeOutFactor(remainingMs: Long, crossfadeMs: Long): Float {
        if (crossfadeMs <= 0L) return 1f
        if (remainingMs <= 0L) return 0f
        if (remainingMs >= crossfadeMs) return 1f
        return (remainingMs.toDouble() / crossfadeMs.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /** 곡 시작 후 경과 시간(ms) 기준 페이드인 계수 (0..1). 구간 후면 1. */
    fun fadeInFactor(elapsedMs: Long, crossfadeMs: Long): Float {
        if (crossfadeMs <= 0L) return 1f
        if (elapsedMs <= 0L) return 0f
        if (elapsedMs >= crossfadeMs) return 1f
        return (elapsedMs.toDouble() / crossfadeMs.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /** 기본 볼륨(음량 평준화 시 0.9, 아니면 1.0)에 페이드 계수를 곱한 실제 출력 볼륨 */
    fun effectiveVolume(baseVolume: Float, fadeIn: Float = 1f, fadeOut: Float = 1f): Float =
        (baseVolume * minOf(fadeIn, fadeOut)).coerceIn(0f, 1f)
}
