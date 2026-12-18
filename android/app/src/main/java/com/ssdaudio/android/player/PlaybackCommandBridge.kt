package com.ssdaudio.android.player

/**
 * PlaybackService(ExoPlayer/MediaSession)의 블루투스 이어버드·헤드셋·잠금화면 "다음/이전 곡"
 * 명령을 PlayerViewModel 의 큐 로직(playNext/playPrevious)으로 전달하는 브리지.
 *
 * ExoPlayer 에는 현재 곡 1개만 들어 있으므로 MediaSession 이 기본 제공하는 다음/이전 명령이
 * 비활성화된다. PlaybackService 의 ForwardingPlayer 가 해당 명령을 항상 노출하고
 * 이 브리지로 호출을 넘겨 준다.
 */
object PlaybackCommandBridge {
    @Volatile
    var onNext: (() -> Unit)? = null

    @Volatile
    var onPrevious: (() -> Unit)? = null

    fun requestNext() {
        onNext?.invoke()
    }

    fun requestPrevious() {
        onPrevious?.invoke()
    }
}
