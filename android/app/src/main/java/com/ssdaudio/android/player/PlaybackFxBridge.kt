package com.ssdaudio.android.player

/**
 * PlayerViewModel(설정: 음량 평준화·크로스페이드 / 볼륨 페이드)과
 * PlaybackService(ExoPlayer · LoudnessEnhancer)를 연결하는 브리지.
 *
 * MediaController 를 통해서는 ExoPlayer 의 `audioSessionId` 나 `LoudnessEnhancer` 에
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

    @Volatile
    var onNormalizeChanged: ((Boolean) -> Unit)? = null

    @Volatile
    var onVolumeChanged: ((Float) -> Unit)? = null

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        currentVolume = v
        onVolumeChanged?.invoke(v)
    }
}
