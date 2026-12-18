package com.ssdaudio.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.Playlist
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel

@Composable
fun LibraryTab(vm: PlayerViewModel, onAddToPlaylist: (TrackItem) -> Unit) {
    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }

    val playlist = selectedPlaylistId?.let { id -> vm.playlists.firstOrNull { it.id == id } }

    if (selectedPlaylistId != null && playlist == null) {
        LaunchedEffect(selectedPlaylistId, vm.playlists) {
            selectedPlaylistId = null
        }
        return
    }

    if (playlist != null) {
        PlaylistDetailScreen(
            vm = vm,
            playlist = playlist,
            onBack = { selectedPlaylistId = null },
            onAddToPlaylist = onAddToPlaylist
        )
    } else {
        LibraryOverview(
            vm = vm,
            onOpenPlaylist = { selectedPlaylistId = it.id },
            onAddToPlaylist = onAddToPlaylist
        )
    }
}

@Composable
private fun LibraryOverview(
    vm: PlayerViewModel,
    onOpenPlaylist: (Playlist) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    var showNewDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<Playlist?>(null) }
    var showCleanup by remember { mutableStateOf(false) }

    val favoriteTracks = remember(vm.favorites, vm.libraryVersion) { vm.favoriteTracks() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "ssd-sync-card") {
            SsdSyncCard(vm)
        }
        item(key = "playback-settings-card") {
            HifiCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        "재생 설정",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = HifiIvory,
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                    PlaybackSettingsSection(vm)
                }
            }
        }
        item(key = "cleanup-entry") {
            HifiCard(
                Modifier
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clickable { showCleanup = true }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🧹", fontSize = 20.sp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "라이브러리 정리 도우미",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = HifiIvory
                        )
                        Text(
                            "중복 의심 곡 · 가사/아티스트 없는 곡 · 불량 파일 통계",
                            style = MaterialTheme.typography.labelSmall,
                            color = HifiMuted
                        )
                    }
                    Text("›", color = ChampagneGold, fontSize = 20.sp)
                }
            }
        }
        item(key = "favorites-header") {
            SectionHeader("즐겨찾기")
        }
        if (favoriteTracks.isEmpty()) {
            item(key = "favorites-empty") {
                Text(
                    "하트를 눌러 즐겨찾기에 추가하세요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            item(key = "favorites-play-shuffle") {
                PlayShuffleButtons(
                    tracks = favoriteTracks,
                    onPlayAll = { vm.playAll(favoriteTracks) },
                    onShufflePlay = { vm.shufflePlay(favoriteTracks) }
                )
            }
            items(items = favoriteTracks, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = vm.currentTrack?.id == track.id,
                    isFavorite = vm.favorites.contains(track.id),
                    onClick = { vm.playTrack(track, favoriteTracks) },
                    onToggleFavorite = { vm.toggleFavorite(track.id) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }

        item(key = "playlists-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "플레이리스트",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    newName = ""
                    showNewDialog = true
                }) {
                    Text("+ 새 목록")
                }
            }
        }
        if (vm.playlists.isEmpty()) {
            item(key = "playlists-empty") {
                Text(
                    "아직 플레이리스트가 없습니다. '+ 새 목록'으로 만들어 보세요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            items(items = vm.playlists, key = { it.id }) { pl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenPlaylist(pl) }
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        pl.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${pl.trackIds.size}곡",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = { pendingDelete = pl }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "플레이리스트 삭제",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("새 플레이리스트") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("이름 입력") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.createPlaylist(newName)
                        newName = ""
                        showNewDialog = false
                    },
                    enabled = newName.isNotBlank()
                ) {
                    Text("만들기")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    newName = ""
                    showNewDialog = false
                }) {
                    Text("취소")
                }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("플레이리스트 삭제") },
            text = { Text("'${target.name}' 플레이리스트를 삭제할까요?") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deletePlaylist(target.id)
                    pendingDelete = null
                }) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("취소")
                }
            }
        )
    }

    if (showCleanup) {
        LibraryCleanupSheet(vm = vm, onDismiss = { showCleanup = false })
    }
}

