package com.ssdaudio.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ssdaudio.android.core.ScanPhase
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

    HifiBackdrop(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column {
                    TopStatusBar(
                        vm = vm,
                        onConnectFolder = { folderPicker.launch(null) },
                        onShowSkippedFiles = { showSkippedFiles = true },
                        onOpenDriveMode = { showDriveMode = true }
                    )
                    ScanStatusBanner(vm)
                    HifiTabStrip(
                        tabs = tabs,
                        selectedIndex = selectedTab,
                        onSelect = { selectedTab = it }
                    )
                    GoldHairline(Modifier.fillMaxWidth())
                }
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
                Box(Modifier.fillMaxSize()) {
                    when (selectedTab) {
                        0 -> FoldersTab(vm, onAddToPlaylist = { playlistTargetTrack = it })
                        1 -> LyricsTab(vm)
                        else -> LibraryTab(vm, onAddToPlaylist = { playlistTargetTrack = it })
                    }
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

/**
 * 상단 스캔 진행 배너.
 * - 스캔·재스캔 중: "스캔 중… 현재 N곡 확인 (폴더 M개 · 불량 K개)" + 현재 탐색 중인 폴더명 + 인디케이터
 * - 완료 후: 총 스캔 곡수 · 폴더수 · 불량 파일 건수를 한눈에 요약
 */
@Composable
private fun ScanStatusBanner(vm: PlayerViewModel) {
    val progress = vm.scanProgress
    val active = vm.isScanning || progress.isActive
    when {
        active -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF2C2514), Color(0xFF1B1811))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = GoldBright
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "스캔 중… 현재 ${progress.trackCount}곡 확인",
                        color = GoldBright,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (progress.incremental) {
                        Text(
                            text = "증분 재스캔",
                            fontSize = 10.sp,
                            color = GoldBright,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(BadgeGoldDim)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "폴더 ${progress.folderCount}개 · 불량 ${progress.skippedCount}개",
                        color = HifiSilver,
                        fontSize = 11.sp
                    )
                    if (progress.currentFolder.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "지금: ${progress.currentFolder}",
                            color = HifiMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = ChampagneGold,
                    trackColor = HifiBorder
                )
            }
            GoldHairline(Modifier.fillMaxWidth())
        }

        progress.phase == ScanPhase.FINISHED -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1F2126), Color(0xFF17181B))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(GoldBright)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (progress.incremental) "재스캔 완료" else "스캔 완료",
                    fontSize = 11.sp,
                    color = ChampagneSoft,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "총 ${progress.trackCount}곡 · 폴더 ${progress.folderCount}개 · 불량 ${progress.skippedCount}건",
                    fontSize = 11.sp,
                    color = HifiIvory,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            GoldHairline(Modifier.fillMaxWidth())
        }

        progress.phase == ScanPhase.FAILED -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2A1C1C))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "스캔 실패 · 폴더 접근을 확인해 주세요.",
                    fontSize = 11.sp,
                    color = RoseGold,
                    modifier = Modifier.weight(1f)
                )
            }
            GoldHairline(Modifier.fillMaxWidth())
        }
    }
}

/** 브러시드 건메탈 탭 스트립 (선택 탭은 골드 아이콘 + 골드 언더라인) */
@Composable
private fun HifiTabStrip(
    tabs: List<MainTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF1E2025), Color(0xFF15161A)))
            )
    ) {
        tabs.forEachIndexed { index, tab ->
            val isSelected = index == selectedIndex
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(index) }
                    .padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.title,
                    tint = if (isSelected) ChampagneGold else HifiMuted,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tab.title,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) ChampagneGold else HifiMuted,
                    letterSpacing = 0.6.sp
                )
                Spacer(Modifier.height(6.dp))
                if (isSelected) {
                    Box(
                        Modifier
                            .width(34.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(GoldButtonBrush)
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
    }
}

@Composable
private fun TopStatusBar(
    vm: PlayerViewModel,
    onConnectFolder: () -> Unit,
    onShowSkippedFiles: () -> Unit,
    onOpenDriveMode: () -> Unit
) {
    Surface(color = Color.Transparent) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF24262B), Color(0xFF1A1B1F))
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "SSD AUDIO",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold,
                            letterSpacing = 2.sp
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "HI-RES",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = HifiMuted,
                            letterSpacing = 1.4.sp,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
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
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = ChampagneGold
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (vm.skippedFiles.isNotEmpty()) {
                    TextButton(
                        onClick = onShowSkippedFiles,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            "${vm.skippedFiles.size}",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(
                    onClick = onOpenDriveMode,
                    modifier = Modifier.size(32.dp)
                ) {
                    Text("🚗", fontSize = 15.sp)
                }
                IconButton(
                    onClick = { vm.reconnectSSD() },
                    enabled = !vm.isScanning,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "재연결",
                        tint = ChampagneSoft,
                        modifier = Modifier.size(19.dp)
                    )
                }
                HifiMetalButton(
                    onClick = { vm.rescanSSD() },
                    enabled = vm.connectedRootName != null && !vm.isScanning,
                    height = 30.dp,
                    horizontalPadding = 9.dp,
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text("재스캔", fontSize = 11.sp, color = ChampagneSoft)
                }
                HifiGoldButton(
                    onClick = onConnectFolder,
                    height = 30.dp,
                    horizontalPadding = 10.dp
                ) {
                    Text("폴더 연결", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GoldInk)
                }
            }
            GoldHairline(Modifier.fillMaxWidth())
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
        containerColor = HifiGunmetal,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp)
        ) {
            GoldHairline(Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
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
