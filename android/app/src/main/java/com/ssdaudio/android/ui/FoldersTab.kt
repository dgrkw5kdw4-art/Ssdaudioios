package com.ssdaudio.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.ArtistIndex
import com.ssdaudio.android.core.ArtistSummary
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.FolderTree
import com.ssdaudio.android.core.LibrarySearch
import com.ssdaudio.android.core.SSD_ROOT_FOLDER_PATH
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_LIMIT = 200
private const val ARTIST_SEARCH_LIMIT = 50
private const val FOLDER_SEARCH_LIMIT = 50

private val EmptySearchResult = LibrarySearch.Result(emptyList(), emptyList(), emptyList(), emptyList())

@Composable
fun FoldersTab(
    vm: PlayerViewModel,
    onAddToPlaylist: (TrackItem) -> Unit,
    onConnectFolder: () -> Unit = {}
) {
    var folderPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var searchResult by remember { mutableStateOf(EmptySearchResult) }
    var searching by remember { mutableStateOf(false) }
    var selectedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var showArtistList by rememberSaveable { mutableStateOf(false) }

    val trimmedQuery = searchText.trim()

    // 디바운스(250ms) + 백그라운드 검색.
    // 결과 순서: ① 가수 폴더(가수 + 폴더) → ② 가수 곡(가수 일치 곡이 제목 일치보다 위)
    LaunchedEffect(searchText, vm.libraryVersion, vm.artistVersion) {
        if (trimmedQuery.isEmpty()) {
            searchResult = EmptySearchResult
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(250)
        val snapshot = vm.tracks
        val artistsSnapshot = vm.artistSummaries()
        val foldersSnapshot = vm.folderTree
        val outcome = withContext(Dispatchers.Default) {
            LibrarySearch.search(
                tracks = snapshot,
                artists = artistsSnapshot,
                folderTree = foldersSnapshot,
                rawQuery = trimmedQuery,
                artistLimit = ARTIST_SEARCH_LIMIT,
                folderLimit = FOLDER_SEARCH_LIMIT,
                trackLimit = SEARCH_LIMIT
            )
        }
        searchResult = outcome
        searching = false
    }

    BackHandler(
        enabled = selectedArtist != null || showArtistList || folderPaths.isNotEmpty()
    ) {
        when {
            selectedArtist != null -> selectedArtist = null
            folderPaths.isNotEmpty() -> folderPaths = folderPaths.dropLast(1)
            showArtistList -> showArtistList = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 검색창 (루트에서만 표시) — 건메탈 필드 + 골드 포커스 테두리
        if (folderPaths.isEmpty() && selectedArtist == null && !showArtistList) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                placeholder = {
                    Text(
                        "가수·폴더·곡 제목 검색",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HifiMuted
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = ChampagneGold
                    )
                },
                trailingIcon = {
                    if (searchText.isNotEmpty()) {
                        IconButton(onClick = { searchText = "" }) {
                            Icon(
                                Icons.Filled.Clear,
                                contentDescription = "검색어 지우기",
                                tint = HifiMuted
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = HifiIvory,
                    unfocusedTextColor = HifiIvory,
                    focusedContainerColor = HifiGunmetal,
                    unfocusedContainerColor = HifiGunmetal,
                    cursorColor = GoldBright,
                    focusedBorderColor = ChampagneGold,
                    unfocusedBorderColor = HifiBorder,
                    focusedLeadingIconColor = ChampagneGold,
                    unfocusedLeadingIconColor = ChampagneGold,
                    focusedTrailingIconColor = HifiMuted,
                    unfocusedTrailingIconColor = HifiMuted
                )
            )
        }

        val openedArtist = selectedArtist
        when {
            openedArtist != null -> ArtistDetailScreen(
                vm = vm,
                artistName = openedArtist,
                onBack = { selectedArtist = null },
                onAddToPlaylist = onAddToPlaylist
            )

            folderPaths.isNotEmpty() -> FolderDetail(
                vm = vm,
                folderPath = folderPaths.last(),
                onBack = { folderPaths = folderPaths.dropLast(1) },
                onOpenFolder = { folderPaths = folderPaths + it.path },
                onAddToPlaylist = onAddToPlaylist
            )

            showArtistList -> ArtistListScreen(
                vm = vm,
                onBack = { showArtistList = false },
                onOpenArtist = { selectedArtist = it }
            )

            trimmedQuery.isNotEmpty() -> SearchResults(
                vm = vm,
                query = trimmedQuery,
                outcome = searchResult,
                searching = searching,
                onOpenArtist = { selectedArtist = it },
                onOpenFolder = { folderPaths = listOf(it.path) },
                onAddToPlaylist = onAddToPlaylist
            )

            else -> FolderRoot(
                vm = vm,
                onOpenFolder = { folderPaths = folderPaths + it.path },
                onOpenArtists = { showArtistList = true },
                onAddToPlaylist = onAddToPlaylist,
                onConnectFolder = onConnectFolder
            )
        }
    }
}

@Composable
private fun SearchResults(
    vm: PlayerViewModel,
    query: String,
    outcome: LibrarySearch.Result,
    searching: Boolean,
    onOpenArtist: (String) -> Unit,
    onOpenFolder: (FolderNode) -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    val tracks = outcome.tracks
    val artistFolders = outcome.artists
    val folderMatches = outcome.folders

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // ① 가수 폴더 섹션 (가수 요약 + 가수/폴더명이 일치하는 폴더) — 항상 가장 먼저
        if (outcome.artistFolderCount > 0) {
            item(key = "artist-folder-header") {
                SectionHeader("가수 폴더 (${outcome.artistFolderCount})")
            }
            items(items = artistFolders, key = { "artist-${it.key}" }) { artist ->
                ArtistRow(artist = artist, onClick = { onOpenArtist(artist.name) })
            }
            items(items = folderMatches, key = { "folder-${it.path}" }) { node ->
                FolderNodeRow(node = node, onClick = { onOpenFolder(node) })
            }
        }

        // ② 가수 곡 섹션 (가수 일치 곡 → 제목 일치 곡 순서)
        if (tracks.isNotEmpty()) {
            item(key = "artist-track-header") {
                SectionHeader("가수 곡 (${tracks.size}곡)")
            }
            items(items = outcome.artistTracks, key = { "artist-track-${it.id}" }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = vm.currentTrack?.id == track.id,
                    isFavorite = vm.favorites.contains(track.id),
                    onClick = { vm.playTrack(track, tracks) },
                    onToggleFavorite = { vm.toggleFavorite(track.id) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
            if (outcome.artistTracks.isNotEmpty() && outcome.titleTracks.isNotEmpty()) {
                item(key = "title-match-sublabel") {
                    Text(
                        text = "제목 일치",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampageneSubLabel,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            items(items = outcome.titleTracks, key = { "title-track-${it.id}" }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = vm.currentTrack?.id == track.id,
                    isFavorite = vm.favorites.contains(track.id),
                    onClick = { vm.playTrack(track, tracks) },
                    onToggleFavorite = { vm.toggleFavorite(track.id) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }

        if (outcome.artistFolderCount == 0 && tracks.isEmpty() && !searching) {
            item(key = "search-empty") {
                Text(
                    text = "'$query' 검색 결과가 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }
        if (searching) {
            item(key = "search-loading") {
                Text(
                    text = "검색 중…",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        if (outcome.truncated) {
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

private val ChampageneSubLabel = ChampagneSoft.copy(alpha = 0.8f)

@Composable
private fun ArtistRow(artist: ArtistSummary, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = ChampagneGold,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = artist.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = HifiIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${artist.trackCount}곡",
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneSoft
            )
            Spacer(Modifier.width(4.dp))
            Text("›", color = ChampagneGold.copy(alpha = 0.8f), fontSize = 18.sp)
        }
        androidx.compose.material3.HorizontalDivider(
            color = HifiBorderSoft.copy(alpha = 0.55f),
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun ArtistListScreen(
    vm: PlayerViewModel,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val artists = remember(vm.libraryVersion, vm.artistVersion) { vm.artistSummaries() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "artist-list-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로",
                        tint = ChampagneGold
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "가수",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = HifiIvory
                    )
                    Text(
                        text = "${artists.size}명",
                        style = MaterialTheme.typography.labelSmall,
                        color = HifiMuted
                    )
                }
            }
        }
        if (artists.isEmpty()) {
            item(key = "artist-list-empty") {
                Text(
                    text = "아직 가수 정보가 없습니다. 파일명이 '가수 - 제목' 형태이거나 메타데이터 태그에 가수가 있으면 여기에 표시됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        } else {
            items(items = artists, key = { it.key }) { artist ->
                ArtistRow(artist = artist, onClick = { onOpenArtist(artist.name) })
            }
        }
    }
}

@Composable
private fun ArtistDetailScreen(
    vm: PlayerViewModel,
    artistName: String,
    onBack: () -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit
) {
    val tracks = remember(artistName, vm.libraryVersion, vm.artistVersion) {
        vm.tracksForArtist(artistName)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "artist-detail-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로",
                        tint = ChampagneGold
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = HifiIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${tracks.size}곡",
                        style = MaterialTheme.typography.labelSmall,
                        color = HifiMuted
                    )
                }
            }
        }
        item(key = "artist-detail-play-shuffle") {
            PlayShuffleButtons(
                tracks = tracks,
                onPlayAll = { vm.playAll(tracks) },
                onShufflePlay = { vm.shufflePlay(tracks) }
            )
        }
        item(key = "artist-detail-tracks-header") {
            SectionHeader("곡 (${tracks.size})")
        }
        if (tracks.isEmpty()) {
            item(key = "artist-detail-empty") {
                Text(
                    text = "이 가수의 곡이 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            items(items = tracks, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = vm.currentTrack?.id == track.id,
                    isFavorite = vm.favorites.contains(track.id),
                    onClick = { vm.playTrack(track, tracks) },
                    onToggleFavorite = { vm.toggleFavorite(track.id) },
                    onAddToPlaylist = { onAddToPlaylist(track) }
                )
            }
        }
    }
}

@Composable
private fun LibraryStatsPlate(vm: PlayerViewModel) {
    val progress = vm.scanProgress
    val folderTotal = if (progress.folderCount > 0) progress.folderCount else vm.folderTree.size
    val skipped = if (progress.skippedCount > 0) progress.skippedCount else vm.skippedFiles.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .hifiMetalPanel(RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "${vm.tracks.size}",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = GoldBright
            )
            Text("총 곡", fontSize = 10.sp, color = HifiMuted)
        }
        StatDivider()
        Column(Modifier.weight(1f)) {
            Text(
                "${vm.folderTree.size}",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = HifiIvory
            )
            Text("대분류", fontSize = 10.sp, color = HifiMuted)
        }
        StatDivider()
        Column(Modifier.weight(1f)) {
            Text(
                "$folderTotal",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = HifiIvory
            )
            Text("폴더", fontSize = 10.sp, color = HifiMuted)
        }
        StatDivider()
        Column(Modifier.weight(1f)) {
            Text(
                "$skipped",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (skipped > 0) RoseGold else HifiSilver
            )
            Text("불량", fontSize = 10.sp, color = HifiMuted)
        }
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(30.dp)
            .background(HifiBorder)
    )
}

@Composable
private fun FolderRoot(
    vm: PlayerViewModel,
    onOpenFolder: (FolderNode) -> Unit,
    onOpenArtists: () -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onConnectFolder: () -> Unit
) {
    val rootTracks = vm.tracksByFolder[SSD_ROOT_FOLDER_PATH].orEmpty()
    val artistCount = remember(vm.libraryVersion, vm.artistVersion) { vm.artistSummaries().size }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        if (vm.tracks.isEmpty()) {
            item(key = "empty-deck") {
                ScanDeckCard(vm = vm, onConnectFolder = onConnectFolder)
            }
        } else {
            item(key = "ssd-summary") {
                SsdSummaryBar(vm)
            }
            item(key = "hidden-folder") {
                HiddenFolderRecommendCard(vm = vm, onOpenFolder = onOpenFolder)
            }
            item(key = "summary") {
                LibraryStatsPlate(vm)
            }
            item(key = "smart-mix") {
                SmartMixSection(vm)
            }
            item(key = "artists-entry") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenArtists)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "가수별로 보기",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HifiIvory,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${artistCount}명",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneSoft
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("›", color = ChampagneGold.copy(alpha = 0.8f), fontSize = 18.sp)
                }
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
                        contentDescription = "뒤로",
                        tint = ChampagneGold
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        node.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = HifiIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "직속 ${node.directTrackCount}곡 · 하위 포함 ${node.trackCount}곡",
                        style = MaterialTheme.typography.labelSmall,
                        color = HifiMuted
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
