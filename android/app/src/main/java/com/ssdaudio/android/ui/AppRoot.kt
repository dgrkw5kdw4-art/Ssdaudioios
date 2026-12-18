package com.ssdaudio.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel

private data class MainTab(val title: String, val icon: ImageVector)

@Composable
fun AppRoot(vm: PlayerViewModel) {
    val context = LocalContext.current

    // 최초 1회 SSD 루트 폴더 선택 (SAF). 다음 실행부터는 영속 권한으로 자동 연결된다.
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) vm.selectNewSSDFolder(treeUri)
    }

    // Android 13+ 알림 권한 (잠금화면/알림창 미디어 컨트롤 표시용)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var playlistTargetTrack by remember { mutableStateOf<TrackItem?>(null) }
    var showSkippedFiles by remember { mutableStateOf(false) }
    var showDriveMode by remember { mutableStateOf(false) }
    // 불량 파일 공지 배너: 새 불량 건수가 생기면 다시 보인다.
    var dismissedNoticeCount by remember { mutableIntStateOf(-1) }

    val tabs = remember {
        listOf(
            MainTab("폴더", Icons.Filled.Folder),
            MainTab("가사", Icons.Filled.MusicNote),
            MainTab("보관함", Icons.Filled.Favorite)
        )
    }

    if (showDriveMode) {
        DriveModeScreen(vm = vm, onClose = { showDriveMode = false })
        return
    }

    Scaffold(
        containerColor = HifiBackground,
        topBar = {
            TopStatusBar(
                vm = vm,
                onConnectFolder = { folderPicker.launch(null) },
                onShowSkippedFiles = { showSkippedFiles = true },
                onOpenDriveMode = { showDriveMode = true }
            )
        },
        bottomBar = {
            MiniPlayerBar(
                vm,
                onAddToPlaylist = { playlistTargetTrack = it },
                onOpenDriveMode = { showDriveMode = true }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            if (vm.skippedFiles.isNotEmpty() && dismissedNoticeCount != vm.skippedFiles.size) {
                SkippedFilesBanner(
                    count = vm.skippedFiles.size,
                    onShowPaths = { showSkippedFiles = true },
                    onDismiss = { dismissedNoticeCount = vm.skippedFiles.size }
                )
            }
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = HifiGunmetal,
                contentColor = ChampagneGold,
                indicator = { tabPositions ->
                    if (selectedTab in tabPositions.indices) {
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = ChampagneGold
                        )
                    }
                }
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(tab.title, fontSize = 12.sp) },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.title,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        selectedContentColor = ChampagneGold,
                        unselectedContentColor = HifiMuted
                    )
                }
            }
            HorizontalDivider(color = HifiBorder, thickness = 1.dp)
            Box(Modifier.fillMaxSize()) {
                when (selectedTab) {
                    0 -> FoldersTab(vm, onAddToPlaylist = { playlistTargetTrack = it })
                    1 -> LyricsTab(vm)
                    else -> LibraryTab(vm, onAddToPlaylist = { playlistTargetTrack = it })
                }
            }
        }
    }

    playlistTargetTrack?.let { track ->
        AddToPlaylistSheet(
            vm = vm,
            track = track,
            onDismiss = { playlistTargetTrack = null }
        )
    }

    if (showSkippedFiles) {
        SkippedFilesSheet(vm = vm, onDismiss = { showSkippedFiles = false })
    }
}

@Composable
private fun TopStatusBar(
    vm: PlayerViewModel,
    onConnectFolder: () -> Unit,
    onShowSkippedFiles: () -> Unit,
    onOpenDriveMode: () -> Unit
) {
    Surface(color = HifiBrushed) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "SSD Audio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold
                    )
                    Text(
                        vm.statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = HifiMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (vm.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = ChampagneGold
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (vm.skippedFiles.isNotEmpty()) {
                    TextButton(
                        onClick = onShowSkippedFiles,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            "불량 ${vm.skippedFiles.size}",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                }
                TextButton(
                    onClick = onOpenDriveMode,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("🚗", fontSize = 17.sp)
                }
                IconButton(
                    onClick = { vm.reconnectSSD() },
                    enabled = !vm.isScanning,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "재연결",
                        tint = ChampagneSoft,
                        modifier = Modifier.size(20.dp)
                    )
                }
                TextButton(
                    onClick = { vm.rescanSSD() },
                    enabled = vm.connectedRootName != null && !vm.isScanning
                ) {
                    Text("재스캔", fontSize = 12.sp, color = ChampagneSoft)
                }
                Button(
                    onClick = onConnectFolder,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(
                        horizontal = 10.dp,
                        vertical = 0.dp
                    )
                ) {
                    Text("폴더 연결", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider(color = HifiBorder, thickness = 1.dp)
        }
    }
}

@Composable
private fun SkippedFilesBanner(count: Int, onShowPaths: () -> Unit, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "불량 파일 ${count}건을 건너뛰었습니다",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onShowPaths) {
                Text(
                    "경로 확인",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "공지 닫기",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkippedFilesSheet(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HifiGunmetal
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "불량 파일 ${vm.skippedFiles.size}건",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val text = vm.skippedFiles.joinToString("\n") { "${it.path} — ${it.reason}" }
                    clipboard.setText(AnnotatedString(text))
                }) {
                    Text("전체 경로 복사")
                }
            }
            Text(
                "항목을 누르면 상대 경로가 복사됩니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth()) {
                items(vm.skippedFiles, key = { it.path }) { file ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { clipboard.setText(AnnotatedString(file.path)) }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(
                            file.path,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            file.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
