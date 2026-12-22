package com.ssdaudio.android.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.ssdaudio.android.MainActivity
import com.ssdaudio.android.core.EqPresets

/**
 * ExoPlayer 에는 현재 곡 1개만 들어 있으므로 기본 MediaSession 은 COMMAND_SEEK_TO_NEXT /
 * COMMAND_SEEK_TO_PREVIOUS 를 비활성화한다. 그러면 블루투스 이어버드·헤드셋·잠금화면의
 * 다음/이전 곡 버튼이 무시된다.
 *
 * 이 서비스는 ExoPlayer 를 [ForwardingPlayer] 로 감싸 다음/이전 명령을 항상 "가능"으로 노출하고,
 * 실제 호출(seekToNext/seekToNextMediaItem/seekToPrevious/seekToPreviousMediaItem)과
 * 미디어 버튼 이벤트를 [PlaybackCommandBridge] 를 통해 PlayerViewModel 의 playNext()/playPrevious()
 * 로 전달한다.
 *
 * 또한 [MediaLibraryService] 를 상속해 Android Auto 에서 루트/가수/즐겨찾기/플레이리스트/곡을
 * 브라우징하고 재생할 수 있게 한다. 라이브러리 데이터는 [LibraryBridge.provider] 로 ViewModel 이 제공한다.
 *
 * 하이파이 EQ 는 ExoPlayer 의 audioSessionId 에 [Equalizer] 를 붙여 적용한다.
 * 기기 미지원·세션 미생성·권한 예외는 모두 격리해 기본 재생으로 안전하게 폴백한다.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var normalizeEnabled: Boolean = false
    private var eqEnabled: Boolean = false
    private var eqBands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)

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

    private val mediaSessionCallback = object : MediaLibrarySession.Callback {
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

        // ── Android Auto / 미디어 브라우저 라이브러리 탐색 ──────────────────────

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return Futures.immediateFuture(LibraryResult.ofItem(rootMediaItem(), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            itemId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = runCatching { mediaItemForId(itemId, null) }.getOrNull()
                ?: return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
            return Futures.immediateFuture(LibraryResult.ofItem(item, null))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
            val all = runCatching { childrenOf(parentId) }.getOrDefault(emptyList())
            val paged = pageSlice(all, page, pageSize)
            return Futures.immediateFuture(LibraryResult.ofItemList(paged, params))
        }

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onUnsubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String
        ): ListenableFuture<LibraryResult<Void>> {
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> {
            val results = runCatching { searchItems(query) }.getOrDefault(emptyList())
            return Futures.immediateFuture(LibraryResult.ofItemList(pageSlice(results, page, pageSize), params))
        }

        // ── 외부에서 선택한 곡을 앱 큐로 재생 ──────────────────────────────

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaItemsWithStartPosition> {
            if (mediaItems.isEmpty()) {
                return Futures.immediateFuture(MediaItemsWithStartPosition(emptyList(), 0, 0L))
            }
            val safeIndex = startIndex.coerceIn(0, mediaItems.lastIndex)
            val ids = mediaItems.mapNotNull { it.mediaId.takeIf { id -> id.isNotBlank() } }
                .map { it.removePrefix(LibraryBridge.TRACK_PREFIX) }
            runCatching {
                LibraryBridge.provider?.onExternalPlay(ids, safeIndex, startPositionMs)
            }
            // ExoPlayer 에는 시작 곡 1개만 넘긴다 (수십만 곡 목록을 한 번에 넣지 않는다).
            val first = mediaItems[safeIndex]
            return Futures.immediateFuture(
                MediaItemsWithStartPosition(listOf(first), 0, startPositionMs.coerceAtLeast(0L))
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            return Futures.immediateFuture(mediaItems.toList())
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val last = runCatching { LibraryBridge.provider?.lastPlayed() }.getOrNull()
            if (last != null) {
                val (track, positionMs) = last
                val item = trackToMediaItem(track)
                runCatching {
                    LibraryBridge.provider?.onExternalPlay(listOf(track.id), 0, positionMs)
                }
                return Futures.immediateFuture(
                    MediaItemsWithStartPosition(listOf(item), 0, positionMs.coerceAtLeast(0L))
                )
            }
            return Futures.immediateFuture(MediaItemsWithStartPosition(emptyList(), 0, 0L))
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
        this.exoPlayer = exoPlayer

        // 음량 평준화(ON/OFF), 크로스페이드 볼륨 페이드, 하이파이 EQ 를 ViewModel 과 연결한다.
        normalizeEnabled = PlaybackFxBridge.normalizeEnabled
        eqEnabled = PlaybackFxBridge.eqEnabled
        eqBands = PlaybackFxBridge.eqBands
        PlaybackFxBridge.onNormalizeChanged = { enabled ->
            normalizeEnabled = enabled
            attachLoudnessEnhancer()
        }
        PlaybackFxBridge.onVolumeChanged = { volume ->
            runCatching { exoPlayer.volume = volume.coerceIn(0f, 1f) }
        }
        PlaybackFxBridge.onEqChanged = { enabled, bands ->
            eqEnabled = enabled
            eqBands = bands
            attachEqualizer()
        }
        runCatching { exoPlayer.volume = PlaybackFxBridge.currentVolume.coerceIn(0f, 1f) }
        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                // 오디오 세션이 준비/변경되면 LoudnessEnhancer 와 Equalizer 를 다시 연결한다.
                attachLoudnessEnhancer()
                attachEqualizer()
            }
        })
        attachLoudnessEnhancer()
        attachEqualizer()

        val player = QueueSkipForwardingPlayer(exoPlayer)

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, mediaSessionCallback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    // ── 음량 평준화 (LoudnessEnhancer) ────────────────────────────────────────

    /**
     * 음량 평준화: ExoPlayer 의 audioSessionId 에 LoudnessEnhancer 를 붙여
     * 트랙별 음압이 낮은 곡을 보정한다. 지원하지 않는 기기·에뮬레이터에서는
     * 예외를 모두 무시하고 기본 재생으로 안전하게 폴백한다.
     */
    private fun attachLoudnessEnhancer() {
        releaseLoudnessEnhancer()
        if (!normalizeEnabled) return
        val player = exoPlayer ?: return
        val sessionId = runCatching { player.audioSessionId }.getOrDefault(0)
        if (sessionId == 0) return
        try {
            val enhancer = LoudnessEnhancer(sessionId)
            enhancer.setTargetGain(NORMALIZE_TARGET_GAIN_MB)
            enhancer.enabled = true
            loudnessEnhancer = enhancer
        } catch (t: Throwable) {
            loudnessEnhancer = null
        }
    }

    private fun releaseLoudnessEnhancer() {
        loudnessEnhancer?.let { enhancer ->
            runCatching {
                enhancer.enabled = false
                enhancer.release()
            }
        }
        loudnessEnhancer = null
    }

    // ── 하이파이 EQ (Equalizer) ────────────────────────────────────────────────

    /**
     * 5밴드 UI 설정을 기기 Equalizer 밴드로 매핑해 적용한다.
     * 꺼져 있으면 해제한다. 기기 미지원·세션 없음·예외 시에도 앱은 절대 종료되지 않고
     * 상태 문구만 남긴다.
     */
    private fun attachEqualizer() {
        releaseEqualizer()
        val player = exoPlayer ?: return
        if (!eqEnabled) {
            reportEqStatus("EQ 꺼짐")
            return
        }
        val sessionId = runCatching { player.audioSessionId }.getOrDefault(0)
        if (sessionId == 0) {
            reportEqStatus("오디오 세션 준비 중")
            return
        }
        try {
            val eq = Equalizer(0, sessionId)
            val deviceBands = eq.numberOfBands.toInt()
            if (deviceBands <= 0) {
                runCatching { eq.release() }
                reportEqStatus("이 기기에서 EQ를 지원하지 않습니다")
                return
            }
            val range = eq.bandLevelRange
            if (range == null || range.size < 2) {
                runCatching { eq.release() }
                reportEqStatus("이 기기에서 EQ를 지원하지 않습니다")
                return
            }
            val minMb = range[0]
            val maxMb = range[1]
            for (uiIndex in 0 until EqPresets.BAND_COUNT) {
                runCatching {
                    val deviceBand = EqPresets.mapBandIndex(uiIndex, EqPresets.BAND_COUNT, deviceBands)
                    val levelMb = EqPresets.dbToMillibel(eqBands.getOrElse(uiIndex) { 0f }, minMb, maxMb)
                    eq.setBandLevel(deviceBand.toShort(), levelMb)
                }
            }
            runCatching { eq.enabled = true }
            equalizer = eq
            reportEqStatus("EQ 적용 · ${deviceBands}밴드")
        } catch (t: Throwable) {
            equalizer = null
            reportEqStatus("이 기기에서 EQ를 지원하지 않습니다")
        }
    }

    private fun releaseEqualizer() {
        equalizer?.let { eq ->
            runCatching {
                eq.enabled = false
                eq.release()
            }
        }
        equalizer = null
    }

    private fun reportEqStatus(status: String) {
        runCatching { PlaybackFxBridge.onEqStatus?.invoke(status) }
    }

    // ── 라이브러리 항목 → MediaItem 변환 ─────────────────────────────────────

    private fun rootMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(LibraryBridge.ROOT_ID)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle("SSD Audio")
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build()
        )
        .build()

    private fun folderMediaItem(
        id: String,
        title: String,
        subtitle: String? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
    ): MediaItem {
        val builder = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
        if (!subtitle.isNullOrBlank()) builder.setArtist(subtitle)
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(builder.build())
            .build()
    }

    private fun trackToMediaItem(track: LibraryBridge.AutoTrack): MediaItem = MediaItem.Builder()
        .setMediaId(track.id)
        .setUri(track.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist ?: track.folderPath)
                .setAlbumTitle(track.folderPath)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()

    private fun mediaItemForId(itemId: String, extra: LibraryBridge.AutoTrack?): MediaItem? {
        if (itemId == LibraryBridge.ROOT_ID) return rootMediaItem()
        if (itemId == LibraryBridge.ARTISTS_ID) {
            return folderMediaItem(itemId, "가수", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS)
        }
        if (itemId == LibraryBridge.FAVORITES_ID) {
            return folderMediaItem(itemId, "즐겨찾기", mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST)
        }
        if (itemId == LibraryBridge.PLAYLISTS_ID) {
            return folderMediaItem(itemId, "플레이리스트", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
        }
        if (itemId.startsWith(LibraryBridge.ARTIST_PREFIX)) {
            val name = itemId.removePrefix(LibraryBridge.ARTIST_PREFIX)
            return folderMediaItem(itemId, name, mediaType = MediaMetadata.MEDIA_TYPE_ARTIST)
        }
        if (itemId.startsWith(LibraryBridge.PLAYLIST_PREFIX)) {
            val id = itemId.removePrefix(LibraryBridge.PLAYLIST_PREFIX)
            val provider = LibraryBridge.provider
            val name = provider?.playlists()?.firstOrNull { it.first == id }?.second ?: "플레이리스트"
            return folderMediaItem(itemId, name, mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST)
        }
        val trackId = itemId.removePrefix(LibraryBridge.TRACK_PREFIX)
        val track = extra ?: LibraryBridge.provider?.track(trackId) ?: return null
        return trackToMediaItem(track)
    }

    private fun childrenOf(parentId: String): List<MediaItem> {
        val provider = LibraryBridge.provider ?: return emptyList()
        return when {
            parentId == LibraryBridge.ROOT_ID -> listOf(
                folderMediaItem(LibraryBridge.ARTISTS_ID, "가수", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                folderMediaItem(LibraryBridge.FAVORITES_ID, "즐겨찾기", mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folderMediaItem(LibraryBridge.PLAYLISTS_ID, "플레이리스트", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
            )
            parentId == LibraryBridge.ARTISTS_ID -> provider.artists().map { (name, count) ->
                folderMediaItem(
                    LibraryBridge.ARTIST_PREFIX + name,
                    name,
                    subtitle = "${count}곡",
                    mediaType = MediaMetadata.MEDIA_TYPE_ARTIST
                )
            }
            parentId == LibraryBridge.FAVORITES_ID -> provider.favorites().map { trackToMediaItem(it) }
            parentId == LibraryBridge.PLAYLISTS_ID -> provider.playlists().map { (id, name) ->
                folderMediaItem(
                    LibraryBridge.PLAYLIST_PREFIX + id,
                    name,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                )
            }
            parentId.startsWith(LibraryBridge.ARTIST_PREFIX) ->
                provider.artistTracks(parentId.removePrefix(LibraryBridge.ARTIST_PREFIX))
                    .map { trackToMediaItem(it) }
            parentId.startsWith(LibraryBridge.PLAYLIST_PREFIX) ->
                provider.playlistTracks(parentId.removePrefix(LibraryBridge.PLAYLIST_PREFIX))
                    .map { trackToMediaItem(it) }
            else -> emptyList()
        }
    }

    private fun searchItems(query: String): List<MediaItem> {
        val provider = LibraryBridge.provider ?: return emptyList()
        return provider.search(query, SEARCH_LIMIT).map { trackToMediaItem(it) }
    }

    private fun pageSlice(list: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        if (pageSize <= 0 || pageSize >= list.size) return list.take(MAX_BROWSE_ITEMS)
        val start = (page.coerceAtLeast(0) * pageSize).coerceAtLeast(0)
        if (start >= list.size) return emptyList()
        val end = minOf(list.size, start + pageSize, MAX_BROWSE_ITEMS)
        return list.subList(start, end)
    }

    override fun onDestroy() {
        PlaybackFxBridge.onNormalizeChanged = null
        PlaybackFxBridge.onVolumeChanged = null
        PlaybackFxBridge.onEqChanged = null
        PlaybackFxBridge.onEqStatus = null
        releaseLoudnessEnhancer()
        releaseEqualizer()
        exoPlayer = null
        mediaLibrarySession?.run {
            player.release()
            release()
        }
        mediaLibrarySession = null
        super.onDestroy()
    }

    companion object {
        /** LoudnessEnhancer 목표 게인 (mB). 약 +2.5dB 로 조용한 트랙을 보정한다. */
        private const val NORMALIZE_TARGET_GAIN_MB = 250
        private const val SEARCH_LIMIT = 100
        private const val MAX_BROWSE_ITEMS = 1000
    }
}
