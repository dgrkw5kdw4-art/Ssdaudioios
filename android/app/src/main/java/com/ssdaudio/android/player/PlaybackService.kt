package com.ssdaudio.android.player

import android.app.PendingIntent
import android.content.Intent
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.ssdaudio.android.MainActivity

/**
 * ExoPlayer 에는 현재 곡 1개만 들어 있으므로 기본 MediaSession 은 COMMAND_SEEK_TO_NEXT /
 * COMMAND_SEEK_TO_PREVIOUS 를 비활성화한다. 그러면 블루투스 이어버드·헤드셋·잠금화면의
 * 다음/이전 곡 버튼이 무시된다.
 *
 * 이 서비스는 ExoPlayer 를 [ForwardingPlayer] 로 감싸 다음/이전 명령을 항상 "가능"으로 노출하고,
 * 실제 호출(seekToNext/seekToNextMediaItem/seekToPrevious/seekToPreviousMediaItem)과
 * 미디어 버튼 이벤트를 [PlaybackCommandBridge] 를 통해 PlayerViewModel 의 playNext()/playPrevious()
 * 로 전달한다.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    /** 현재 곡 1개짜리 플레이어에서도 다음/이전 곡 명령을 항상 노출하는 래퍼 */
    private class QueueSkipForwardingPlayer(player: Player) : ForwardingPlayer(player) {

        private val extraCommands = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        )

        override fun getAvailableCommands(): Player.Commands {
            val builder = super.getAvailableCommands().buildUpon()
            for (command in extraCommands) builder.add(command)
            return builder.build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            for (c in extraCommands) {
                if (c == command) return true
            }
            return super.isCommandAvailable(command)
        }

        override fun seekToNext() {
            PlaybackCommandBridge.requestNext()
        }

        override fun seekToNextMediaItem() {
            PlaybackCommandBridge.requestNext()
        }

        override fun seekToPrevious() {
            PlaybackCommandBridge.requestPrevious()
        }

        override fun seekToPreviousMediaItem() {
            PlaybackCommandBridge.requestPrevious()
        }
    }

    private val mediaSessionCallback = object : MediaSession.Callback {
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            mediaButtonIntent: Intent
        ): Boolean {
            val event = IntentCompat.getParcelableExtra(
                mediaButtonIntent,
                Intent.EXTRA_KEY_EVENT,
                KeyEvent::class.java
            )
            if (event != null && event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        PlaybackCommandBridge.requestNext()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        PlaybackCommandBridge.requestPrevious()
                        return true
                    }
                }
            }
            return false
        }
    }

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val player = QueueSkipForwardingPlayer(exoPlayer)

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .setCallback(mediaSessionCallback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
