package com.ssdaudio.android.core

import java.util.Locale
import kotlin.math.roundToInt

/**
 * 하이파이 EQ 프리셋과 밴드 계산 순수 함수.
 *
 * UI·저장소는 항상 5밴드(60Hz · 230Hz · 910Hz · 3.6kHz · 14kHz)의 dB 값(-12 ~ +12)을 다루고,
 * 실제 기기의 [android.media.audiofx.Equalizer] 밴드 수/범위로는 [mapBandIndex]·[dbToMillibel] 로 변환한다.
 * Android 프레임워크에 의존하지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
data class EqPreset(
    val key: String,
    val label: String,
    val bandsDb: List<Float>
)

object EqPresets {

    const val BAND_COUNT = 5
    const val MIN_DB = -12f
    const val MAX_DB = 12f
    const val CUSTOM_KEY = "custom"

    val BAND_LABELS: List<String> = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")

    val FLAT = EqPreset("flat", "Flat", listOf(0f, 0f, 0f, 0f, 0f))
    /** 보컬/가사 중심: 중대역을 올리고 저역을 살짝 정리 */
    val VOCAL = EqPreset("vocal", "보컬", listOf(-1f, 2f, 4f, 3f, 1f))
    /** 베이스 강조 */
    val BASS = EqPreset("bass", "베이스", listOf(6f, 4f, 1f, 0f, 0f))
    /** 차량용(K8): 실내 저역 소음을 살짝 보강하고 중고역을 또렷하게 */
    val CAR_K8 = EqPreset("car_k8", "차량용(K8)", listOf(4f, 2f, 0f, 2f, 3f))
    /** 재즈: 부드러운 저음 + 공간감 있는 고역 */
    val JAZZ = EqPreset("jazz", "재즈", listOf(3f, 2f, 1f, 2f, 3f))
    /** 락: 단단한 저역과 뿔리는 고역 */
    val ROCK = EqPreset("rock", "락", listOf(5f, 2f, -1f, 3f, 5f))
    /** 사용자 커스텀 (초기값 Flat, 사용자가 슬라이더로 조절) */
    val CUSTOM = EqPreset(CUSTOM_KEY, "사용자 커스텀", listOf(0f, 0f, 0f, 0f, 0f))

    val PRESETS: List<EqPreset> = listOf(FLAT, VOCAL, BASS, CAR_K8, JAZZ, ROCK, CUSTOM)

    fun byKey(key: String?): EqPreset =
        PRESETS.firstOrNull { it.key == key } ?: FLAT

    fun clampDb(db: Float): Float {
        if (db.isNaN()) return 0f
        return db.coerceIn(MIN_DB, MAX_DB)
    }

    /** 항상 5밴드 길이로 맞추고 범위를 제한한다. */
    fun normalizeBands(bands: List<Float>): List<Float> =
        List(BAND_COUNT) { i -> clampDb(bands.getOrElse(i) { 0f }) }

    /** SharedPreferences 저장용 문자열 ("0.0,2.0,...") */
    fun encodeBands(bands: List<Float>): String =
        normalizeBands(bands).joinToString(",") { String.format(Locale.US, "%.1f", it) }

    /** 저장 문자열 파싱. 5밴드가 아니거나 깨졌으면 null. */
    fun decodeBands(text: String?): List<Float>? {
        if (text.isNullOrBlank()) return null
        val parts = text.split(',').map { it.trim().toFloatOrNull() ?: return null }
        if (parts.size != BAND_COUNT) return null
        return normalizeBands(parts)
    }

    /** "+4dB" / "0dB" / "-3dB" 표시 */
    fun formatDb(db: Float): String {
        val v = clampDb(db).roundToInt()
        return if (v > 0) "+${v}dB" else "${v}dB"
    }

    /**
     * dB 값을 Android Equalizer 의 밀리벨(mB, 100mB = 1dB) 밴드 레벨로 변환한다.
     * 기기 밴드 범위(minMb..maxMb) 안으로 제한한다.
     */
    fun dbToMillibel(db: Float, minMb: Short, maxMb: Short): Short {
        val raw = (clampDb(db) * 100f).roundToInt()
        val lo = minOf(minMb.toInt(), maxMb.toInt())
        val hi = maxOf(minMb.toInt(), maxMb.toInt())
        return raw.coerceIn(lo, hi).toShort()
    }

    /**
     * 5밴드 UI 인덱스를 기기 Equalizer 밴드 인덱스로 매핑한다.
     * 기기 밴드 수가 다르면(예: 3·10밴드) 비율에 따라 가장 가까운 밴드를 고른다.
     */
    fun mapBandIndex(uiIndex: Int, uiCount: Int = BAND_COUNT, deviceCount: Int): Int {
        if (deviceCount <= 1) return 0
        val clampedUi = uiIndex.coerceIn(0, maxOf(0, uiCount - 1))
        if (uiCount <= 1) return 0
        val mapped = (clampedUi.toFloat() * (deviceCount - 1) / (uiCount - 1)).roundToInt()
        return mapped.coerceIn(0, deviceCount - 1)
    }
}
