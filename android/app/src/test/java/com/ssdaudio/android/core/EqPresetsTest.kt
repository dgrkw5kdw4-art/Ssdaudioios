package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqPresetsTest {

    @Test
    fun hasAllRequiredPresetsInOrder() {
        assertEquals(
            listOf("flat", "vocal", "bass", "car_k8", "jazz", "rock", "custom"),
            EqPresets.PRESETS.map { it.key }
        )
        assertEquals(
            listOf("Flat", "보컬", "베이스", "차량용(K8)", "재즈", "락", "사용자 커스텀"),
            EqPresets.PRESETS.map { it.label }
        )
        assertTrue(EqPresets.PRESETS.all { it.bandsDb.size == EqPresets.BAND_COUNT })
    }

    @Test
    fun presetBandValuesStayWithinRange() {
        for (p in EqPresets.PRESETS) {
            for (db in p.bandsDb) {
                assertTrue("$p out of range: $db", db >= EqPresets.MIN_DB && db <= EqPresets.MAX_DB)
            }
        }
        assertEquals(EqPresets.FLAT, EqPresets.byKey("flat"))
        assertEquals(EqPresets.FLAT, EqPresets.byKey("unknown"))
        assertEquals(EqPresets.CAR_K8, EqPresets.byKey("car_k8"))
    }

    @Test
    fun bandsAreClampedNormalizedAndRoundTripped() {
        val normalized = EqPresets.normalizeBands(listOf(20f, -30f, 2.5f))
        assertEquals(listOf(12f, -12f, 2.5f, 0f, 0f), normalized)
        val encoded = EqPresets.encodeBands(listOf(4f, 2f, 0f, -2f, 3.5f))
        assertEquals("4.0,2.0,0.0,-2.0,3.5", encoded)
        assertEquals(listOf(4f, 2f, 0f, -2f, 3.5f), EqPresets.decodeBands(encoded))
        assertNull(EqPresets.decodeBands("1.0,2.0"))
        assertNull(EqPresets.decodeBands("a,b,c,d,e"))
        assertNull(EqPresets.decodeBands(null))
        assertNull(EqPresets.decodeBands(""))
    }

    @Test
    fun formatsDbWithSign() {
        assertEquals("+4dB", EqPresets.formatDb(4f))
        assertEquals("0dB", EqPresets.formatDb(0f))
        assertEquals("-3dB", EqPresets.formatDb(-3.2f))
        assertEquals("+12dB", EqPresets.formatDb(99f))
    }

    @Test
    fun convertsDbToDeviceMillibelWithinRange() {
        assertEquals(600.toShort(), EqPresets.dbToMillibel(6f, (-1500).toShort(), 1500.toShort()))
        assertEquals((-1200).toShort(), EqPresets.dbToMillibel(-50f, (-1500).toShort(), 1500.toShort()))
        // 기기 범위가 좁으면(예: ±10dB) 범위 안으로 제한된다.
        assertEquals(1000.toShort(), EqPresets.dbToMillibel(12f, (-1000).toShort(), 1000.toShort()))
        assertEquals((-1000).toShort(), EqPresets.dbToMillibel(-12f, (-1000).toShort(), 1000.toShort()))
    }

    @Test
    fun mapsUiBandsToDeviceBands() {
        // 5밴드 기기: 1:1
        assertEquals(listOf(0, 1, 2, 3, 4), (0 until 5).map { EqPresets.mapBandIndex(it, 5, 5) })
        // 3밴드 기기: 0, 0.5→1, 1, 1.5→2, 2
        assertEquals(listOf(0, 1, 1, 2, 2), (0 until 5).map { EqPresets.mapBandIndex(it, 5, 3) })
        // 10밴드 기기: 0, 2.25→2, 4.5→5, 6.75→7, 9
        assertEquals(listOf(0, 2, 5, 7, 9), (0 until 5).map { EqPresets.mapBandIndex(it, 5, 10) })
        // 1밴드·비정상 값 방어
        assertEquals(0, EqPresets.mapBandIndex(3, 5, 1))
        assertEquals(4, EqPresets.mapBandIndex(99, 5, 5))
        assertEquals(0, EqPresets.mapBandIndex(-5, 5, 5))
    }

    @Test
    fun carK8PresetBoostsLowAndPresenceBands() {
        val car = EqPresets.byKey("car_k8")
        assertNotNull(car)
        assertTrue(car.bandsDb[0] > 0f)
        assertTrue(car.bandsDb[4] > 0f)
    }
}
