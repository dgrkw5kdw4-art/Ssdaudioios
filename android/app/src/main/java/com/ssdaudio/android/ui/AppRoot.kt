package com.ssdaudio.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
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

    val tabs = remember {
        listOf(
            MainTab("폴더", Icons.Filled.Folder),
            MainTab("가사", Icons.Filled.MusicNote),
            MainTab("보관함", Icons.Filled.Favorite)
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopStatusBar(
                vm = vm,
                onConnectFolder = { folderPicker.launch(null) }
            )
        },
        bottomBar = { MiniPlayerBar(vm) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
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
                        }
                    )
                }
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

    playlistTargetTrack?.let { track ->
        AddToPlaylistSheet(
            vm = vm,
            track = track,
            onDismiss = { playlistTargetTrack = null }
        )
    }
}

@Composable
private fun TopStatusBar(vm: PlayerViewModel, onConnectFolder: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)) {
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
                    fontWeight = FontWeight.Bold
                )
                Text(
                    vm.statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (vm.isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = IndigoAccent
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(
                onClick = { vm.reconnectSSD() },
                enabled = !vm.isScanning,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "재연결",
                    modifier = Modifier.size(20.dp)
                )
            }
            TextButton(
                onClick = { vm.rescanSSD() },
                enabled = vm.connectedRootName != null && !vm.isScanning
            ) {
                Text("재스캔", fontSize = 12.sp)
            }
            Button(
                onClick = onConnectFolder,
                modifier = Modifier.height(34.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 10.dp,
                    vertical = 0.dp
                )
            ) {
                Text("폴더 연결", fontSize = 12.sp)
            }
        }
    }
}
