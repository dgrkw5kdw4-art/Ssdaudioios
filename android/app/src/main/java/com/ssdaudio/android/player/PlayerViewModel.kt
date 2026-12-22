package com.ssdaudio.android.player

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.ssdaudio.android.core.ArtistIndex
import com.ssdaudio.android.core.ArtistSummary
import com.ssdaudio.android.core.Crossfade
import com.ssdaudio.android.core.EqPreset
import com.ssdaudio.android.core.EqPresets
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.FolderPlayHistory
import com.ssdaudio.android.core.FolderPlayStats
import com.ssdaudio.android.core.FolderTree
import com.ssdaudio.android.core.IndexCacheCodec
import com.ssdaudio.android.core.KoreanChoseong
import com.ssdaudio.android.core.LibraryIndexCache
import com.ssdaudio.android.core.LibraryOps
import com.ssdaudio.android.core.LibrarySanitizer
import com.ssdaudio.android.core.LibrarySearch
import com.ssdaudio.android.core.LibrarySync
import com.ssdaudio.android.core.SSDLibraryFile
import com.ssdaudio.android.core.SsdIndexSync
import com.ssdaudio.android.core.LrcLine
import com.ssdaudio.android.core.LrcParser
import com.ssdaudio.android.core.PlaybackQueue
import com.ssdaudio.android.core.Playlist
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.SavedLibraryData
import com.ssdaudio.android.core.SSD_ROOT_FOLDER_PATH
import com.ssdaudio.android.core.ScanPhase
import com.ssdaudio.android.core.ScanProgress
import com.ssdaudio.android.core.SkippedFile
import com.ssdaudio.android.core.SleepTimer
import com.ssdaudio.android.core.SleepTimerMode
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.data.SafLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 앱 전체 상태(라이브러리·연결·재생·보관함)를 보유하는 ViewModel.
 * - SAF 폴더 연결/캐시 우선 복원/수동 재스캔
 * - 불량 파일(0바이트·접근 불가·손상) 스킵 기록 및 재생 실패 시 자동 다음 곡
 * - 백그라운드 아티스트 태그 인덱싱(MediaMetadataRetriever) 및 가수 검색/모아보기
 * - Media3 MediaController 로 PlaybackService(ExoPlayer) 제어
 *   (수십만 곡 전체를 setMediaItems 로 넘기지 않고 "현재 곡 1개"만 넘긴다)
 * - 즐겨찾기·플레이리스트·가사 오프셋 영구 저장
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val saf = SafLibrary(application)
    private val libraryPrefs =
        application.getSharedPreferences("ssd_audio_library_v1", Context.MODE_PRIVATE)
    private val queue = PlaybackQueue()

    // ── 라이브러리(SSD) 상태 ─────────────────────────────────────────────
    var tracks by mutableStateOf<List<TrackItem>>(emptyList())
        private set
    var folderTree by mutableStateOf<List<FolderNode>>(emptyList())
        private set
    var tracksByFolder by mutableStateOf<Map<String, List<TrackItem>>>(emptyMap())
        private set
    var tracksById by mutableStateOf<Map<String, TrackItem>>(emptyMap())
        private set
    var libraryVersion by mutableIntStateOf(0)
        private set
    /** 가수 인덱스가 바뀔 때(새 가수 발견/라이브러리 교체) 증가 */
    var artistVersion by mutableIntStateOf(0)
        private set
    var connectedRootName by mutableStateOf<String?>(null)
        private set
    var statusMessage by mutableStateOf("최초 1회 SSD 음악 폴더를 선택해 주세요.")
        private set
    var isScanning by mutableStateOf(false)
        private set
    /** 실시간 스캔 진행 상황 (스캔 중 실시간 곡/폴더/불량 카운트 + 완료 후 최종 합계) */
    var scanProgress by mutableStateOf(ScanProgress())
        private set
    /** 스캔·태그 인덱싱·재생 중 건너뛴 불량 파일 목록 (상대 경로 + 사유) */
    var skippedFiles by mutableStateOf<List<SkippedFile>>(emptyList())
        private set

    // ── 재생 상태 ────────────────────────────────────────────────────────
    var currentTrack by mutableStateOf<TrackItem?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(RepeatMode.OFF)
        private set
    var activeLyricIndex by mutableStateOf(-1)
        private set
    /** 현재 재생 중인 곡 1곡의 앨범 커버 (태그 아트워크). 없으면 null. 캐시 JSON 에는 저장하지 않는다. */
    var currentArtwork by mutableStateOf<ImageBitmap?>(null)
        private set

    // ── 보관함 상태 ──────────────────────────────────────────────────────
    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    var lrcOffsets by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var lrcLinesByTrack by mutableStateOf<Map<String, List<LrcLine>>>(emptyMap())
        private set

    // ── 재생 설정 (음량 평준화 · 크로스페이드) ──────────────────────────────
    var normalizeVolume by mutableStateOf(false)
        private set
    var crossfadeSeconds by mutableIntStateOf(0)
        private set

    // ── 하이파이 EQ (v10) ─────────────────────────────────────────────────
    var eqEnabled by mutableStateOf(false)
        private set
    var eqPresetKey by mutableStateOf(EqPresets.FLAT.key)
        private set
    var eqBands by mutableStateOf(List(EqPresets.BAND_COUNT) { 0f })
        private set
    /** 기기 EQ 지원 상태 문구 (PlaybackService 가 알려 준다) */
    var eqStatus by mutableStateOf("")
        private set
    private var customEqBands: List<Float> = List(EqPresets.BAND_COUNT) { 0f }

    // ── 취침 타이머 (v10) ─────────────────────────────────────────────────
    var sleepTimerMode by mutableStateOf<SleepTimerMode?>(null)
        private set
    var sleepTimerRemainingMs by mutableStateOf(0L)
        private set
    private var sleepTimerEndAtMs = 0L

    // ── 블루투스 자동 이어 듣기 (v10) ──────────────────────────────────────
    var bluetoothAutoResume by mutableStateOf(true)
        private set

    // ── 폴더 재생 기록 / 숨은 폴더 추천 (v10) ──────────────────────────────
    var folderStatsVersion by mutableIntStateOf(0)
        private set
    private var folderPlayStats = FolderPlayStats()
    private var lastTrackId: String? = null
    private var lastPositionMs: Long = 0L
    private var lastSavedPositionAtMs: Long = 0L

    // ── SSD 보관함 동기화 (SSDAudio_library.json) ──────────────────────────
    /** 마지막 SSD 동기화 시각 (epoch ms, 0이면 아직 없음) */
    var lastLibrarySyncAt by mutableStateOf(0L)
        private set
    var librarySyncMessage by mutableStateOf<String?>(null)
        private set

    // ── SSD 공용 라이브러리 인덱스 (SSDAudio_index.json) ─────────────────────
    /** 마지막으로 SSD 인덱스를 저장(또는 불러온) 시각 (epoch ms, 0이면 아직 없음) */
    var lastIndexSaveAt by mutableStateOf(0L)
        private set
    /** SSD 인덱스에 들어 있던 곡 수 */
    var lastIndexTrackCount by mutableStateOf(0)
        private set
    var ssdIndexMessage by mutableStateOf<String?>(null)
        private set

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var connectedTreeUri: Uri? = null
    private var connectedRootDocId: String = ""
    private var scanGeneration = 0
    private var playRequestGeneration = 0
    private var mountRetryScheduled = false
    private var mountRetryJob: Job? = null
    private val parsedLyrics = HashMap<String, List<LrcLine>>()

    // O(1) 조회용 인덱스 (Compose 상태 tracksById 도 같은 맵을 가리킨다)
    private var tracksByIdMap = HashMap<String, TrackItem>()
    private var trackIndexById = HashMap<String, Int>()
    private var tagCheckedIds = HashSet<String>()

    // 가수(아티스트) 인덱스: key(소문자) -> 곡 id 목록 / 표시 이름
    private var artistIdsByKey = HashMap<String, MutableList<String>>()
    private var artistNameByKey = HashMap<String, String>()
    private var artistSummariesCache: List<ArtistSummary>? = null

    // 인덱스 캐시(아티스트 태그 반영 저장용) 및 백그라운드 태그 인덱싱 상태
    private var currentCache: LibraryIndexCache? = null
    private var cacheAppliedTreeUri: String? = null
    private var tagIndexGeneration = 0
    private var tagIndexJob: Job? = null
    private var consecutivePlaybackFailures = 0
    private var playbackEntryGeneration = 0
    private var artworkJob: Job? = null

    // 크로스페이드 페이드 상태
    private var fadeInTrackId: String? = null
    private var fadeInStartMs: Long = 0L
    private var lastCrossfadeVolume: Float = -1f
    // 블루투스 자동 이어 듣기 볼륨 페이드인 상태 (2.5초)
    private var autoResumeFadeId: String? = null
    private var autoResumeFadeStartMs: Long = 0L
    // 블루투스 오디오 연결 감시
    private var bluetoothMonitor: BluetoothAutoResumeMonitor? = null

    // SSD 보관함 동기화 상태
    private var autoSyncJob: Job? = null
    private var autoIndexSaveJob: Job? = null
    private var ssdReadOnly = false
    private var libraryUpdatedAtMs: Long = 0L

    // 블루투스 이어버드·잠금화면의 다음/이전 곡 명령 브리지 핸들러
    private val nextBridgeHandler: () -> Unit = {
        viewModelScope.launch(Dispatchers.Main.immediate) { playNext() }
    }
    private val previousBridgeHandler: () -> Unit = {
        viewModelScope.launch(Dispatchers.Main.immediate) { playPrevious() }
    }

    init {
        loadSavedLibrary()
        startPositionTicker()
        connectController()
        registerPlaybackCommandBridge()
        registerEqStatusBridge()
        registerLibraryBridge()
        startBluetoothMonitor()
        restoreSavedSSD(retryOnMountFailure = true)
    }

    private fun registerPlaybackCommandBridge() {
        PlaybackCommandBridge.onNext = nextBridgeHandler
        PlaybackCommandBridge.onPrevious = previousBridgeHandler
    }

    private val eqStatusHandler: (String) -> Unit = { status ->
        eqStatus = status
    }

    private fun registerEqStatusBridge() {
        PlaybackFxBridge.onEqStatus = eqStatusHandler
        // 서비스가 아직 생성되기 전에 저장된 EQ 설정을 브리지에 올려 둔다.
        PlaybackFxBridge.setEq(eqEnabled, eqBands)
    }

    private fun startBluetoothMonitor() {
        if (bluetoothMonitor != null) return
        runCatching {
            val monitor = BluetoothAutoResumeMonitor(getApplication()) {
                onBluetoothAudioConnected()
            }
            monitor.start()
            bluetoothMonitor = monitor
        }
    }

    /** 블루투스 오디오 기기가 새로 연결됐을 때: 토글이 켜져 있고 재생 중이 아니면 마지막 곡을 이어 재생 */
    private fun onBluetoothAudioConnected() {
        if (!bluetoothAutoResume) return
        if (isPlaying) return
        viewModelScope.launch(Dispatchers.Main.immediate) {
            resumeLastPlaybackFromBluetooth()
        }
    }

    // ── Android Auto / MediaLibraryService 브리지 ──────────────────────────

    private fun autoTrack(track: TrackItem): LibraryBridge.AutoTrack = LibraryBridge.AutoTrack(
        id = track.id,
        title = track.title,
        artist = track.artist,
        uri = track.uri,
        ext = track.ext,
        folderPath = track.folderPath
    )

    private fun registerLibraryBridge() {
        LibraryBridge.provider = object : LibraryBridge.Provider {
            override fun artists(): List<Pair<String, Int>> =
                artistSummaries().map { it.name to it.trackCount }

            override fun artistTracks(artistName: String): List<LibraryBridge.AutoTrack> =
                tracksForArtist(artistName)
                    .filter { it.uri.isNotBlank() }
                    .map { autoTrack(it) }

            override fun favorites(): List<LibraryBridge.AutoTrack> =
                favoriteTracks().filter { it.uri.isNotBlank() }.map { autoTrack(it) }

            override fun playlists(): List<Pair<String, String>> =
                playlists.map { it.id to it.name }

            override fun playlistTracks(playlistId: String): List<LibraryBridge.AutoTrack> {
                val playlist = playlists.firstOrNull { it.id == playlistId } ?: return emptyList()
                return tracksForIds(playlist.trackIds)
                    .filter { it.uri.isNotBlank() }
                    .map { autoTrack(it) }
            }

            override fun track(id: String): LibraryBridge.AutoTrack? =
                tracksByIdMap[id]?.takeIf { it.uri.isNotBlank() }?.let { autoTrack(it) }

            override fun search(query: String, limit: Int): List<LibraryBridge.AutoTrack> {
                val q = query.trim()
                if (q.isEmpty() || limit <= 0) return emptyList()
                val out = ArrayList<LibraryBridge.AutoTrack>(minOf(limit, 32))
                for (t in tracks) {
                    if (t.uri.isBlank()) continue
                    if (KoreanChoseong.matches(q, t.title) ||
                        KoreanChoseong.matches(q, t.artist) ||
                        KoreanChoseong.matches(q, t.folderPath)
                    ) {
                        out.add(autoTrack(t))
                        if (out.size >= limit) break
                    }
                }
                return out
            }

            override fun lastPlayed(): Pair<LibraryBridge.AutoTrack, Long>? {
                val id = lastTrackId ?: currentTrack?.id ?: return null
                val track = tracksByIdMap[id]?.takeIf { it.uri.isNotBlank() } ?: return null
                return autoTrack(track) to lastPositionMs.coerceAtLeast(0L)
            }

            override fun onExternalPlay(mediaIds: List<String>, index: Int, positionMs: Long) {
                viewModelScope.launch(Dispatchers.Main.immediate) {
                    externalPlay(mediaIds, index, positionMs)
                }
            }
        }
    }

    /** Android Auto 등 외부 미디어 브라우저에서 선택한 곱 목록/인덱스로 앱 큐를 재생한다. */
    fun externalPlay(mediaIds: List<String>, index: Int, positionMs: Long) {
        if (controller == null) return
        val valid = mediaIds.filter { tracksByIdMap.containsKey(it) }
        if (valid.isEmpty()) return
        val targetId = mediaIds.getOrNull(index)?.takeIf { valid.contains(it) } ?: valid.first()
        val idx = valid.indexOf(targetId).coerceAtLeast(0)
        playRequestGeneration += 1
        consecutivePlaybackFailures = 0
        queue.playAtIndex(valid, idx)
        shuffle = queue.shuffle
        currentTrack = tracksByIdMap[targetId]
        resetFadeVolume()
        playCurrentQueueEntry(positionMs.coerceAtLeast(0L))
    }

    // ── MediaController 연결 ─────────────────────────────────────────────

    private fun connectController() {
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val c = future.get()
                controller = c
                c.addListener(playerListener)
                syncFromController()
            } catch (e: Exception) {
                statusMessage = "플레이어 연결 실패: ${e.localizedMessage ?: "알 수 없는 오류"}"
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            val c = controller ?: return
            positionMs = c.currentPosition.coerceAtLeast(0L)
            if (c.duration > 0) durationMs = c.duration
            updateActiveLyric()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller ?: return
            when (playbackState) {
                Player.STATE_READY -> {
                    consecutivePlaybackFailures = 0
                    if (c.duration > 0) durationMs = c.duration
                    positionMs = c.currentPosition.coerceAtLeast(0L)
                }
                Player.STATE_ENDED -> {
                    isPlaying = false
                    if (c.duration > 0) positionMs = c.duration
                    updateActiveLyric()
                    onTrackEnded()
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // 손상된 파일이거나 디코딩할 수 없는 파일: 경로·사유를 기록하고 다음 곡으로 스킵
            val failedId = currentTrack?.id ?: queue.currentId ?: return
            recordSkipped(failedId, "재생 실패")
            handlePlaybackFailure()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller
            if (c != null) {
                durationMs = c.duration.takeIf { it > 0 } ?: 0L
                positionMs = 0L
            }
            val id = mediaItem?.mediaId
            currentTrack = id?.let { tracksById[it] }
            activeLyricIndex = -1
            currentTrack?.let { ensureLyricsLoaded(it) }
            updateActiveLyric()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val c = controller ?: return
            positionMs = c.currentPosition.coerceAtLeast(0L)
            updateActiveLyric()
        }
    }

    private fun syncFromController() {
        val c = controller ?: return
        isPlaying = c.isPlaying
        durationMs = c.duration.takeIf { it > 0 } ?: 0L
        positionMs = c.currentPosition.coerceAtLeast(0L)
        shuffle = queue.shuffle
        repeatMode = queue.repeatMode
        // ExoPlayer 에는 현재 곡 1개만 들어 있으므로 미디어 목록으로 큐를 재구성하지 않는다.
        val id = c.currentMediaItem?.mediaId ?: queue.currentId
        currentTrack = id?.let { tracksById[it] } ?: currentTrack
        currentTrack?.let { ensureLyricsLoaded(it) }
        updateActiveLyric()
    }

    private fun startPositionTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(150)
                val c = controller
                if (c != null && c.isPlaying) {
                    positionMs = c.currentPosition.coerceAtLeast(0L)
                    val d = c.duration
                    if (d > 0) durationMs = d
                    updateActiveLyric()
                    updateCrossfadeVolume()
                    persistLastPlayedThrottled(c)
                }
                updateSleepTimerTick()
            }
        }
    }

    // ── 마지막 재생 곡·위치 (블루투스 자동 이어 듣기 · Auto 재생 재개) ─────────

    private fun persistLastPlayedThrottled(c: MediaController) {
        val now = System.currentTimeMillis()
        if (now - lastSavedPositionAtMs < LAST_POSITION_SAVE_INTERVAL_MS) return
        val track = currentTrack ?: return
        lastSavedPositionAtMs = now
        lastTrackId = track.id
        lastPositionMs = c.currentPosition.coerceAtLeast(0L)
        libraryPrefs.edit()
            .putString(KEY_LAST_TRACK_ID, lastTrackId)
            .putLong(KEY_LAST_POSITION_MS, lastPositionMs)
            .apply()
    }

    private fun saveLastPlayedNow() {
        val track = currentTrack ?: return
        val c = controller
        lastTrackId = track.id
        lastPositionMs = c?.currentPosition?.coerceAtLeast(0L) ?: positionMs.coerceAtLeast(0L)
        libraryPrefs.edit()
            .putString(KEY_LAST_TRACK_ID, lastTrackId)
            .putLong(KEY_LAST_POSITION_MS, lastPositionMs)
            .apply()
    }

    /** 블루투스 오디오 연결 시: 마지막 곡/위치에서 2.5초 페이드인으로 이어 재생한다. */
    private fun resumeLastPlaybackFromBluetooth() {
        if (!bluetoothAutoResume || isPlaying) return
        val c = controller ?: return
        val id = lastTrackId ?: currentTrack?.id ?: return
        val track = tracksByIdMap[id] ?: return
        val resumeAt = if (currentTrack?.id == id && positionMs > 0L) positionMs else lastPositionMs
        val pos = resumeAt.coerceAtLeast(0L)
        val sameLoaded = c.mediaItemCount > 0 && c.currentMediaItem?.mediaId == id && currentTrack?.id == id
        if (sameLoaded) {
            autoResumeFadeId = id
            autoResumeFadeStartMs = SystemClock.elapsedRealtime()
            lastCrossfadeVolume = 0f
            PlaybackFxBridge.setVolume(0f)
            c.seekTo(pos)
            positionMs = pos
            c.play()
            statusMessage = "블루투스 연결 · 이어 듣기 (${track.title})"
            return
        }
        val gen = ++playRequestGeneration
        consecutivePlaybackFailures = 0
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.Default) {
                val all = tracks
                val ids = ArrayList<String>(all.size).also { out -> for (t in all) out.add(t.id) }
                var idx = ids.indexOf(id)
                if (idx < 0) {
                    ids.clear()
                    ids.add(track.id)
                    idx = 0
                }
                Pair(ids, idx)
            }
            if (gen != playRequestGeneration) return@launch
            queue.playAtIndex(prepared.first, prepared.second)
            shuffle = queue.shuffle
            autoResumeFadeId = id
            autoResumeFadeStartMs = SystemClock.elapsedRealtime()
            lastCrossfadeVolume = 0f
            PlaybackFxBridge.setVolume(0f)
            playCurrentQueueEntry(pos)
            statusMessage = "블루투스 연결 · 이어 듣기 (${track.title})"
        }
    }

    // ── 가사 ─────────────────────────────────────────────────────────────

    private fun ensureLyricsLoaded(track: TrackItem) {
        val cached = parsedLyrics[track.id]
        if (cached != null) {
            if (lrcLinesByTrack[track.id] != cached) {
                lrcLinesByTrack = lrcLinesByTrack + (track.id to cached)
            }
            return
        }
        val lrcUri = track.lrcUri
        val lrcRelPath = track.lrcRelPath
        if (lrcUri == null && lrcRelPath.isNullOrEmpty()) {
            parsedLyrics[track.id] = emptyList()
            lrcLinesByTrack = lrcLinesByTrack + (track.id to emptyList())
            return
        }
        viewModelScope.launch {
            val lines = withContext(Dispatchers.IO) {
                runCatching {
                    // SSDAudio_index.json 에서 복원한 곡은 lrcUri 가 없고 lrcRelPath 만 있다.
                    // 재생 시점에 상대 경로로 SAF 문서 URI 를 찾아 가사를 읽는다.
                    val uriString = lrcUri ?: lrcRelPath?.let { rel ->
                        val tree = connectedTreeUri ?: return@let null
                        saf.resolveDocumentId(tree, rel)?.let { saf.documentUriString(tree, it) }
                    }
                    if (uriString.isNullOrEmpty()) return@runCatching emptyList()
                    getApplication<Application>().contentResolver
                        .openInputStream(Uri.parse(uriString))
                        ?.use { input -> LrcParser.parse(input.readBytes()) }
                }.getOrNull() ?: emptyList()
            }
            parsedLyrics[track.id] = lines
            lrcLinesByTrack = lrcLinesByTrack + (track.id to lines)
            if (currentTrack?.id == track.id) updateActiveLyric()
        }
    }

    private fun updateActiveLyric() {
        val track = currentTrack
        if (track == null) {
            activeLyricIndex = -1
            return
        }
        val lines = lrcLinesByTrack[track.id].orEmpty()
        if (lines.isEmpty()) {
            activeLyricIndex = -1
            return
        }
        val offset = lrcOffsets[track.id] ?: 0.0
        val effectiveSeconds = positionMs / 1000.0 + offset
        activeLyricIndex = LrcParser.activeIndex(lines, effectiveSeconds)
    }

    fun nudgeLrcOffset(delta: Double) {
        val id = currentTrack?.id ?: return
        lrcOffsets = LibraryOps.nudgeLrcOffset(lrcOffsets, id, delta)
        saveLibrary()
        updateActiveLyric()
    }

    // ── 불량 파일 기록 ──────────────────────────────────────────────────

    /** 같은 경로가 이미 있으면 사유만 갱신하고, 없으면 목록에 추가한다. */
    fun recordSkipped(path: String, reason: String) {
        val current = skippedFiles
        val idx = current.indexOfFirst { it.path == path }
        if (idx >= 0) {
            if (current[idx].reason == reason) return
            val updated = ArrayList(current)
            updated[idx] = SkippedFile(path, reason)
            skippedFiles = updated
        } else {
            skippedFiles = current + SkippedFile(path, reason)
        }
    }

    fun clearSkippedFiles() {
        skippedFiles = emptyList()
    }

    // ── SSD 연결 (SAF) 및 스캔 ───────────────────────────────────────────

    /**
     * 저장된 SAF tree URI 로 SSD에 다시 연결한다.
     * 1) 저장된 인덱스 캐시가 있으면 SSD 마운트 여부와 상관없이 즉시 화면에 선표시한다.
     * 2) SSD 접근이 아직 안 되면 0.5초 간격으로 최대 10회(약 5초) 빠르게 마운트를 감지해
     *    연결되는 즉시 재생 가능 상태로 전환한다.
     */
    fun restoreSavedSSD(retryOnMountFailure: Boolean = true) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { saf.savedTreeUri() }
            if (uri == null) {
                statusMessage = "저장된 SSD 폴더가 없습니다. 최초 1회 폴더를 연결해 주세요."
                return@launch
            }
            val permitted = withContext(Dispatchers.IO) { saf.hasPersistedPermission(uri) }
            if (!permitted) {
                statusMessage = "저장된 SSD 접근 권한이 없습니다. '폴더 연결'로 다시 선택해 주세요."
                return@launch
            }

            // 1) 캐시 선표시: 마운트 여부와 상관없이 캐시 목록을 먼저 올린다.
            if (tracks.isEmpty()) {
                launch { showCachedLibraryFirst(uri) }
            }

            // 2) 0.5초 간격 빠른 마운트 감지 (최대 10회)
            val maxAttempts = if (retryOnMountFailure) FAST_MOUNT_ATTEMPTS else 1
            var attempt = 0
            while (attempt < maxAttempts) {
                val accessible = withContext(Dispatchers.IO) { saf.checkRootAccessible(uri) }
                if (accessible) {
                    mountRetryScheduled = false
                    mountRetryJob?.cancel()
                    if (connectedTreeUri != null && connectedTreeUri != uri) resetPlayerQueue()
                    connectAndScan(uri, forceRescan = false)
                    return@launch
                }
                attempt++
                if (attempt >= maxAttempts) break
                if (tracks.isEmpty()) {
                    statusMessage = "SSD 연결 감지 중... ($attempt/${maxAttempts - 1})"
                }
                delay(FAST_MOUNT_POLL_MS)
            }
            mountRetryScheduled = false
            val cachedSuffix = if (tracks.isNotEmpty()) " · 캐시 ${tracks.size}곡 표시 중" else ""
            statusMessage = "SSD가 연결되지 않았습니다. 연결 후 '재연결'을 눌러 주세요.$cachedSuffix"
        }
    }

    private data class PreparedCacheDisplay(
        val tracks: List<TrackItem>,
        val byFolder: Map<String, List<TrackItem>>,
        val tree: List<FolderNode>,
        val checkedIds: Set<String>
    )

    /** SSD 접근 없이 저장된 인덱스 캐시를 즉시 화면에 올린다. (tracks 가 비어 있을 때만) */
    private fun showCachedLibraryFirst(treeUri: Uri) {
        if (tracks.isNotEmpty()) return
        val scanGenAtStart = scanGeneration
        connectedTreeUri = treeUri
        statusMessage = "SSD 캐시 불러오는 중..."
        viewModelScope.launch {
            val cache = withContext(Dispatchers.IO) { saf.loadCacheForDisplay(treeUri) }
            if (cache == null || cache.tracks.isEmpty()) return@launch
            val prepared = withContext(Dispatchers.IO) {
                val restored = saf.restoreTracks(cache, treeUri)
                val byFolder = FolderTree.groupTracksByFolder(restored)
                val tree = FolderTree.buildFolderTree(byFolder)
                val checked = HashSet<String>()
                for (c in cache.tracks) {
                    if (!c.artist.isNullOrBlank() || c.artistChecked) checked.add(c.id)
                }
                PreparedCacheDisplay(restored, byFolder, tree, checked)
            }
            // 그 사이 실제 연결/스캔이 시작됐거나 이미 다른 라이브러리가 표시됐으면 건너뛴다.
            if (scanGeneration != scanGenAtStart || tracks.isNotEmpty()) return@launch
            val rootName = cache.rootName.ifBlank { "SSD" }
            connectedRootName = rootName
            connectedRootDocId = cache.rootDocId
            try {
                applyLibrary(prepared.tracks, prepared.byFolder, prepared.tree, cache, prepared.checkedIds, cache.skippedFiles)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                statusMessage = "캐시를 표시하지 못했습니다 · 다시 스캔해 주세요"
                return@launch
            }
            cacheAppliedTreeUri = treeUri.toString()
            var status = "$rootName 연결됨 · ${prepared.tracks.size}곡 (캐시)"
            if (cache.skippedFiles.isNotEmpty()) status += " · 불량 ${cache.skippedFiles.size}건 스킵"
            statusMessage = status
            isScanning = false
            scanProgress = ScanProgress(
                phase = ScanPhase.FINISHED,
                trackCount = prepared.tracks.size,
                folderCount = prepared.byFolder.keys.count { it != SSD_ROOT_FOLDER_PATH },
                skippedCount = cache.skippedFiles.size
            )
            startBackgroundTagIndexing()
            autoMergeLibraryFromSSD(treeUri)
        }
    }

    fun selectNewSSDFolder(treeUri: Uri) {
        viewModelScope.launch {
            val taken = withContext(Dispatchers.IO) { saf.takePersistablePermission(treeUri) }
            if (!taken) {
                statusMessage = "폴더 접근 권한을 저장하지 못했습니다. 다시 시도해 주세요."
                return@launch
            }
            saf.saveTreeUri(treeUri)
            mountRetryScheduled = false
            mountRetryJob?.cancel()
            if (connectedTreeUri != null && connectedTreeUri != treeUri) resetPlayerQueue()
            cacheAppliedTreeUri = null
            connectAndScan(treeUri, forceRescan = true, fullScan = true)
        }
    }

    fun reconnectSSD() {
        restoreSavedSSD(retryOnMountFailure = true)
    }

    /** 곡을 추가·삭제한 뒤 사용자가 직접 누르는 수동 재스캔.
     *  기존 캐시가 있으면 폴더별 수정 시각을 비교해 바뀐 폴더만 다시 읽는 증분 재스캔을 한다. */
    fun rescanSSD() {
        rescanSSD(fullScan = false)
    }

    /** 강제 전체 재스캔 (캐시 비교 없이 모든 파일을 다시 읽는다) */
    fun rescanSSD(fullScan: Boolean) {
        val uri = connectedTreeUri ?: saf.savedTreeUri()
        if (uri == null) {
            statusMessage = "먼저 SSD 폴더를 연결해 주세요."
            return
        }
        mountRetryScheduled = false
        mountRetryJob?.cancel()
        connectAndScan(uri, forceRescan = true, fullScan = fullScan)
    }

    private data class ConnectOutcome(
        val tracks: List<TrackItem>?,
        val byFolder: Map<String, List<TrackItem>>,
        val tree: List<FolderNode>,
        val cache: LibraryIndexCache?,
        val checkedIds: Set<String>,
        val cached: Boolean,
        val lrcCount: Int,
        val skipped: List<SkippedFile> = emptyList(),
        val incremental: Boolean = false,
        val rescannedFolders: Int = 0,
        val reusedFolders: Int = 0,
        val failed: Boolean = false,
        /** SSDAudio_index.json 에서 바로 복원했는지 (재귀 스캔 생략) */
        val indexLoaded: Boolean = false,
        /** 불러온 SSD 인덱스의 updatedAt (epoch ms, 알 수 없으면 0) */
        val indexUpdatedAtMs: Long = 0L
    )

    private fun connectAndScan(treeUri: Uri, forceRescan: Boolean, fullScan: Boolean = false) {
        // 캐시 선표시로 이미 같은 라이브러리를 보여 주고 있으면 다시 읽지 않고 연결 상태만 갱신한다.
        if (!forceRescan && cacheAppliedTreeUri == treeUri.toString() && tracks.isNotEmpty()) {
            val rootName = connectedRootName ?: "SSD"
            var status = "$rootName 연결됨 · ${tracks.size}곡 (캐시)"
            if (skippedFiles.isNotEmpty()) status += " · 불량 ${skippedFiles.size}건 스킵"
            statusMessage = status
            isScanning = false
            ssdReadOnly = false
            autoMergeLibraryFromSSD(treeUri)
            return
        }

        scanGeneration += 1
        val generation = scanGeneration
        val scanStartedAtMs = System.currentTimeMillis()
        connectedTreeUri = treeUri
        ssdReadOnly = false
        isScanning = true
        scanProgress = ScanProgress(phase = ScanPhase.CONNECTING, startedAtMs = scanStartedAtMs)

        viewModelScope.launch {
            val rootName = withContext(Dispatchers.IO) {
                runCatching { saf.rootName(treeUri) }.getOrDefault("SSD")
            }
            val rootDocId = withContext(Dispatchers.IO) {
                runCatching { saf.rootDocumentId(treeUri) }.getOrDefault("")
            }
            if (generation != scanGeneration) return@launch
            connectedRootName = rootName
            connectedRootDocId = rootDocId
            statusMessage = "$rootName 연결 중..."

            val outcome = try {
                withContext(Dispatchers.IO) {
                // 1) 캐시 우선 연결: 강제 재스캔이 아니고 유효한 캐시가 있으면 SSD I/O 없이 즉시 복원
                if (!forceRescan) {
                    val cache = saf.loadCache(treeUri, rootName)
                    if (cache != null && cache.tracks.isNotEmpty()) {
                        val restored = saf.restoreTracks(cache, treeUri)
                        val byFolder = FolderTree.groupTracksByFolder(restored)
                        val tree = FolderTree.buildFolderTree(byFolder)
                        val checked = HashSet<String>()
                        for (c in cache.tracks) {
                            if (!c.artist.isNullOrBlank() || c.artistChecked) checked.add(c.id)
                        }
                        return@withContext ConnectOutcome(
                            tracks = restored,
                            byFolder = byFolder,
                            tree = tree,
                            cache = cache,
                            checkedIds = checked,
                            cached = true,
                            lrcCount = restored.count { it.lrcUri != null },
                            skipped = cache.skippedFiles
                        )
                    }
                }

                // 1.5) SSD 공용 인덱스(SSDAudio_index.json) 우선: 로컬 캐시가 없고 SSD 루트에
                //      인덱스가 있으면 SAF 폴더를 재귀 탐색하지 않고 인덱스만 읽어 즉시 복원한다.
                //      문서 URI(docId)는 인덱스에 없으므로 재생 시점에 상대 경로로 찾아 캐싱한다.
                if (!forceRescan && !fullScan) {
                    val indexText = saf.readRootTextFile(treeUri, SsdIndexSync.FILE_NAME)
                    val ssdIndex = SsdIndexSync.decode(indexText)
                    if (ssdIndex != null && ssdIndex.tracks.isNotEmpty()) {
                        val cachedTracks = SsdIndexSync.cachedTracks(ssdIndex)
                        val restored = SsdIndexSync.toTrackItems(ssdIndex)
                        val indexUpdatedAtMs = (ssdIndex.updatedAt * 1000.0).toLong()
                        val cacheObj = LibraryIndexCache(
                            rootTreeUri = treeUri.toString(),
                            rootDocId = rootDocId,
                            rootName = rootName,
                            savedAt = if (indexUpdatedAtMs > 0) indexUpdatedAtMs else System.currentTimeMillis(),
                            tracks = cachedTracks,
                            skippedFiles = SsdIndexSync.skippedFiles(ssdIndex),
                            folderMtimes = SsdIndexSync.folderMtimesMs(ssdIndex)
                        )
                        saf.saveCache(cacheObj)
                        val byFolder = FolderTree.groupTracksByFolder(restored)
                        val tree = FolderTree.buildFolderTree(byFolder)
                        val checked = HashSet<String>()
                        for (t in restored) if (!t.artist.isNullOrBlank()) checked.add(t.id)
                        return@withContext ConnectOutcome(
                            tracks = restored,
                            byFolder = byFolder,
                            tree = tree,
                            cache = cacheObj,
                            checkedIds = checked,
                            cached = false,
                            lrcCount = restored.count { it.lrcRelPath != null },
                            skipped = cacheObj.skippedFiles,
                            indexLoaded = true,
                            indexUpdatedAtMs = indexUpdatedAtMs
                        )
                    }
                }

                // 2) 증분 재스캔: 재스캔 요청이고 기존 캐시가 있으면 수정 시각이 바뀐 폴더만 다시 읽는다.
                if (!fullScan) {
                    val previousCache = runCatching { saf.loadCache(treeUri, rootName) }.getOrNull()
                    if (previousCache != null && previousCache.tracks.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            if (generation == scanGeneration) {
                                statusMessage = "$rootName 변경된 폴더 확인 중..."
                                scanProgress = ScanProgress(
                                    phase = ScanPhase.CONNECTING,
                                    incremental = true,
                                    startedAtMs = scanStartedAtMs
                                )
                            }
                        }
                        val inc = saf.scanIncremental(
                            treeUri = treeUri,
                            audioExts = SafLibrary.DEFAULT_AUDIO_EXTS,
                            previousCache = previousCache,
                            isCancelled = { generation != scanGeneration },
                            progress = { tick ->
                                viewModelScope.launch(Dispatchers.Main) {
                                    if (generation == scanGeneration && isScanning) {
                                        statusMessage = "$rootName 재스캔 중... ${tick.trackCount}곡"
                                        scanProgress = ScanProgress(
                                            phase = ScanPhase.SCANNING,
                                            currentFolder = tick.currentFolder,
                                            trackCount = tick.trackCount,
                                            folderCount = tick.folderCount,
                                            skippedCount = tick.skippedCount,
                                            incremental = true,
                                            totalFolders = tick.totalFolders,
                                            startedAtMs = scanStartedAtMs
                                        )
                                    }
                                }
                            }
                        )
                        if (inc != null) {
                            val cacheObj = LibraryIndexCache(
                                rootTreeUri = treeUri.toString(),
                                rootDocId = rootDocId,
                                rootName = rootName,
                                savedAt = System.currentTimeMillis(),
                                tracks = inc.cachedTracks,
                                skippedFiles = inc.skipped,
                                folderMtimes = inc.folderMtimes
                            )
                            saf.saveCache(cacheObj)
                            val byFolder = FolderTree.groupTracksByFolder(inc.tracks)
                            val tree = FolderTree.buildFolderTree(byFolder)
                            val checked = HashSet<String>()
                            for (c in inc.cachedTracks) {
                                if (!c.artist.isNullOrBlank() || c.artistChecked) checked.add(c.id)
                            }
                            return@withContext ConnectOutcome(
                                tracks = inc.tracks,
                                byFolder = byFolder,
                                tree = tree,
                                cache = cacheObj,
                                checkedIds = checked,
                                cached = false,
                                lrcCount = inc.lrcCount,
                                skipped = inc.skipped,
                                incremental = true,
                                rescannedFolders = inc.rescannedFolders.size,
                                reusedFolders = inc.reusedFolders.size
                            )
                        }
                    }
                }

                // 3) 전체 스캔: 캐시가 없거나, 새 폴더를 골랐거나, 강제 전체 재스캔일 때
                withContext(Dispatchers.Main) {
                    if (generation == scanGeneration) {
                        statusMessage = "$rootName 스캔 중..."
                        scanProgress = ScanProgress(
                            phase = ScanPhase.SCANNING,
                            startedAtMs = scanStartedAtMs
                        )
                    }
                }
                val scanned = saf.scan(
                    treeUri = treeUri,
                    audioExts = SafLibrary.DEFAULT_AUDIO_EXTS,
                    isCancelled = { generation != scanGeneration },
                    progress = { tick ->
                        viewModelScope.launch(Dispatchers.Main) {
                            if (generation == scanGeneration && isScanning) {
                                statusMessage = "$rootName 스캔 중... ${tick.trackCount}곡"
                                scanProgress = ScanProgress(
                                    phase = ScanPhase.SCANNING,
                                    currentFolder = tick.currentFolder,
                                    trackCount = tick.trackCount,
                                    folderCount = tick.folderCount,
                                    skippedCount = tick.skippedCount,
                                    incremental = false,
                                    totalFolders = tick.totalFolders,
                                    startedAtMs = scanStartedAtMs
                                )
                            }
                        }
                    }
                )
                if (scanned == null) {
                    return@withContext if (generation != scanGeneration) {
                        ConnectOutcome(null, emptyMap(), emptyList(), null, emptySet(), cached = false, lrcCount = 0)
                    } else {
                        ConnectOutcome(null, emptyMap(), emptyList(), null, emptySet(), cached = false, lrcCount = 0, failed = true)
                    }
                }

                // 4) 다음 실행·증분 재스캔을 위한 로컬 인덱스 캐시 저장
                val cacheObj = LibraryIndexCache(
                    rootTreeUri = treeUri.toString(),
                    rootDocId = rootDocId,
                    rootName = rootName,
                    savedAt = System.currentTimeMillis(),
                    tracks = scanned.cachedTracks,
                    skippedFiles = scanned.skipped,
                    folderMtimes = scanned.folderMtimes
                )
                saf.saveCache(cacheObj)
                val byFolder = FolderTree.groupTracksByFolder(scanned.tracks)
                val tree = FolderTree.buildFolderTree(byFolder)
                val checked = HashSet<String>()
                for (t in scanned.tracks) if (!t.artist.isNullOrBlank()) checked.add(t.id)
                ConnectOutcome(
                    tracks = scanned.tracks,
                    byFolder = byFolder,
                    tree = tree,
                    cache = cacheObj,
                    checkedIds = checked,
                    cached = false,
                    lrcCount = scanned.lrcCount,
                    skipped = scanned.skipped
                )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // 스캔·캐시 저장 중 OOM·IO 오류가 나도 앱이 꺼지지 않고 실패 안내만 남긴다.
                ConnectOutcome(null, emptyMap(), emptyList(), null, emptySet(), cached = false, lrcCount = 0, failed = true)
            }

            if (generation != scanGeneration) return@launch
            isScanning = false
            val list = outcome.tracks
            if (outcome.failed || list == null) {
                if (outcome.failed) {
                    statusMessage = "$rootName 스캔 실패 · 폴더 접근을 확인해 주세요."
                    scanProgress = ScanProgress(phase = ScanPhase.FAILED, startedAtMs = scanStartedAtMs)
                }
                return@launch
            }
            // ── 스캔 완료 후처리: 어떤 예외·OOM 도 앱 종료로 이어지지 않게 전체를 감싼다 ──
            try {
                applyLibrary(list, outcome.byFolder, outcome.tree, outcome.cache, outcome.checkedIds, outcome.skipped)
                cacheAppliedTreeUri = treeUri.toString()
                val finalCount = tracks.size
                val finalSkipped = skippedFiles.size
                scanProgress = ScanProgress(
                    phase = ScanPhase.FINISHED,
                    trackCount = finalCount,
                    folderCount = outcome.byFolder.keys.count { it != SSD_ROOT_FOLDER_PATH },
                    skippedCount = finalSkipped,
                    incremental = outcome.incremental,
                    startedAtMs = scanStartedAtMs
                )
                statusMessage = when {
                    outcome.indexLoaded -> "$rootName SSD 인덱스(${finalCount}곡) 불러옴 — 스캔 생략"
                    outcome.cached -> "$rootName 연결됨 · ${finalCount}곡 (캐시)"
                    outcome.incremental -> "$rootName ${finalCount}곡 재스캔 완료 (재스캔 ${outcome.rescannedFolders}폴더 · 재사용 ${outcome.reusedFolders}폴더)"
                    else -> "$rootName ${finalCount}곡 스캔 완료 (LRC ${outcome.lrcCount}개)"
                }
                if (finalSkipped > 0) {
                    statusMessage = statusMessage + " · 불량 ${finalSkipped}건 스킵"
                }
                if (outcome.indexLoaded) {
                    lastIndexTrackCount = finalCount
                    if (outcome.indexUpdatedAtMs > 0) lastIndexSaveAt = outcome.indexUpdatedAtMs
                    ssdIndexMessage = "SSD 인덱스 ${finalCount}곡 불러옴 (스캔 생략)"
                } else if (!outcome.cached) {
                    // 전체/증분 스캔 완료: SSD 공용 인덱스도 백그라운드에서 갱신한다.
                    // (쓰기 권한 없음·읽기 전용 SSD 면 예외 없이 건너뜀)
                    outcome.cache?.let { cacheObj ->
                        scheduleIndexSaveToSSD(treeUri, cacheObj, finalCount, isAutomatic = true)
                    }
                }
                startBackgroundTagIndexing()
                autoMergeLibraryFromSSD(treeUri)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                statusMessage = "$rootName 스캔 완료 처리 중 오류 · 라이브러리는 그대로 유지됩니다"
                scanProgress = ScanProgress(
                    phase = ScanPhase.FAILED,
                    trackCount = tracks.size,
                    folderCount = 0,
                    skippedCount = skippedFiles.size,
                    startedAtMs = scanStartedAtMs
                )
            }
        }
    }

    /** 백그라운드(Dispatchers.Default)에서 만든 라이브러리 인덱스 묶음. 메인 스레드에서는 참조 교체만 한다. */
    private class PreparedLibrary(
        val tracks: List<TrackItem>,
        val byFolder: Map<String, List<TrackItem>>,
        val tree: List<FolderNode>,
        val tracksById: HashMap<String, TrackItem>,
        val trackIndexById: HashMap<String, Int>,
        val grouping: ArtistIndex.Grouping,
        val tagChecked: HashSet<String>,
        val skipped: List<SkippedFile>
    )

    /**
     * 스캔·캐시 복원 결과를 화면 상태로 반영한다.
     * 수십만 곡에서 HashMap 구축·가수 그룹핑(O(N))을 메인 스레드에서 하면 ANR·크래시가 나므로
     * 무거운 작업은 Dispatchers.Default 에서 끝내고 메인에서는 참조 교체와 Compose 상태 갱신만 한다.
     * 또한 LazyColumn key 충돌로 앱이 죽지 않도록 중복 id/경로를 여기서 제거한다.
     */
    private suspend fun applyLibrary(
        newTracks: List<TrackItem>,
        byFolder: Map<String, List<TrackItem>>,
        tree: List<FolderNode>,
        cache: LibraryIndexCache?,
        checkedIds: Set<String>,
        skipped: List<SkippedFile>
    ) {
        val prepared = withContext(Dispatchers.Default) {
            val uniqueTracks = LibrarySanitizer.uniqueTracks(newTracks)
            val uniqueSkipped = LibrarySanitizer.uniqueSkipped(skipped)
            val deduped = uniqueTracks.size != newTracks.size
            val finalByFolder = if (deduped) FolderTree.groupTracksByFolder(uniqueTracks) else byFolder
            val finalTree = if (deduped) FolderTree.buildFolderTree(finalByFolder) else tree
            val byId = HashMap<String, TrackItem>(uniqueTracks.size * 2)
            val indexById = HashMap<String, Int>(uniqueTracks.size * 2)
            for ((i, track) in uniqueTracks.withIndex()) {
                byId[track.id] = track
                indexById[track.id] = i
            }
            // 가수 인덱스 재구성 (O(N))
            val grouping = ArtistIndex.groupTracks(uniqueTracks)
            // 이미 가수가 있거나 태그 확인을 마친 곡은 다음 실행에서 다시 파일을 열지 않는다.
            val checked = HashSet<String>(checkedIds.size + uniqueTracks.size / 4 + 16)
            checked.addAll(checkedIds)
            for (t in uniqueTracks) if (!t.artist.isNullOrBlank()) checked.add(t.id)
            PreparedLibrary(uniqueTracks, finalByFolder, finalTree, byId, indexById, grouping, checked, uniqueSkipped)
        }

        // ── 메인 스레드: 참조 교체 + Compose 상태 갱신만 ──
        tracksByIdMap = prepared.tracksById
        trackIndexById = prepared.trackIndexById
        tracksById = prepared.tracksById
        tracksByFolder = prepared.byFolder
        folderTree = prepared.tree
        tracks = prepared.tracks
        currentCache = cache
        skippedFiles = prepared.skipped
        artistIdsByKey = prepared.grouping.idsByKey
        artistNameByKey = prepared.grouping.nameByKey
        artistSummariesCache = null
        artistVersion += 1
        tagCheckedIds = prepared.tagChecked
        libraryVersion += 1

        val currentId = currentTrack?.id ?: controller?.currentMediaItem?.mediaId
        if (currentId != null) {
            currentTrack = tracksByIdMap[currentId]
            currentTrack?.let { ensureLyricsLoaded(it) }
        }
    }

    // ── 백그라운드 아티스트 태그 인덱싱 ──────────────────────────────────

    /**
     * artist 가 비어 있는 곡만 골라 낮은 우선순위로 조금씩(배치 단위) 메타데이터 태그를 읽어
     * artist 를 채우고 주기적으로 인덱스 캐시에 저장한다. UI/재생을 막지 않도록
     * 파일 읽기는 IO, 상태 반영은 메인에서 배치 단위로만 수행한다.
     */
    private fun startBackgroundTagIndexing() {
        tagIndexGeneration += 1
        val generation = tagIndexGeneration
        tagIndexJob?.cancel()
        val snapshot = tracks
        val checkedSnapshot = HashSet(tagCheckedIds)
        // SSDAudio_index.json 에서 복원한 곡(uri 비어 있음)은 아직 DocumentFile URI 를 몰라서
        // 파일을 열 수 없으므로 재생으로 URI 가 찾아지기 전까지 태그 인덱싱을 건너뜁니다.
        if (snapshot.none { it.uri.isNotBlank() && it.artist.isNullOrBlank() && it.id !in checkedSnapshot }) return

        tagIndexJob = viewModelScope.launch {
            val candidates = withContext(Dispatchers.Default) {
                snapshot.filter { it.uri.isNotBlank() && it.artist.isNullOrBlank() && it.id !in checkedSnapshot }
            }
            if (generation != tagIndexGeneration) return@launch

            val batchIds = ArrayList<String>(TAG_BATCH_SIZE)
            val batchArtists = ArrayList<String?>(TAG_BATCH_SIZE)
            val batchFailed = ArrayList<Boolean>(TAG_BATCH_SIZE)
            var sinceSave = 0
            var lastSaveAt = System.currentTimeMillis()

            for (track in candidates) {
                if (generation != tagIndexGeneration || !isActive) break
                val result = withContext(Dispatchers.IO) { saf.readArtistTag(track.uri) }
                batchIds.add(track.id)
                batchArtists.add(result.artist?.trim()?.takeIf { it.isNotEmpty() })
                batchFailed.add(result.failed)
                if (batchIds.size >= TAG_BATCH_SIZE) {
                    applyArtistTagResults(generation, batchIds, batchArtists, batchFailed)
                    sinceSave += batchIds.size
                    batchIds.clear()
                    batchArtists.clear()
                    batchFailed.clear()
                    delay(TAG_BATCH_YIELD_MS)
                    val now = System.currentTimeMillis()
                    if (sinceSave >= TAG_SAVE_INTERVAL || now - lastSaveAt >= TAG_SAVE_MAX_MS) {
                        sinceSave = 0
                        lastSaveAt = now
                        persistCacheWithArtists(generation)
                    }
                }
            }
            if (batchIds.isNotEmpty()) {
                applyArtistTagResults(generation, batchIds, batchArtists, batchFailed)
            }
            persistCacheWithArtists(generation)
        }
    }

    private fun applyArtistTagResults(
        generation: Int,
        ids: List<String>,
        artists: List<String?>,
        failed: List<Boolean>
    ) {
        if (generation != tagIndexGeneration) return
        var changed = false
        var artistChanged = false
        var updated: ArrayList<TrackItem>? = null
        var newSkipped: ArrayList<SkippedFile>? = null
        for (i in ids.indices) {
            val id = ids[i]
            tagCheckedIds.add(id)
            if (failed[i]) {
                (newSkipped ?: ArrayList<SkippedFile>().also { newSkipped = it })
                    .add(SkippedFile(id, "메타데이터 손상"))
            }
            val artist = artists[i] ?: continue
            val idx = trackIndexById[id] ?: continue
            val list = updated ?: ArrayList(tracks).also { updated = it }   // 배치당 1회만 복사
            val old = list[idx]
            if (!old.artist.isNullOrBlank()) continue
            val newTrack = old.copy(artist = artist)
            list[idx] = newTrack
            tracksByIdMap[id] = newTrack
            val k = ArtistIndex.key(artist)
            if (!artistNameByKey.containsKey(k)) {
                artistNameByKey[k] = artist
                artistChanged = true
            }
            artistIdsByKey.getOrPut(k) { ArrayList() }.add(id)
            changed = true
        }
        if (changed) {
            updated?.let { tracks = it }
            val cur = currentTrack
            if (cur != null) {
                val updatedCur = tracksByIdMap[cur.id]
                if (updatedCur != null && updatedCur !== cur) currentTrack = updatedCur
            }
            if (artistChanged) {
                artistSummariesCache = null
                artistVersion += 1
            }
        }
        newSkipped?.forEach { recordSkipped(it.path, it.reason) }
    }

    /** 현재 가수 인덱스와 태그 확인 상태를 인덱스 캐시에 반영해 저장한다. (백그라운드 IO) */
    private fun persistCacheWithArtists(generation: Int) {
        if (generation != tagIndexGeneration) return
        val base = currentCache ?: return
        val snapshot = tracks
        val checkedSnapshot = HashSet(tagCheckedIds)
        val skippedSnapshot = skippedFiles
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val artistById = HashMap<String, String>(snapshot.size)
                for (t in snapshot) {
                    val a = t.artist
                    if (!a.isNullOrBlank()) artistById[t.id] = a
                }
                val updatedTracks = base.tracks.map { c ->
                    val a = artistById[c.id]
                    val checked = checkedSnapshot.contains(c.id)
                    when {
                        a != null && a != c.artist -> c.copy(artist = a, artistChecked = true)
                        checked && !c.artistChecked -> c.copy(artistChecked = true)
                        else -> c
                    }
                }
                val next = base.copy(
                    tracks = updatedTracks,
                    savedAt = System.currentTimeMillis(),
                    skippedFiles = skippedSnapshot
                )
                saf.saveCache(next)
                withContext(Dispatchers.Main) {
                    if (generation == tagIndexGeneration) currentCache = next
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // 백그라운드 캐시 저장 실패(OOM·IO)로 앱이 꺼지지 않게 조용히 넘긴다.
            }
        }
    }

    private fun resetPlayerQueue() {
        playRequestGeneration += 1
        playbackEntryGeneration += 1
        artworkJob?.cancel()
        controller?.stop()
        controller?.clearMediaItems()
        queue.playAll(emptyList())
        shuffle = false
        consecutivePlaybackFailures = 0
        currentTrack = null
        currentArtwork = null
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        activeLyricIndex = -1
        parsedLyrics.clear()
        lrcLinesByTrack = emptyMap()
        resetFadeVolume()
    }

    // ── 보관함 조회·변경 ─────────────────────────────────────────────────

    /** 가수 요약 목록 (이름순). 인덱스가 바뀔 때만 새로 만들고 이후엔 캐시를 돌려준다. */
    fun artistSummaries(): List<ArtistSummary> {
        artistSummariesCache?.let { return it }
        val list = artistNameByKey.entries
            .map { (key, name) -> ArtistSummary(name = name, trackCount = artistIdsByKey[key]?.size ?: 0) }
            .sortedWith { a, b -> FolderTree.naturalCompare(a.name, b.name) }
        artistSummariesCache = list
        return list
    }

    /** 해당 가수(대소문자 무시)의 전체 곡을 라이브러리 순서대로 돌려준다. */
    fun tracksForArtist(artistName: String): List<TrackItem> {
        val ids = artistIdsByKey[ArtistIndex.key(artistName)] ?: return emptyList()
        val out = ArrayList<TrackItem>(ids.size)
        for (id in ids) tracksByIdMap[id]?.let { out.add(it) }
        return out
    }

    fun favoriteTracks(): List<TrackItem> = tracks.filter { it.id in favorites }

    fun tracksForIds(ids: List<String>): List<TrackItem> {
        if (ids.size <= 1) return ids.mapNotNull { tracksById[it] }
        val seen = HashSet<String>(ids.size * 2)
        val out = ArrayList<TrackItem>(ids.size)
        for (id in ids) {
            if (seen.add(id)) tracksById[id]?.let { out.add(it) }
        }
        return out
    }

    fun toggleFavorite(trackId: String) {
        favorites = LibraryOps.toggleFavorite(favorites, trackId)
        saveLibrary(syncToSSD = true)
    }

    fun createPlaylist(name: String): Playlist? {
        val (updated, created) = LibraryOps.createPlaylist(playlists, name)
        if (created != null) {
            playlists = updated
            saveLibrary(syncToSSD = true)
        }
        return created
    }

    fun renamePlaylist(id: String, newName: String) {
        playlists = LibraryOps.renamePlaylist(playlists, id, newName)
        saveLibrary(syncToSSD = true)
    }

    fun deletePlaylist(id: String) {
        playlists = LibraryOps.deletePlaylist(playlists, id)
        saveLibrary(syncToSSD = true)
    }

    fun toggleTrackInPlaylist(trackId: String, playlistId: String) {
        playlists = LibraryOps.toggleTrack(playlists, trackId, playlistId)
        saveLibrary(syncToSSD = true)
    }

    fun removeTrackFromPlaylist(playlistId: String, index: Int) {
        playlists = LibraryOps.removeTrackAt(playlists, playlistId, index)
        saveLibrary(syncToSSD = true)
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        playlists = LibraryOps.moveTrack(playlists, playlistId, fromIndex, toIndex)
        saveLibrary(syncToSSD = true)
    }

    private fun loadSavedLibrary() {
        normalizeVolume = libraryPrefs.getBoolean(KEY_NORMALIZE_VOLUME, false)
        crossfadeSeconds = Crossfade.normalizeSeconds(libraryPrefs.getInt(KEY_CROSSFADE_SECONDS, 0))
        lastLibrarySyncAt = libraryPrefs.getLong(KEY_LAST_SYNC_AT, 0L)
        lastIndexSaveAt = libraryPrefs.getLong(KEY_LAST_INDEX_SAVE_AT, 0L)
        libraryUpdatedAtMs = libraryPrefs.getLong(KEY_LIBRARY_UPDATED_AT, 0L)
        PlaybackFxBridge.normalizeEnabled = normalizeVolume

        // v10: 하이파이 EQ · 블루투스 자동 이어 듣기 · 폴더 재생 기록 · 마지막 재생 위치
        eqEnabled = libraryPrefs.getBoolean(KEY_EQ_ENABLED, false)
        val savedPresetKey = libraryPrefs.getString(KEY_EQ_PRESET, EqPresets.FLAT.key) ?: EqPresets.FLAT.key
        eqPresetKey = EqPresets.byKey(savedPresetKey).key
        customEqBands = EqPresets.decodeBands(libraryPrefs.getString(KEY_EQ_CUSTOM_BANDS, null))
            ?: List(EqPresets.BAND_COUNT) { 0f }
        eqBands = if (eqPresetKey == EqPresets.CUSTOM_KEY) {
            customEqBands
        } else {
            EqPresets.byKey(eqPresetKey).bandsDb
        }
        bluetoothAutoResume = libraryPrefs.getBoolean(KEY_BLUETOOTH_AUTO_RESUME, true)
        folderPlayStats = FolderPlayHistory.decode(libraryPrefs.getString(KEY_FOLDER_PLAY_STATS, null))
        lastTrackId = libraryPrefs.getString(KEY_LAST_TRACK_ID, null)
        lastPositionMs = libraryPrefs.getLong(KEY_LAST_POSITION_MS, 0L)

        val data = IndexCacheCodec.decodeSaved(libraryPrefs.getString(KEY_LIBRARY, null))
        if (data != null) {
            favorites = data.favorites.toSet()
            playlists = data.playlists
            lrcOffsets = data.lrcOffsets
        }
    }

    /**
     * 로컬 보관함(즐겨찾기·플레이리스트·가사 오프셋)을 SharedPreferences 에 저장한다.
     * [syncToSSD] 가 true(즐겨찾기·플레이리스트 변경)이면 SSD 가 연결되어 있을 때
     * SSDAudio_library.json 도 백그라운드에서 갱신한다. (읽기 전용 SSD 는 조용히 건너뜀)
     */
    private fun saveLibrary(syncToSSD: Boolean = false) {
        val payload = SavedLibraryData(
            favorites = favorites.toList(),
            playlists = playlists,
            lrcOffsets = lrcOffsets
        )
        val editor = libraryPrefs.edit()
            .putString(KEY_LIBRARY, IndexCacheCodec.encodeSaved(payload))
        if (syncToSSD) {
            val now = System.currentTimeMillis()
            libraryUpdatedAtMs = now
            editor.putLong(KEY_LIBRARY_UPDATED_AT, now)
        }
        editor.apply()
        if (syncToSSD) scheduleLibraryAutoWriteToSSD()
    }

    // ── SSD 보관함 동기화 (SSDAudio_library.json) ──────────────────────────

    private fun currentSSDLibraryFile(updatedAtSeconds: Double): SSDLibraryFile = LibrarySync.makeFile(
        favorites = favorites,
        playlists = playlists,
        updatedAt = updatedAtSeconds
    )

    private fun writeLibraryToSSD(treeUri: Uri, file: SSDLibraryFile): Boolean =
        saf.writeRootTextFile(treeUri, LibrarySync.FILE_NAME, LibrarySync.encode(file))

    /** 플레이리스트·즐겨찾기 변경 후 SSD 가 연결되어 있으면 0.4초 디바운스로 자동 저장한다. */
    private fun scheduleLibraryAutoWriteToSSD() {
        val treeUri = connectedTreeUri ?: return
        if (ssdReadOnly) return
        autoSyncJob?.cancel()
        val file = currentSSDLibraryFile(libraryUpdatedAtMs / 1000.0)
        autoSyncJob = viewModelScope.launch {
            delay(400)
            val ok = withContext(Dispatchers.IO) { writeLibraryToSSD(treeUri, file) }
            if (connectedTreeUri != treeUri) return@launch
            if (ok) {
                val now = System.currentTimeMillis()
                lastLibrarySyncAt = now
                libraryPrefs.edit().putLong(KEY_LAST_SYNC_AT, now).apply()
                librarySyncMessage = "SSD에 자동 저장됨"
            } else {
                ssdReadOnly = true
                librarySyncMessage = "SSD가 읽기 전용이라 동기화를 건너뛰었습니다."
            }
        }
    }

    /** [SSD에 저장]: 현재 즐겨찾기·플레이리스트를 SSD 루트의 SSDAudio_library.json 에 쓴다. */
    fun saveLibraryToSSD() {
        val treeUri = connectedTreeUri
        if (treeUri == null) {
            librarySyncMessage = "SSD가 연결되어 있지 않습니다."
            return
        }
        val nowMs = System.currentTimeMillis()
        val file = currentSSDLibraryFile(nowMs / 1000.0)
        librarySyncMessage = "SSD에 저장 중..."
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { writeLibraryToSSD(treeUri, file) }
            if (ok) {
                ssdReadOnly = false
                libraryUpdatedAtMs = nowMs
                lastLibrarySyncAt = nowMs
                libraryPrefs.edit()
                    .putLong(KEY_LIBRARY_UPDATED_AT, nowMs)
                    .putLong(KEY_LAST_SYNC_AT, nowMs)
                    .apply()
                librarySyncMessage = "SSD에 저장 완료 (플레이리스트 ${playlists.size} · 즐겨찾기 ${favorites.size})"
            } else {
                ssdReadOnly = true
                librarySyncMessage = "SSD에 쓸 수 없어 저장을 건너뛰었습니다 (읽기 전용)."
            }
        }
    }

    /** [SSD에서 불러오기]: SSD 루트의 SSDAudio_library.json 을 읽어 로컬과 합집합 병합한다. */
    fun loadLibraryFromSSD() {
        val treeUri = connectedTreeUri
        if (treeUri == null) {
            librarySyncMessage = "SSD가 연결되어 있지 않습니다."
            return
        }
        librarySyncMessage = "SSD에서 불러오는 중..."
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                saf.readRootTextFile(treeUri, LibrarySync.FILE_NAME)
            }
            val remote = LibrarySync.decode(text)
            if (remote == null) {
                librarySyncMessage = if (text == null) {
                    "SSD에 SSDAudio_library.json 파일이 없습니다."
                } else {
                    "SSDAudio_library.json 형식을 읽을 수 없습니다."
                }
                return@launch
            }
            applyRemoteLibrary(treeUri, remote, writeBack = true, prefix = "SSD에서 불러왔습니다")
        }
    }

    // ── SSD 공용 라이브러리 인덱스 (SSDAudio_index.json) ────────────────────

    /**
     * 현재 전체 곡 목록을 SSD 루트의 SSDAudio_index.json 에 수동 저장한다.
     * (아이폰은 이 파일 하나만 읽어 폴더 스캔 없이 라이브러리를 바로 띄운다)
     */
    fun saveIndexToSSD() {
        val treeUri = connectedTreeUri
        if (treeUri == null) {
            ssdIndexMessage = "SSD가 연결되어 있지 않습니다."
            return
        }
        val base = currentCache
        if (tracks.isEmpty() || base == null) {
            ssdIndexMessage = "저장할 곡이 없습니다."
            return
        }
        val artistById = HashMap<String, String>(tracks.size)
        for (t in tracks) {
            val a = t.artist
            if (!a.isNullOrBlank()) artistById[t.id] = a
        }
        val merged = base.tracks.map { c ->
            val a = artistById[c.id]
            if (a != null && a != c.artist) c.copy(artist = a, artistChecked = true) else c
        }
        val cache = base.copy(tracks = merged, skippedFiles = skippedFiles)
        ssdIndexMessage = "SSD에 인덱스 저장 중..."
        scheduleIndexSaveToSSD(treeUri, cache, tracks.size, isAutomatic = false)
    }

    /**
     * SSD 공용 인덱스를 백그라운드에서 SSD 루트에 저장한다.
     * 읽기 전용 SSD·쓰기 권한 없음 등으로 쓸 수 없으면 예외 없이 건너뛰고 안내만 남긴다.
     */
    private fun scheduleIndexSaveToSSD(
        treeUri: Uri,
        cache: LibraryIndexCache,
        trackCount: Int,
        isAutomatic: Boolean
    ) {
        autoIndexSaveJob?.cancel()
        val cachedTracks = cache.tracks
        val skippedPaths = cache.skippedFiles.map { it.path }
        val mtimes = cache.folderMtimes
        autoIndexSaveJob = viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val ok = try {
                withContext(Dispatchers.IO) {
                    // 수십만 곡 JSON 을 문자열로 만들지 않고 SSD 루트 파일로 스트리밍 기록.
                    // 쓰기 권한 없음·USB 분리·OOM 도 모두 false 로 돌려 앱이 꺼지지 않게 한다.
                    saf.writeRootJsonFile(treeUri, SsdIndexSync.FILE_NAME) { writer ->
                        SsdIndexSync.writeIndex(
                            out = writer,
                            tracks = cachedTracks,
                            skippedPaths = skippedPaths,
                            folderMtimesMs = mtimes,
                            updatedAt = nowMs / 1000.0
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                false
            }
            if (connectedTreeUri != treeUri) return@launch
            if (ok) {
                lastIndexSaveAt = nowMs
                lastIndexTrackCount = trackCount
                libraryPrefs.edit().putLong(KEY_LAST_INDEX_SAVE_AT, nowMs).apply()
                ssdIndexMessage = if (isAutomatic) {
                    "SSD에 인덱스 ${trackCount}곡 자동 저장됨"
                } else {
                    "SSD에 인덱스 ${trackCount}곡 저장됨"
                }
            } else {
                ssdIndexMessage = "SSD에 쓸 수 없어 인덱스를 저장하지 못했습니다 (읽기 전용)."
            }
        }
    }

    /** SSD 연결/스캔 완료 후: SSD 파일이 로컬보다 최신이거나 로컬이 비어 있으면 자동 병합한다. */
    private fun autoMergeLibraryFromSSD(treeUri: Uri) {
        ssdReadOnly = false
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                saf.readRootTextFile(treeUri, LibrarySync.FILE_NAME)
            }
            val remote = LibrarySync.decode(text) ?: return@launch
            if (LibrarySync.isEmpty(remote)) return@launch
            if (connectedTreeUri != treeUri) return@launch
            val localIsEmpty = favorites.isEmpty() && playlists.isEmpty()
            val local = currentSSDLibraryFile(libraryUpdatedAtMs / 1000.0)
            if (LibrarySync.shouldLoadRemote(local, remote, localIsEmpty)) {
                applyRemoteLibrary(
                    treeUri,
                    remote,
                    writeBack = true,
                    prefix = "SSD 라이브러리를 자동 병합했습니다"
                )
            }
        }
    }

    private fun applyRemoteLibrary(
        treeUri: Uri,
        remote: SSDLibraryFile,
        writeBack: Boolean,
        prefix: String
    ) {
        val local = currentSSDLibraryFile(libraryUpdatedAtMs / 1000.0)
        val nowMs = System.currentTimeMillis()
        val merged = LibrarySync.merge(local, remote, nowMs / 1000.0)
        favorites = merged.favorites.toSet()
        playlists = LibrarySanitizer.uniquePlaylists(merged.playlists)
        libraryUpdatedAtMs = nowMs
        val payload = SavedLibraryData(
            favorites = favorites.toList(),
            playlists = playlists,
            lrcOffsets = lrcOffsets
        )
        libraryPrefs.edit()
            .putString(KEY_LIBRARY, IndexCacheCodec.encodeSaved(payload))
            .putLong(KEY_LIBRARY_UPDATED_AT, nowMs)
            .putLong(KEY_LAST_SYNC_AT, nowMs)
            .apply()
        lastLibrarySyncAt = nowMs
        librarySyncMessage = "$prefix (플레이리스트 ${playlists.size} · 즐겨찾기 ${favorites.size})"
        if (writeBack) {
            val outFile = currentSSDLibraryFile(nowMs / 1000.0)
            viewModelScope.launch {
                val ok = withContext(Dispatchers.IO) { writeLibraryToSSD(treeUri, outFile) }
                if (!ok) {
                    ssdReadOnly = true
                    librarySyncMessage = "$prefix · SSD가 읽기 전용이라 병합 결과는 기기에만 저장했습니다."
                }
            }
        }
    }

    // ── 재생 설정 (음량 평준화 · 크로스페이드) ──────────────────────────────

    fun updateNormalizeVolume(enabled: Boolean) {
        normalizeVolume = enabled
        libraryPrefs.edit().putBoolean(KEY_NORMALIZE_VOLUME, enabled).apply()
        PlaybackFxBridge.normalizeEnabled = enabled
        lastCrossfadeVolume = -1f
        updateCrossfadeVolume()
    }

    fun updateCrossfadeSeconds(seconds: Int) {
        val valid = Crossfade.normalizeSeconds(seconds)
        crossfadeSeconds = valid
        libraryPrefs.edit().putInt(KEY_CROSSFADE_SECONDS, valid).apply()
        fadeInTrackId = null
        fadeInStartMs = 0L
        lastCrossfadeVolume = -1f
        updateCrossfadeVolume()
    }

    // ── 하이파이 EQ (v10) ─────────────────────────────────────────────────

    /** 현재 적용 중인 EQ 프리셋 */
    val currentEqPreset: EqPreset get() = EqPresets.byKey(eqPresetKey)

    fun updateEqEnabled(enabled: Boolean) {
        eqEnabled = enabled
        libraryPrefs.edit().putBoolean(KEY_EQ_ENABLED, enabled).apply()
        PlaybackFxBridge.setEq(enabled, eqBands)
    }

    fun selectEqPreset(key: String) {
        val preset = EqPresets.byKey(key)
        eqPresetKey = preset.key
        eqBands = if (preset.key == EqPresets.CUSTOM_KEY) customEqBands else EqPresets.normalizeBands(preset.bandsDb)
        libraryPrefs.edit()
            .putString(KEY_EQ_PRESET, eqPresetKey)
            .apply()
        PlaybackFxBridge.setEq(eqEnabled, eqBands)
    }

    /** 밴드 슬라이더 조절: "사용자 커스텀" 프리셋으로 전환된다. */
    fun updateEqBand(index: Int, db: Float) {
        if (index !in 0 until EqPresets.BAND_COUNT) return
        val next = eqBands.toMutableList()
        next[index] = EqPresets.clampDb(db)
        eqBands = EqPresets.normalizeBands(next)
        customEqBands = eqBands
        eqPresetKey = EqPresets.CUSTOM_KEY
        libraryPrefs.edit()
            .putString(KEY_EQ_PRESET, eqPresetKey)
            .putString(KEY_EQ_CUSTOM_BANDS, EqPresets.encodeBands(customEqBands))
            .apply()
        PlaybackFxBridge.setEq(eqEnabled, eqBands)
    }

    fun resetCustomEq() {
        customEqBands = List(EqPresets.BAND_COUNT) { 0f }
        eqBands = customEqBands
        eqPresetKey = EqPresets.CUSTOM_KEY
        libraryPrefs.edit()
            .putString(KEY_EQ_PRESET, eqPresetKey)
            .putString(KEY_EQ_CUSTOM_BANDS, EqPresets.encodeBands(customEqBands))
            .apply()
        PlaybackFxBridge.setEq(eqEnabled, eqBands)
    }

    // ── 취침 타이머 (v10) ─────────────────────────────────────────────────

    val sleepTimerActive: Boolean get() = sleepTimerMode != null

    /** 숫자 버튼(15·30·45·60분) 타이머 시작 */
    fun startSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        val now = SystemClock.elapsedRealtime()
        sleepTimerEndAtMs = SleepTimer.endAtFor(minutes, now)
        sleepTimerMode = SleepTimerMode.MINUTES
        sleepTimerRemainingMs = minutes * 60_000L
        lastCrossfadeVolume = -1f
        updateCrossfadeVolume()
        statusMessage = "취침 타이머 ${minutes}분 시작"
    }

    /** 현재 곡이 끝나면 일시정지 (마지막 10초 페이드아웃) */
    fun startSleepTimerEndOfTrack() {
        sleepTimerMode = SleepTimerMode.END_OF_TRACK
        sleepTimerEndAtMs = 0L
        val c = controller
        val dur = if (c != null && c.duration > 0) c.duration else durationMs
        val pos = c?.currentPosition?.coerceAtLeast(0L) ?: positionMs.coerceAtLeast(0L)
        sleepTimerRemainingMs = if (dur > 0) (dur - pos).coerceAtLeast(0L) else 0L
        lastCrossfadeVolume = -1f
        updateCrossfadeVolume()
        statusMessage = "취침 타이머 · 현재 곡이 끝나면 일시정지"
    }

    fun cancelSleepTimer() {
        if (sleepTimerMode == null) return
        sleepTimerMode = null
        sleepTimerEndAtMs = 0L
        sleepTimerRemainingMs = 0L
        lastCrossfadeVolume = -1f
        if (controller?.isPlaying == true) updateCrossfadeVolume()
        statusMessage = "취침 타이머 해제"
    }

    private fun updateSleepTimerTick() {
        when (sleepTimerMode) {
            SleepTimerMode.MINUTES -> {
                val remaining = SleepTimer.remainingMs(sleepTimerEndAtMs, SystemClock.elapsedRealtime())
                if (remaining != sleepTimerRemainingMs) sleepTimerRemainingMs = remaining
                if (remaining <= 0L) finishSleepTimer()
            }
            SleepTimerMode.END_OF_TRACK -> {
                val c = controller
                if (c != null && c.isPlaying) {
                    val dur = if (c.duration > 0) c.duration else durationMs
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val remaining = if (dur > 0) (dur - pos).coerceAtLeast(0L) else 0L
                    if (remaining != sleepTimerRemainingMs) sleepTimerRemainingMs = remaining
                }
            }
            null -> {}
        }
    }

    /** 타이머 종료: 일시정지하고 원래(기본) 볼륨으로 복원한다. */
    private fun finishSleepTimer() {
        if (sleepTimerMode == null) return
        val wasEndOfTrack = sleepTimerMode == SleepTimerMode.END_OF_TRACK
        sleepTimerMode = null
        sleepTimerEndAtMs = 0L
        sleepTimerRemainingMs = 0L
        runCatching {
            val c = controller
            if (c != null) {
                if (c.isPlaying) c.pause()
                if (wasEndOfTrack && c.playbackState == Player.STATE_ENDED) c.seekTo(0L)
            }
        }
        resetFadeVolume()
        statusMessage = "취침 타이머 종료 · 재생을 일시정지했습니다"
    }

    // ── 블루투스 자동 이어 듣기 (v10) ────────────────────────────────────

    fun updateBluetoothAutoResume(enabled: Boolean) {
        bluetoothAutoResume = enabled
        libraryPrefs.edit().putBoolean(KEY_BLUETOOTH_AUTO_RESUME, enabled).apply()
        statusMessage = if (enabled) "블루투스 자동 이어 듣기 켜짐" else "블루투스 자동 이어 듣기 꺼짐"
    }

    // ── 안 들어본 폴더 랜덤 추천 ("오늘의 숨은 폴더", v10) ─────────────────

    private fun recordFolderPlayed(folderPath: String) {
        val key = FolderPlayHistory.topLevelFolderKey(folderPath) ?: return
        val next = FolderPlayHistory.record(folderPlayStats, key, System.currentTimeMillis())
        if (next == folderPlayStats) return
        folderPlayStats = next
        folderStatsVersion += 1
        libraryPrefs.edit()
            .putString(KEY_FOLDER_PLAY_STATS, FolderPlayHistory.encode(next))
            .apply()
    }

    /** 폴더 탭 대분류 중 안 들어본(없으면 가장 오래된) 폴더 하나를 추천한다. */
    fun recommendHiddenFolder(): FolderNode? {
        val roots = folderTree
        if (roots.isEmpty()) return null
        val pick = FolderPlayHistory.recommend(roots.map { it.path }, folderPlayStats)
            ?: return null
        return roots.firstOrNull { it.path == pick }
    }

    fun unplayedFolderCount(): Int = FolderPlayHistory.unplayedCount(
        folderTree.map { it.path },
        folderPlayStats
    )

    /** 폴더 경로의 곡 수(하위 포함) — 추천 버튼 안내에 사용 */
    fun trackCountInFolder(folderPath: String): Int =
        FolderTree.findNode(folderTree, folderPath)?.trackCount ?: 0

    private fun baseVolume(): Float = if (normalizeVolume) NORMALIZED_BASE_VOLUME else 1.0f

    /**
     * 현재 시각 기준 페이드 계수 (크로스페이드 × 블루투스 이어 듣기 페이드인 × 취침 타이머 페이드아웃).
     * 세 기능이 모두 꺼져 있으면 1.
     */
    private fun currentFadeFactor(): Float {
        var factor = 1f
        val cfMs = crossfadeSeconds * 1000L
        if (cfMs > 0L) {
            val fadeId = fadeInTrackId
            if (fadeId != null && fadeId == (queue.currentId ?: currentTrack?.id)) {
                val elapsed = SystemClock.elapsedRealtime() - fadeInStartMs
                factor = minOf(factor, Crossfade.fadeInFactor(elapsed, cfMs))
                if (Crossfade.fadeInFactor(elapsed, cfMs) >= 1f) {
                    fadeInTrackId = null
                    fadeInStartMs = 0L
                }
            }
            val c = controller
            if (c != null && c.isPlaying) {
                val dur = if (c.duration > 0) c.duration else durationMs
                val pos = c.currentPosition.coerceAtLeast(0L)
                val remaining = dur - pos
                // 아주 짧은 곡(크로스페이드 2배 이하)은 페이드아웃을 생략해 곡 전체가 묻히지 않게 한다.
                if (dur > cfMs * 2 && remaining in 1..cfMs) {
                    factor = minOf(factor, Crossfade.fadeOutFactor(remaining, cfMs))
                }
            }
        }
        // 블루투스 자동 이어 듣기: 0 볼륨에서 2.5초 페이드인
        val arId = autoResumeFadeId
        if (arId != null && arId == (queue.currentId ?: currentTrack?.id)) {
            val elapsed = SystemClock.elapsedRealtime() - autoResumeFadeStartMs
            val f = Crossfade.fadeInFactor(elapsed, AUTO_RESUME_FADE_MS)
            factor = minOf(factor, f)
            if (f >= 1f) {
                autoResumeFadeId = null
                autoResumeFadeStartMs = 0L
            }
        } else if (arId != null) {
            autoResumeFadeId = null
            autoResumeFadeStartMs = 0L
        }
        // 취침 타이머: 마지막 10초 동안 서서히 페이드아웃
        val sleepFactor = sleepFadeFactor()
        if (sleepFactor < 1f) factor = minOf(factor, sleepFactor)
        return factor
    }

    private fun sleepFadeFactor(): Float {
        val c = controller ?: return 1f
        return when (sleepTimerMode) {
            SleepTimerMode.MINUTES -> {
                if (!c.isPlaying) return 1f
                val remaining = SleepTimer.remainingMs(sleepTimerEndAtMs, SystemClock.elapsedRealtime())
                SleepTimer.fadeFactor(remaining)
            }
            SleepTimerMode.END_OF_TRACK -> {
                if (!c.isPlaying) return 1f
                val dur = if (c.duration > 0) c.duration else durationMs
                val pos = c.currentPosition.coerceAtLeast(0L)
                if (dur > 0) SleepTimer.fadeFactor((dur - pos).coerceAtLeast(0L)) else 1f
            }
            null -> 1f
        }
    }

    private fun updateCrossfadeVolume() {
        val vol = (baseVolume() * currentFadeFactor()).coerceIn(0f, 1f)
        if (lastCrossfadeVolume < 0f || kotlin.math.abs(vol - lastCrossfadeVolume) > 0.004f ||
            (vol >= 1f && lastCrossfadeVolume < 1f)
        ) {
            lastCrossfadeVolume = vol
            PlaybackFxBridge.setVolume(vol)
        }
    }

    /** 수동 다음/이전/새 재생: 페이드 없이 즉시 기본 볼륨으로 전환한다. */
    private fun resetFadeVolume() {
        fadeInTrackId = null
        fadeInStartMs = 0L
        autoResumeFadeId = null
        autoResumeFadeStartMs = 0L
        val vol = baseVolume()
        lastCrossfadeVolume = vol
        PlaybackFxBridge.setVolume(vol)
    }

    /** 자동으로 다음 곡이 시작될 때(곡 종료): 크로스페이드가 켜져 있으면 0 볼륨에서 페이드인한다. */
    private fun startFadeInForCurrentTrack() {
        val cfMs = crossfadeSeconds * 1000L
        if (cfMs > 0L) {
            fadeInTrackId = queue.currentId ?: currentTrack?.id
            fadeInStartMs = SystemClock.elapsedRealtime()
            lastCrossfadeVolume = 0f
            PlaybackFxBridge.setVolume(0f)
        } else {
            resetFadeVolume()
        }
    }

    // ── 재생 제어 ────────────────────────────────────────────────────────

    private fun toMediaItem(track: TrackItem, artworkBytes: ByteArray? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist ?: track.folderPath)
            .setAlbumTitle(track.folderPath)
        if (artworkBytes != null && artworkBytes.isNotEmpty()) {
            // 알림창·잠금화면·제어센터에 앨범 커버 표시 (MediaSession 이 이 메타데이터를 사용한다)
            metadata.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.parse(track.uri))
            .setMediaMetadata(metadata.build())
            .build()
    }

    /**
     * ExoPlayer 에는 **현재 곡 1개만** 넘긴다.
     * (수십만 곡을 setMediaItems 로 한꺼번에 넘기면 바인더 트랜잭션 과부하·OOM·ANR 이 발생한다.)
     * 다음 곡 전환은 곡 종료(STATE_ENDED)·수동 다음/이전·오류 스킵 때 직접 계산해 1곡씩 교체한다.
     * 앨범 커버(embeddedPicture)도 현재 곡 1곡만 Dispatchers.IO 에서 백그라운드로 추출하며,
     * 화면 썸네일과 알림창/잠금화면 artworkData 에 함께 반영한다.
     */
    private fun playCurrentQueueEntry(positionMs: Long = 0L) {
        val c = controller ?: return
        val id = queue.currentId ?: return
        val track = tracksByIdMap[id] ?: return
        playbackEntryGeneration += 1
        val entryGen = playbackEntryGeneration
        artworkJob?.cancel()
        currentArtwork = null
        artworkJob = viewModelScope.launch {
            // SSDAudio_index.json 에서 복원한 곡은 uri 가 비어 있다.
            // 재생 시점에 상대 경로로 DocumentFile URI 를 찾아(안전 폴백) 캐싱한 뒤 재생한다.
            val playable = withContext(Dispatchers.IO) { resolveTrackUriIfNeeded(track) }
            if (entryGen != playbackEntryGeneration) return@launch
            if (playable !== track) rememberResolvedTrack(playable)
            recordFolderPlayed(playable.folderPath)
            val artwork = withContext(Dispatchers.IO) { saf.readArtwork(playable.uri) }
            if (entryGen != playbackEntryGeneration) return@launch
            currentArtwork = artwork.bitmap?.asImageBitmap()
            val controllerNow = controller ?: return@launch
            // 반복(전체/한곡)은 PlaybackQueue 가 직접 처리하므로 ExoPlayer 자체 반복은 끈다.
            controllerNow.repeatMode = Player.REPEAT_MODE_OFF
            controllerNow.setMediaItems(
                listOf(toMediaItem(playable, artwork.bytes)),
                0,
                positionMs.coerceAtLeast(0L)
            )
            controllerNow.play()
        }
    }

    /**
     * SSDAudio_index.json 에서 복원한 곡(uri 비어 있음)의 재생 URI 를 상대 경로로 SAF 에서 찾는다.
     * 찾은 문서 ID 는 SafLibrary 가 캐싱하므로 같은 경로는 다시 트리를 탐색하지 않는다. (IO 스레드 호출)
     */
    private fun resolveTrackUriIfNeeded(track: TrackItem): TrackItem {
        if (track.uri.isNotBlank()) return track
        val treeUri = connectedTreeUri ?: return track
        val docId = saf.resolveDocumentId(treeUri, track.id) ?: return track
        val uri = saf.documentUriString(treeUri, docId)
        var lrcUri: String? = track.lrcUri
        if (lrcUri.isNullOrEmpty()) {
            val lrcRel = track.lrcRelPath
            if (!lrcRel.isNullOrEmpty()) {
                lrcUri = saf.resolveDocumentId(treeUri, lrcRel)?.let { saf.documentUriString(treeUri, it) }
            }
        }
        return track.copy(uri = uri, lrcUri = lrcUri ?: track.lrcUri)
    }

    /** 재생 시점에 찾아낸 URI 를 조회 맵과 현재 곡 상태에 반영한다. (메인 스레드) */
    private fun rememberResolvedTrack(resolved: TrackItem) {
        tracksByIdMap[resolved.id] = resolved
        val cur = currentTrack
        if (cur != null && cur.id == resolved.id) currentTrack = resolved
    }

    /** 주어진 목록을 순서대로 재생한다. (셔플 끔) */
    fun playAll(list: List<TrackItem>) {
        if (list.isEmpty()) return
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val gen = ++playRequestGeneration
        consecutivePlaybackFailures = 0
        viewModelScope.launch {
            // 수십만 곡이어도 UI 를 막지 않도록 id 목록 생성은 백그라운드에서 (참조 복사는 큐가 O(1)로 보관)
            val ids = withContext(Dispatchers.Default) {
                ArrayList<String>(list.size).also { out -> for (t in list) out.add(t.id) }
            }
            if (gen != playRequestGeneration) return@launch
            queue.playAll(ids)
            shuffle = false
            resetFadeVolume()
            playCurrentQueueEntry()
        }
    }

    /** 주어진 목록을 무작위 순서로 재생한다. (셔플 켬, 게으른 셔플로 O(1) 시작) */
    fun shufflePlay(list: List<TrackItem>) {
        if (list.isEmpty()) return
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val gen = ++playRequestGeneration
        consecutivePlaybackFailures = 0
        viewModelScope.launch {
            val ids = withContext(Dispatchers.Default) {
                ArrayList<String>(list.size).also { out -> for (t in list) out.add(t.id) }
            }
            if (gen != playRequestGeneration) return@launch
            val index = queue.shufflePlay(ids)
            if (index < 0) return@launch
            shuffle = true
            resetFadeVolume()
            playCurrentQueueEntry()
        }
    }

    /** 목록에서 특정 곡을 눌러 재생한다. 셔플 상태는 유지된다. */
    fun playTrack(track: TrackItem, customQueue: List<TrackItem>? = null) {
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val source = customQueue ?: listOf(track)
        val gen = ++playRequestGeneration
        consecutivePlaybackFailures = 0
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.Default) {
                val ids = ArrayList<String>(source.size).also { out -> for (t in source) out.add(t.id) }
                var idx = ids.indexOf(track.id)
                if (idx < 0) idx = 0
                Pair(ids, idx)
            }
            if (gen != playRequestGeneration) return@launch
            queue.playAtIndex(prepared.first, prepared.second)
            shuffle = queue.shuffle
            resetFadeVolume()
            playCurrentQueueEntry()
        }
    }

    fun togglePlayPause() {
        val c = controller
        if (c == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        if (c.mediaItemCount == 0) {
            if (queue.currentId != null) {
                resetFadeVolume()
                playCurrentQueueEntry(0L)
                return
            }
            val current = currentTrack
            if (current != null) {
                playTrack(current, tracks)
            } else if (tracks.isNotEmpty()) {
                if (shuffle) shufflePlay(tracks) else playAll(tracks)
            }
            return
        }
        if (c.isPlaying) {
            saveLastPlayedNow()
            resetFadeVolume()
            c.pause()
        } else {
            c.play()
        }
    }

    fun playNext() {
        if (controller == null) return
        if (queue.currentId == null) return
        val next = queue.nextIndex(autoEnded = false)
        if (next < 0) return
        consecutivePlaybackFailures = 0
        queue.syncIndex(next)
        resetFadeVolume()
        playCurrentQueueEntry()
    }

    fun playPrevious() {
        val c = controller ?: return
        if (queue.currentId == null) return
        val prev = queue.previousIndex(c.currentPosition.coerceAtLeast(0L))
        if (prev < 0) return
        consecutivePlaybackFailures = 0
        queue.syncIndex(prev)
        resetFadeVolume()
        playCurrentQueueEntry()
    }

    fun seekTo(targetMs: Long) {
        val c = controller ?: return
        val dur = c.duration.takeIf { it > 0 } ?: durationMs
        val clamped = if (dur > 0) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        c.seekTo(clamped)
        positionMs = clamped
        updateActiveLyric()
        updateCrossfadeVolume()
    }

    fun toggleShuffle() {
        // 게으른 셔플 O(1): 현재 곡 1개 재생 중인 플레이어는 건드리지 않고 큐 순서만 바꾼다.
        queue.toggleShuffle()
        shuffle = queue.shuffle
    }

    fun cycleRepeat() {
        val mode = queue.cycleRepeat()
        repeatMode = mode
        controller?.repeatMode = Player.REPEAT_MODE_OFF
    }

    /** 곡이 끝났을 때(자동 전환): 한 곡 반복/전체 반복/정지 정책을 큐에서 직접 처리한다. */
    private fun onTrackEnded() {
        if (queue.currentId == null) return
        // 취침 타이머 "현재 곡 끝" 모드: 다음 곡으로 넘기지 않고 일시정지
        if (sleepTimerMode == SleepTimerMode.END_OF_TRACK) {
            finishSleepTimer()
            return
        }
        if (queue.repeatMode == RepeatMode.ONE) {
            startFadeInForCurrentTrack()
            playCurrentQueueEntry(0L)
            return
        }
        val next = queue.nextIndex(autoEnded = true)
        if (next < 0) return
        queue.syncIndex(next)
        startFadeInForCurrentTrack()
        playCurrentQueueEntry(0L)
    }

    /**
     * 재생 실패한 곡을 건너뛰고 다음 곡을 시도한다.
     * 모든 곡이 불량이면 무한 루프에 빠지지 않도록 연속 실패 상한에서 멈춘다.
     */
    private fun handlePlaybackFailure() {
        consecutivePlaybackFailures += 1
        if (consecutivePlaybackFailures >= MAX_CONSECUTIVE_PLAYBACK_FAILURES || queue.size <= 1) {
            consecutivePlaybackFailures = 0
            isPlaying = false
            statusMessage = "재생 실패 · 불량 파일 ${skippedFiles.size}건"
            return
        }
        val next = queue.nextIndex(autoEnded = false)
        if (next < 0) {
            consecutivePlaybackFailures = 0
            isPlaying = false
            return
        }
        queue.syncIndex(next)
        resetFadeVolume()
        playCurrentQueueEntry(0L)
    }

    override fun onCleared() {
        saveLastPlayedNow()
        runCatching { bluetoothMonitor?.stop() }
        bluetoothMonitor = null
        if (LibraryBridge.provider != null) LibraryBridge.provider = null
        if (PlaybackFxBridge.onEqStatus === eqStatusHandler) PlaybackFxBridge.onEqStatus = null
        mountRetryJob?.cancel()
        tagIndexJob?.cancel()
        artworkJob?.cancel()
        autoSyncJob?.cancel()
        autoIndexSaveJob?.cancel()
        if (PlaybackCommandBridge.onNext === nextBridgeHandler) PlaybackCommandBridge.onNext = null
        if (PlaybackCommandBridge.onPrevious === previousBridgeHandler) PlaybackCommandBridge.onPrevious = null
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        super.onCleared()
    }

    companion object {
        private const val KEY_LIBRARY = "ssd_audio_saved_library_v1"
        private const val KEY_NORMALIZE_VOLUME = "ssd_audio_normalize_volume_v1"
        private const val KEY_CROSSFADE_SECONDS = "ssd_audio_crossfade_seconds_v1"
        private const val KEY_LAST_SYNC_AT = "ssd_audio_last_sync_v1"
        private const val KEY_LIBRARY_UPDATED_AT = "ssd_audio_library_updated_v1"
        private const val KEY_LAST_INDEX_SAVE_AT = "ssd_audio_last_index_save_v1"
        // v10
        private const val KEY_EQ_ENABLED = "ssd_audio_eq_enabled_v1"
        private const val KEY_EQ_PRESET = "ssd_audio_eq_preset_v1"
        private const val KEY_EQ_CUSTOM_BANDS = "ssd_audio_eq_custom_bands_v1"
        private const val KEY_BLUETOOTH_AUTO_RESUME = "ssd_audio_bluetooth_auto_resume_v1"
        private const val KEY_FOLDER_PLAY_STATS = "ssd_audio_folder_play_stats_v1"
        private const val KEY_LAST_TRACK_ID = "ssd_audio_last_track_id_v1"
        private const val KEY_LAST_POSITION_MS = "ssd_audio_last_position_ms_v1"
        private const val LAST_POSITION_SAVE_INTERVAL_MS = 2_000L
        private const val AUTO_RESUME_FADE_MS = 2_500L
        private const val NORMALIZED_BASE_VOLUME = 0.90f
        private const val MSG_PLAYER_CONNECTING = "플레이어 연결 중입니다. 잠시 후 다시 시도해 주세요."
        private const val TAG_BATCH_SIZE = 20
        private const val TAG_BATCH_YIELD_MS = 12L
        private const val TAG_SAVE_INTERVAL = 5_000
        private const val TAG_SAVE_MAX_MS = 120_000L
        private const val MAX_CONSECUTIVE_PLAYBACK_FAILURES = 8
        private const val FAST_MOUNT_ATTEMPTS = 10
        private const val FAST_MOUNT_POLL_MS = 500L
    }
}
