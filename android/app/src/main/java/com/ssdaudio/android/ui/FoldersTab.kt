package com.ssdaudio.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.FolderTree
import com.ssdaudio.android.core.SSD_ROOT_FOLDER_PATH
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_LIMIT = 200

@Composable
fun FoldersTab(vm: PlayerViewModel, onAddToPlaylist: (TrackItem) -> Unit) {
    var folderPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var searchTruncated by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }

    val trimmedQuery = searchText.trim()

    // 디바운스(250ms) + 백그라운드 검색 (상위 200곡 제한)
    LaunchedEffect(searchText, vm.libraryVersion) {
        if (trimmedQuery.isEmpty()) {
            searchResults = emptyList()
            searchTruncated = false
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(250)
        val snapshot = vm.tracks
        val outcome = withContext(Dispatchers.Default) {
            FolderTree.searchTracks(snapshot, trimmedQuery, SEARCH_LIMIT)
        }
        searchResults = outcome.first
        searchTruncated = outcome.second
        searching = false
    }

    BackHandler(enabled = folderPaths.isNotEmpty()) {
        folderPaths = folderPaths.dropLast(1)
    }

    Column(Modifier.fillMaxSize()) {
        // 검색창 (루트에서만 표시)
        if (folderPaths.isEmpty()) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                placeholder = { Text("곡 제목·폴더 검색", style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchText.isNotEmpty()) {
                        IconButton(onClick = { searchText = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "검색어 지우기")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        }

        when {
            trimmedQuery.isNotEmpty() -> SearchResults(
                vm = vm,
                query = trimmedQuery,
                results = searchResults,
                truncated = searchTruncated,
                searching = searching,
                onAddToPlaylist = onAddToPlaylist
            )

            folderPaths.isNotEmpty() -> FolderDetail(
                vm = vm,
                folderPath = folderPaths.last(),
                onBack = { folderPaths = folderPaths.dropLast(1) },
                onOpenFolder = { folderPaths = folderPaths + it.path },
                onAddToPlaylist = onAddToPlaylist
            )

            else -> FolderRoot(
                vm = vm,
                onOpenFolder = { folderPaths = folderPaths + it.path },
                onAddToPlaylist = onAddToPlaylist
            )
        }
    }
}

@Composable
private fun SearchResults(
    vm: PlayerViewModel,
    query: String,
    results: List<TrackItem>,
    truncated: Boolean,
    searching: Boolean,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "search-header") {
            Text(
                text = "검색 결과 (${results.size}곡)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        if (results.isEmpty() && !searching) {
            item(key = "search-empty") {
                Text(
                    text = "'$query' 검색 결과가 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
        items(items = results, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isCurrent = vm.currentTrack?.id == track.id,
                isFavorite = vm.favorites.contains(track.id),
                onClick = { vm.playTrack(track, results) },
                onToggleFavorite = { vm.toggleFavorite(track.id) },
                onAddToPlaylist = { onAddToPlaylist(track) }
            )
        }
        if (truncated) {
            item(key = "search-truncated") {
                Text(
                    text = "상위 ${SEARCH_LIMIT}곡만 표시합니다. 검색어를 더 입력해 결과를 좁혀보세요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderRoot(
    vm: PlayerViewModel,
    onOpenFolder: (FolderNode) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    val rootTracks = vm.tracksByFolder[SSD_ROOT_FOLDER_PATH].orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        if (vm.tracks.isEmpty()) {
            item(key = "empty-guide") {
                Text(
                    text = "오른쪽 위 '폴더 연결' 버튼으로 최초 1회 SSD 음악 폴더를 선택하세요.\n다음 실행부터는 자동으로 연결됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 24.dp)
                )
            }
        } else {
            item(key = "summary") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${vm.tracks.size}곡",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "대분류 ${vm.folderTree.size}개",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item(key = "play-shuffle-all") {
                PlayShuffleButtons(
                    tracks = vm.tracks,
                    onPlayAll = { vm.playAll(vm.tracks) },
                    onShufflePlay = { vm.shufflePlay(vm.tracks) }
                )
            }
            item(key = "folders-header") {
                SectionHeader("폴더 구조")
            }
            if (vm.folderTree.isEmpty()) {
                item(key = "folders-empty") {
                    Text(
                        "하위 폴더가 없습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else {
                items(items = vm.folderTree, key = { it.path }) { node ->
                    FolderNodeRow(node = node, onClick = { onOpenFolder(node) })
                }
            }
            if (rootTracks.isNotEmpty()) {
                item(key = "root-tracks-header") {
                    SectionHeader("루트 직속 곡 (${rootTracks.size})")
                }
                items(items = rootTracks, key = { it.id }) { track ->
                    TrackRow(
                        track = track,
                        isCurrent = vm.currentTrack?.id == track.id,
                        isFavorite = vm.favorites.contains(track.id),
                        onClick = { vm.playTrack(track, rootTracks) },
                        onToggleFavorite = { vm.toggleFavorite(track.id) },
                        onAddToPlaylist = { onAddToPlaylist(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderDetail(
    vm: PlayerViewModel,
    folderPath: String,
    onBack: () -> Unit,
    onOpenFolder: (FolderNode) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    val node = FolderTree.findNode(vm.folderTree, folderPath)
    if (node == null) {
        LaunchedEffect(folderPath, vm.libraryVersion) { onBack() }
        return
    }

    val directTracks = vm.tracksByFolder[folderPath].orEmpty()
    val allTracks by produceState<List<TrackItem>>(
        initialValue = directTracks,
        key1 = folderPath,
        key2 = vm.libraryVersion
    ) {
        value = withContext(Dispatchers.Default) {
            FolderTree.tracksIncludingSubfolders(vm.tracks, folderPath)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "folder-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로"
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "직속 ${node.directTrackCount}곡 · 하위 포함 ${node.trackCount}곡",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item(key = "folder-play-shuffle") {
            PlayShuffleButtons(
                tracks = allTracks,
                onPlayAll = { vm.playAll(allTracks) },
                onShufflePlay = { vm.shufflePlay(allTracks) }
            )
        }
        if (node.children.isNotEmpty()) {
            item(key = "children-header") {
                SectionHeader("하위 폴더 (${node.children.size})")
            }
            items(items = node.children, key = { it.path }) { child ->
                FolderNodeRow(node = child, onClick = { onOpenFolder(child) })
            }
        }
        item(key = "direct-header") {
            SectionHeader("곡 (${directTracks.size})")
        }
        if (directTracks.isEmpty()) {
            item(key = "direct-empty") {
                Text(
                    "이 폴더에 직접 들어 있는 곡이 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            items(items = directTracks, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = vm.currentTrack?.id == track.id,
                    isFavorite = vm.favorites.contains(track.id),
                    onClick = { vm.playTrack(track, directTracks) },
                    onToggleFavorite = { vm.toggleFavorite(track.id) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }
    }
}
