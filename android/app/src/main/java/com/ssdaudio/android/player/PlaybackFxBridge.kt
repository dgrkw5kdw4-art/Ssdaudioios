package com.ssdaudio.android.player

/**
 * PlayerViewModel(설정: 음량 평준화·크로스페이드 / 볼륨 페이드 / 하이파이 EQ)과
 * PlaybackService(ExoPlayer · LoudnessEnhancer · Equalizer)를 연결하는 브리지.
 *
 * MediaController 를 통해서는 ExoPlayer 의 `audioSessionId` 나 `LoudnessEnhancer` / `Equalizer` 에
 * 직접 접근할 수 없으므로, 같은 프로세스 안의 서비스가 핸들러를 등록하고 ViewModel 이 호출한다.
 * 서비스가 아직 생성되기 전에 설정된 값은 여기에 보관해 두었다가 서비스 생성 시 적용한다.
 */
object PlaybackFxBridge {
    /** 음량 평준화 ON/OFF (원하는 상태). 값이 바뀌면 서비스 핸들러로 전달된다. */
    @Volatile
    var normalizeEnabled: Boolean = false
        set(value) {
            field = value
            onNormalizeChanged?.invoke(value)
        }

    /** 마지막으로 요청된 출력 볼륨 (0..1). 서비스 생성 시 이 값으로 시작한다. */
    @Volatile
    var currentVolume: Float = 1f
        private set

    /** 하이파이 EQ ON/OFF (원하는 상태) */
    @Volatile
    var eqEnabled: Boolean = false
        private set

    /** 하이파이 EQ 5밴드 dB 값 (-12..+12). [setEq] 로만 갱신한다. */
    @Volatile
    var eqBands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
        private set

    @Volatile
    var onNormalizeChanged: ((Boolean) -> Unit)? = null

    @Volatile
    var onVolumeChanged: ((Float) -> Unit)? = null

    /** 서비스가 EQ 를 적용/해제할 때 호출된다: (enabled, 5밴드 dB) */
    @Volatile
    var onEqChanged: ((Boolean, List<Float>) -> Unit)? = null

    /** 서비스가 EQ 상태 문구를 알려 줄 때 호출된다 (예: "이 기기에서 EQ를 지원하지 않습니다") */
    @Volatile
    var onEqStatus: ((String) -> Unit)? = null

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        currentVolume = v
        onVolumeChanged?.invoke(v)
    }

    /** EQ 설정을 저장하고 서비스에 즉시 적용을 요청한다. */
    fun setEq(enabled: Boolean, bandsDb: List<Float>) {
        eqEnabled = enabled
        eqBands = List(5) { i -> (bandsDb.getOrElse(i) { 0f }).coerceIn(-12f, 12f) }
        onEqChanged?.invoke(enabled, eqBands)
    }
}