@Composable
private fun PlaylistDetailScreen(
    vm: PlayerViewModel,
    playlist: Playlist,
    onBack: () -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    BackHandler(onBack = onBack)

    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    val tracks = remember(playlist.trackIds, vm.libraryVersion) { vm.tracksForIds(playlist.trackIds) }
    val latestTracks by rememberUpdatedState(tracks)

    // 별도 편집 모드 없이 터치한 ≡ 핸들을 위아래로 끌어 바로 순서를 바꾼다.
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(64f) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        rowHeightPx = with(density) { 64.dp.toPx() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "playlist-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                }
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    renameText = playlist.name
                    showRenameDialog = true
                }) {
                    Icon(Icons.Filled.Edit, contentDescription = "플레이리스트 이름 변경")
                }
            }
        }
        item(key = "playlist-play-shuffle") {
            PlayShuffleButtons(
                tracks = tracks,
                onPlayAll = { vm.playAll(tracks) },
                onShufflePlay = { vm.shufflePlay(tracks) }
            )
        }
        item(key = "playlist-tracks-header") {
            SectionHeader("곡 (${tracks.size})")
        }
        if (tracks.size > 1) {
            item(key = "playlist-reorder-hint") {
                Text(
                    "≡ 핸들을 끌거나 ▲ ▼ 버튼으로 순서를 바로 바꿀 수 있습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }
        }
        if (tracks.isEmpty()) {
            item(key = "playlist-tracks-empty") {
                Text(
                    "곡 오른쪽 + 버튼으로 이 플레이리스트에 곡을 담아 보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            itemsIndexed(items = tracks, key = { _, track -> track.id }) { index, track ->
                val isDragging = draggedId == track.id
                val dragHandleModifier = Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .pointerInput(track.id, playlist.id) {
                        detectDragGestures(
                            onDragStart = {
                                draggedId = track.id
                                dragOffsetY = 0f
                            },
                            onDragEnd = {
                                draggedId = null
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                draggedId = null
                                dragOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val id = draggedId ?: return@detectDragGestures
                                val list = latestTracks
                                val current = list.indexOfFirst { it.id == id }
                                if (current < 0) return@detectDragGestures
                                dragOffsetY += dragAmount.y
                                val threshold = rowHeightPx * 0.5f
                                if (dragOffsetY > threshold && current < list.lastIndex) {
                                    vm.movePlaylistTrack(playlist.id, current, current + 1)
                                    dragOffsetY -= rowHeightPx
                                } else if (dragOffsetY < -threshold && current > 0) {
                                    vm.movePlaylistTrack(playlist.id, current, current - 1)
                                    dragOffsetY += rowHeightPx
                                }
                            }
                        )
                    }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val h = coords.size.height.toFloat()
                            if (h > 0f) rowHeightPx = h
                        }
                        .graphicsLayer { translationY = if (isDragging) dragOffsetY else 0f }
                ) {
                    TrackRow(
                        track = track,
                        isCurrent = vm.currentTrack?.id == track.id,
                        isFavorite = vm.favorites.contains(track.id),
                        onClick = { vm.playTrack(track, tracks) },
                        onToggleFavorite = { vm.toggleFavorite(track.id) },
                        onAddToPlaylist = null,
                        onMoveUp = { vm.movePlaylistTrack(playlist.id, index, index - 1) },
                        onMoveDown = { vm.movePlaylistTrack(playlist.id, index, index + 1) },
                        onRemove = { vm.removeTrackFromPlaylist(playlist.id, index) },
                        canMoveUp = index > 0,
                        canMoveDown = index < tracks.lastIndex,
                        dragHandleModifier = dragHandleModifier
                    )
                }
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("플레이리스트 이름 변경") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = { Text("이름 입력") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.renamePlaylist(playlist.id, renameText)
                        showRenameDialog = false
                    },
                    enabled = renameText.isNotBlank()
                ) {
                    Text("변경")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("취소")
                }
            }
        )
    }
}
