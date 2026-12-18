package com.ssdaudio.android.player

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.ssdaudio.android.core.CachedTrack
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.FolderTree
import com.ssdaudio.android.core.IndexCacheCodec
import com.ssdaudio.android.core.LibraryIndexCache
import com.ssdaudio.android.core.LibraryOps
import com.ssdaudio.android.core.LrcLine
import com.ssdaudio.android.core.LrcParser
import com.ssdaudio.android.core.PlaybackQueue
import com.ssdaudio.android.core.Playlist
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.SavedLibraryData
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.data.SafLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 앱 전체 상태(라이브러리·연결·재생·보관함)를 보유하는 ViewModel.
 * - SAF 폴더 연결/캐시 우선 복원/수동 재스캔
 * - Media3 MediaController 로 PlaybackService(ExoPlayer) 제어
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
    var connectedRootName by mutableStateOf<String?>(null)
        private set
    var statusMessage by mutableStateOf("최초 1회 SSD 음악 폴더를 선택해 주세요.")
        private set
    var isScanning by mutableStateOf(false)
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

    // ── 보관함 상태 ──────────────────────────────────────────────────────
    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    var lrcOffsets by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var lrcLinesByTrack by mutableStateOf<Map<String, List<LrcLine>>>(emptyMap())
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

    init {
        loadSavedLibrary()
        startPositionTicker()
        connectController()
        restoreSavedSSD(retryOnMountFailure = true)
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
                    if (c.duration > 0) durationMs = c.duration
                    positionMs = c.currentPosition.coerceAtLeast(0L)
                }
                Player.STATE_ENDED -> {
                    isPlaying = false
                    if (c.duration > 0) positionMs = c.duration
                    updateActiveLyric()
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller
            if (c != null) {
                queue.syncIndex(c.currentMediaItemIndex)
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
        val ids = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).mediaId }
        if (ids.isNotEmpty() && queue.orderIds != ids) {
            queue.restoreOrder(ids, c.currentMediaItemIndex)
        }
        shuffle = queue.shuffle
        val id = c.currentMediaItem?.mediaId
        currentTrack = id?.let { tracksById[it] }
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
                }
            }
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
        if (lrcUri == null) {
            parsedLyrics[track.id] = emptyList()
            lrcLinesByTrack = lrcLinesByTrack + (track.id to emptyList())
            return
        }
        viewModelScope.launch {
            val lines = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver
                        .openInputStream(Uri.parse(lrcUri))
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

    // ── SSD 연결 (SAF) 및 스캔 ───────────────────────────────────────────

    /**
     * 저장된 SAF tree URI 로 SSD에 다시 연결한다.
     * 마운트가 조금 늦어 루트 접근에 실패하면 2초 뒤 1회만 자동 재시도한다.
     * 캐시가 있으면 SSD를 다시 읽지 않고(자동 전체 스캔 없이) 캐시만으로 목록을 복원한다.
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
            val accessible = withContext(Dispatchers.IO) { saf.checkRootAccessible(uri) }
            if (!accessible) {
                if (retryOnMountFailure && !mountRetryScheduled) {
                    mountRetryScheduled = true
                    statusMessage = "SSD 연결 대기 중입니다. 2초 뒤 자동으로 다시 시도합니다."
                    mountRetryJob?.cancel()
                    mountRetryJob = viewModelScope.launch {
                        delay(2_000)
                        if (mountRetryScheduled) {
                            mountRetryScheduled = false
                            restoreSavedSSD(retryOnMountFailure = false)
                        }
                    }
                } else {
                    statusMessage = "SSD가 연결되지 않았습니다. 연결 후 '재연결'을 눌러 주세요."
                }
                return@launch
            }
            mountRetryScheduled = false
            mountRetryJob?.cancel()
            if (connectedTreeUri != null && connectedTreeUri != uri) resetPlayerQueue()
            connectAndScan(uri, forceRescan = false)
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
            connectAndScan(treeUri, forceRescan = true)
        }
    }

    fun reconnectSSD() {
        restoreSavedSSD(retryOnMountFailure = true)
    }

    /** 곡을 추가·삭제한 뒤 사용자가 직접 누르는 수동 재스캔 (캐시 무시하고 전체 스캔) */
    fun rescanSSD() {
        val uri = connectedTreeUri ?: saf.savedTreeUri()
        if (uri == null) {
            statusMessage = "먼저 SSD 폴더를 연결해 주세요."
            return
        }
        mountRetryScheduled = false
        mountRetryJob?.cancel()
        connectAndScan(uri, forceRescan = true)
    }

    private data class ConnectOutcome(
        val tracks: List<TrackItem>?,
        val byFolder: Map<String, List<TrackItem>>,
        val tree: List<FolderNode>,
        val cached: Boolean,
        val lrcCount: Int,
        val failed: Boolean = false
    )

    private fun connectAndScan(treeUri: Uri, forceRescan: Boolean) {
        scanGeneration += 1
        val generation = scanGeneration
        connectedTreeUri = treeUri
        isScanning = true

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

            val outcome = withContext(Dispatchers.IO) {
                // 1) 캐시 우선 연결: 강제 재스캔이 아니고 유효한 캐시가 있으면 SSD I/O 없이 즉시 복원
                if (!forceRescan) {
                    val cache = saf.loadCache(treeUri, rootName)
                    if (cache != null && cache.tracks.isNotEmpty()) {
                        val restored = saf.restoreTracks(cache, treeUri)
                        val byFolder = FolderTree.groupTracksByFolder(restored)
                        val tree = FolderTree.buildFolderTree(byFolder)
                        return@withContext ConnectOutcome(
                            tracks = restored,
                            byFolder = byFolder,
                            tree = tree,
                            cached = true,
                            lrcCount = restored.count { it.lrcUri != null }
                        )
                    }
                }

                // 2) 전체 스캔: 캐시가 없거나, 새 폴더를 골랐거나, 사용자가 재스캔을 눌렀을 때만
                withContext(Dispatchers.Main) {
                    if (generation == scanGeneration) statusMessage = "$rootName 스캔 중..."
                }
                val scanned = saf.scan(
                    treeUri = treeUri,
                    audioExts = SafLibrary.DEFAULT_AUDIO_EXTS,
                    isCancelled = { generation != scanGeneration },
                    progress = { count ->
                        viewModelScope.launch(Dispatchers.Main) {
                            if (generation == scanGeneration && isScanning) {
                                statusMessage = "$rootName 스캔 중... ${count}곡 발견"
                            }
                        }
                    }
                )
                if (scanned == null) {
                    return@withContext if (generation != scanGeneration) {
                        ConnectOutcome(null, emptyMap(), emptyList(), cached = false, lrcCount = 0)
                    } else {
                        ConnectOutcome(null, emptyMap(), emptyList(), cached = false, lrcCount = 0, failed = true)
                    }
                }

                // 3) 다음 실행을 위한 로컬 인덱스 캐시 저장
                saf.saveCache(
                    LibraryIndexCache(
                        rootTreeUri = treeUri.toString(),
                        rootDocId = rootDocId,
                        rootName = rootName,
                        savedAt = System.currentTimeMillis(),
                        tracks = scanned.cachedTracks
                    )
                )
                val byFolder = FolderTree.groupTracksByFolder(scanned.tracks)
                val tree = FolderTree.buildFolderTree(byFolder)
                ConnectOutcome(
                    tracks = scanned.tracks,
                    byFolder = byFolder,
                    tree = tree,
                    cached = false,
                    lrcCount = scanned.lrcCount
                )
            }

            if (generation != scanGeneration) return@launch
            isScanning = false
            val list = outcome.tracks
            if (outcome.failed || list == null) {
                if (outcome.failed) statusMessage = "$rootName 스캔 실패 · 폴더 접근을 확인해 주세요."
                return@launch
            }
            applyLibrary(list, outcome.byFolder, outcome.tree)
            statusMessage = if (outcome.cached) {
                "$rootName 연결됨 · ${list.size}곡 (캐시)"
            } else {
                "$rootName ${list.size}곡 스캔 완료 (LRC ${outcome.lrcCount}개)"
            }
        }
    }

    private fun applyLibrary(
        newTracks: List<TrackItem>,
        byFolder: Map<String, List<TrackItem>>,
        tree: List<FolderNode>
    ) {
        val index = HashMap<String, TrackItem>(newTracks.size)
        for (track in newTracks) index[track.id] = track
        tracksById = index
        tracksByFolder = byFolder
        folderTree = tree
        tracks = newTracks
        libraryVersion += 1

        val currentId = currentTrack?.id ?: controller?.currentMediaItem?.mediaId
        if (currentId != null) {
            currentTrack = index[currentId]
            currentTrack?.let { ensureLyricsLoaded(it) }
        }
    }

    private fun resetPlayerQueue() {
        playRequestGeneration += 1
        controller?.stop()
        controller?.clearMediaItems()
        queue.playAll(emptyList())
        shuffle = false
        currentTrack = null
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        activeLyricIndex = -1
        parsedLyrics.clear()
        lrcLinesByTrack = emptyMap()
    }

    // ── 보관함 조회·변경 ─────────────────────────────────────────────────

    fun favoriteTracks(): List<TrackItem> = tracks.filter { it.id in favorites }

    fun tracksForIds(ids: List<String>): List<TrackItem> = ids.mapNotNull { tracksById[it] }

    fun toggleFavorite(trackId: String) {
        favorites = LibraryOps.toggleFavorite(favorites, trackId)
        saveLibrary()
    }

    fun createPlaylist(name: String): Playlist? {
        val (updated, created) = LibraryOps.createPlaylist(playlists, name)
        if (created != null) {
            playlists = updated
            saveLibrary()
        }
        return created
    }

    fun renamePlaylist(id: String, newName: String) {
        playlists = LibraryOps.renamePlaylist(playlists, id, newName)
        saveLibrary()
    }

    fun deletePlaylist(id: String) {
        playlists = LibraryOps.deletePlaylist(playlists, id)
        saveLibrary()
    }

    fun toggleTrackInPlaylist(trackId: String, playlistId: String) {
        playlists = LibraryOps.toggleTrack(playlists, trackId, playlistId)
        saveLibrary()
    }

    fun removeTrackFromPlaylist(playlistId: String, index: Int) {
        playlists = LibraryOps.removeTrackAt(playlists, playlistId, index)
        saveLibrary()
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        playlists = LibraryOps.moveTrack(playlists, playlistId, fromIndex, toIndex)
        saveLibrary()
    }

    private fun loadSavedLibrary() {
        val data = IndexCacheCodec.decodeSaved(libraryPrefs.getString(KEY_LIBRARY, null)) ?: return
        favorites = data.favorites.toSet()
        playlists = data.playlists
        lrcOffsets = data.lrcOffsets
    }

    private fun saveLibrary() {
        val payload = SavedLibraryData(
            favorites = favorites.toList(),
            playlists = playlists,
            lrcOffsets = lrcOffsets
        )
        libraryPrefs.edit().putString(KEY_LIBRARY, IndexCacheCodec.encodeSaved(payload)).apply()
    }

    // ── 재생 제어 ────────────────────────────────────────────────────────

    private fun toMediaItem(track: TrackItem): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.parse(track.uri))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.folderPath)
                    .setAlbumTitle(track.folderPath)
                    .build()
            )
            .build()

    private fun repeatModeFor(mode: RepeatMode): Int = when (mode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    /** 큐 순서대로 MediaItem 목록을 만들어 플레이어에 적용한다. (대용량 목록 생성을 백그라운드로 분리) */
    private fun applyOrderToPlayer(
        orderIds: List<String>,
        startIndex: Int,
        startPositionMs: Long,
        shouldPlay: Boolean,
        shuffleState: Boolean,
        repeat: RepeatMode,
        snapshotById: Map<String, TrackItem> = tracksById
    ) {
        val c = controller ?: return
        val gen = ++playRequestGeneration
        shuffle = shuffleState
        viewModelScope.launch {
            val items = withContext(Dispatchers.Default) {
                orderIds.mapNotNull { id -> snapshotById[id]?.let { toMediaItem(it) } }
            }
            if (gen != playRequestGeneration) return@launch
            if (items.isEmpty()) return@launch
            c.repeatMode = repeatModeFor(repeat)
            c.setMediaItems(
                items,
                startIndex.coerceIn(0, items.lastIndex),
                startPositionMs.coerceAtLeast(0L)
            )
            if (shouldPlay) c.play() else c.playWhenReady = false
        }
    }

    /** 주어진 목록을 순서대로 재생한다. (셔플 끔) */
    fun playAll(list: List<TrackItem>) {
        if (list.isEmpty()) return
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val ids = list.map { it.id }
        val index = queue.playAll(ids)
        applyOrderToPlayer(
            orderIds = queue.orderIds,
            startIndex = index,
            startPositionMs = 0L,
            shouldPlay = true,
            shuffleState = false,
            repeat = queue.repeatMode
        )
    }

    /** 주어진 목록을 무작위 순서로 재생한다. (셔플 켬) */
    fun shufflePlay(list: List<TrackItem>) {
        if (list.isEmpty()) return
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val ids = list.map { it.id }
        val index = queue.shufflePlay(ids)
        if (index < 0) return
        applyOrderToPlayer(
            orderIds = queue.orderIds,
            startIndex = index,
            startPositionMs = 0L,
            shouldPlay = true,
            shuffleState = true,
            repeat = queue.repeatMode
        )
    }

    /** 목록에서 특정 곡을 눌러 재생한다. 셔플 상태는 유지된다. */
    fun playTrack(track: TrackItem, customQueue: List<TrackItem>? = null) {
        if (controller == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        val ids = (customQueue ?: listOf(track)).map { it.id }
        val index = queue.playAt(ids, track.id)
        applyOrderToPlayer(
            orderIds = queue.orderIds,
            startIndex = index,
            startPositionMs = 0L,
            shouldPlay = true,
            shuffleState = queue.shuffle,
            repeat = queue.repeatMode
        )
    }

    fun togglePlayPause() {
        val c = controller
        if (c == null) {
            statusMessage = MSG_PLAYER_CONNECTING
            return
        }
        if (c.mediaItemCount == 0) {
            val current = currentTrack
            if (current != null) {
                playTrack(current, tracks)
            } else if (tracks.isNotEmpty()) {
                if (shuffle) shufflePlay(tracks) else playAll(tracks)
            }
            return
        }
        if (c.isPlaying) c.pause() else c.play()
    }

    fun playNext() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val next = queue.nextIndex(autoEnded = false)
        if (next < 0) return
        c.seekTo(next.coerceIn(0, c.mediaItemCount - 1), 0L)
        c.play()
    }

    fun playPrevious() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val prev = queue.previousIndex(c.currentPosition)
        if (prev < 0) return
        c.seekTo(prev.coerceIn(0, c.mediaItemCount - 1), 0L)
        c.play()
    }

    fun seekTo(targetMs: Long) {
        val c = controller ?: return
        val dur = c.duration.takeIf { it > 0 } ?: durationMs
        val clamped = if (dur > 0) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        c.seekTo(clamped)
        positionMs = clamped
        updateActiveLyric()
    }

    fun toggleShuffle() {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            queue.toggleShuffle()
            shuffle = queue.shuffle
            return
        }
        val wasPlaying = c.isPlaying
        val pos = c.currentPosition.coerceAtLeast(0L)
        val newIndex = queue.toggleShuffle()
        applyOrderToPlayer(
            orderIds = queue.orderIds,
            startIndex = newIndex.coerceAtLeast(0),
            startPositionMs = pos,
            shouldPlay = wasPlaying,
            shuffleState = queue.shuffle,
            repeat = queue.repeatMode
        )
    }

    fun cycleRepeat() {
        val mode = queue.cycleRepeat()
        repeatMode = mode
        controller?.repeatMode = repeatModeFor(mode)
    }

    override fun onCleared() {
        mountRetryJob?.cancel()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        super.onCleared()
    }

    companion object {
        private const val KEY_LIBRARY = "ssd_audio_saved_library_v1"
        private const val MSG_PLAYER_CONNECTING = "플레이어 연결 중입니다. 잠시 후 다시 시도해 주세요."
    }
}
