package com.ssdaudio.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.Crossfade
import com.ssdaudio.android.core.DuplicateGroup
import com.ssdaudio.android.core.LibraryAnalysis
import com.ssdaudio.android.core.LibraryAnalyzer
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.SmartMix
import com.ssdaudio.android.core.SmartMixFilter
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Hi-Fi 기기 스타일 카드: 브러시드 다크 메탈 표면 + 골드 헤어라인 베벨 */
@Composable
fun HifiCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxWidth().hifiMetalPanel(RoundedCornerShape(14.dp))) {
        content()
    }
}

/** 오디오 포맷 뱃지 (FLAC/WAV/MP3/M4A + HI-RES/무손실 표기) — 골드 뱃지 스타일 */
@Composable
fun FormatBadge(ext: String, modifier: Modifier = Modifier) {
    val upper = ext.uppercase(Locale.US)
    val hiRes = upper == "FLAC" || upper == "WAV" || upper == "ALAC" || upper == "AIFF"
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = upper.ifEmpty { "AUDIO" },
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = GoldInk,
            modifier = Modifier
                .background(GoldButtonBrush, RoundedCornerShape(5.dp))
                .border(1.dp, GoldBezelBrush, RoundedCornerShape(5.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
        if (hiRes) {
            Text(
                text = if (upper == "WAV") "무손실" else "HI-RES",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = ChampagneGold,
                modifier = Modifier
                    .background(Color(0xFF232019), RoundedCornerShape(5.dp))
                    .border(1.dp, ChampagneSoft.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

internal fun formatSyncTime(ms: Long): String {
    if (ms <= 0L) return "없음"
    return SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(Date(ms))
}

// ── 1. SSD 동기화 카드 ────────────────────────────────────────────────────

@Composable
fun SsdSyncCard(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    HifiCard(modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SSD 동기화",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = HifiIvory,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "SSDAudio_library.json",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "플레이리스트 · 즐겨찾기를 SSD에 저장해 아이폰·안드로이드에서 함께 씁니다.",
                style = MaterialTheme.typography.labelSmall,
                color = HifiMuted
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "최근 동기화: ${formatSyncTime(vm.lastLibrarySyncAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneSoft
            )
            vm.librarySyncMessage?.let { message ->
                Spacer(Modifier.height(2.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = ChampagneGold
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.saveLibraryToSSD() },
                    enabled = vm.connectedRootName != null,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Text("SSD에 저장", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                FilledTonalButton(
                    onClick = { vm.loadLibraryFromSSD() },
                    enabled = vm.connectedRootName != null,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Text("SSD에서 불러오기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // ── SSD 공용 라이브러리 인덱스 (SSDAudio_index.json) ──────────────
            // 전체 곡 인덱스를 SSD 루트에 저장해 두면 아이폰은 폴더 스캔 없이 이 파일 하나만 읽어 바로 뜬다.
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = HifiBorder, thickness = 1.dp)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SSDAudio_index.json",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "전체 곡 인덱스",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "전체 곡 목록을 SSD에 저장해 아이폰에서 폴더 스캔 없이 1초 만에 불러옵니다.",
                style = MaterialTheme.typography.labelSmall,
                color = HifiMuted
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "인덱스: " +
                    (if (vm.lastIndexTrackCount > 0) "${vm.lastIndexTrackCount}곡 · " else "") +
                    formatSyncTime(vm.lastIndexSaveAt),
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneSoft
            )
            vm.ssdIndexMessage?.let { message ->
                Spacer(Modifier.height(2.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = ChampagneGold
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.saveIndexToSSD() },
                enabled = vm.connectedRootName != null && vm.tracks.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                Text("인덱스 SSD 저장", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ── 2. 재생 설정 (음량 평준화 · 크로스페이드) ────────────────────────────────

@Composable
fun PlaybackSettingsSection(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "음량 평준화",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HifiIvory
                )
                Text(
                    "트랙별 음압 편차를 완화합니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted
                )
            }
            Switch(
                checked = vm.normalizeVolume,
                onCheckedChange = { vm.updateNormalizeVolume(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = GoldInk,
                    checkedTrackColor = ChampagneGold,
                    uncheckedThumbColor = HifiMuted,
                    uncheckedTrackColor = HifiBorder,
                    uncheckedBorderColor = HifiBorder
                )
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "크로스페이드",
            style = MaterialTheme.typography.labelSmall,
            color = HifiMuted
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Crossfade.VALID_SECONDS.forEach { sec ->
                val selected = vm.crossfadeSeconds == sec
                FilterChip(
                    selected = selected,
                    onClick = { vm.updateCrossfadeSeconds(sec) },
                    label = {
                        Text(
                            text = if (sec == 0) "끔" else "${sec}초",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = BadgeGoldDim,
                        selectedLabelColor = ChampagneGold,
                        labelColor = HifiMuted
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = HifiBorder,
                        selectedBorderColor = ChampagneGold
                    )
                )
            }
        }
        if (vm.crossfadeSeconds > 0) {
            Text(
                "곡 끝 ${vm.crossfadeSeconds}초 전부터 부드럽게 페이드아웃 · 다음 곡은 페이드인",
                style = MaterialTheme.typography.labelSmall,
                color = HifiMuted
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "블루투스 자동 이어 듣기",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HifiIvory
                )
                Text(
                    "차량·이어버드 연결 시 마지막 곡을 2.5초 페이드인으로 이어 재생",
                    style = MaterialTheme.typography.labelSmall,
                    color = HifiMuted
                )
            }
            Switch(
                checked = vm.bluetoothAutoResume,
                onCheckedChange = { vm.updateBluetoothAutoResume(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = GoldInk,
                    checkedTrackColor = ChampagneGold,
                    uncheckedThumbColor = HifiMuted,
                    uncheckedTrackColor = HifiBorder,
                    uncheckedBorderColor = HifiBorder
                )
            )
        }
    }
}

// ── 3. 라이브러리 정리 도우미 ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryCleanupSheet(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var analysis by remember { mutableStateOf<LibraryAnalysis?>(null) }
    var expandedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vm.libraryVersion, vm.skippedFiles.size) {
        val tracks = vm.tracks
        val skipped = vm.skippedFiles.size
        analysis = withContext(Dispatchers.Default) {
            LibraryAnalyzer.analyze(tracks, skipped)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HifiGunmetal
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                "라이브러리 정리 도우미",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = HifiIvory
            )
            val result = analysis
            if (result == null) {
                Row(
                    modifier = Modifier.padding(vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ChampagneGold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("라이브러리 분석 중...", color = HifiMuted, fontSize = 13.sp)
                }
                return@Column
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CleanupStatCard("가사(.lrc) 없음", result.noLyricsCount, "곡", Modifier.weight(1f))
                CleanupStatCard("아티스트 없음", result.noArtistCount, "곡", Modifier.weight(1f))
                CleanupStatCard("불량 스킵 파일", result.skippedCount, "건", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            val suffix = if (result.totalDuplicateGroups > result.duplicateGroups.size) {
                " · 상위 ${result.duplicateGroups.size}개 표시"
            } else ""
            Text(
                "중복 의심 곡 그룹 ${result.totalDuplicateGroups}개$suffix (총 ${result.totalDuplicateTracks}곡)",
                style = MaterialTheme.typography.labelLarge,
                color = GoldSectionLabel,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "제목을 공백·특수문자·대소문자 정리 후 비교한 결과입니다. 그룹을 눌러 폴더 경로·확장자를 확인하고 바로 재생하세요.",
                style = MaterialTheme.typography.labelSmall,
                color = HifiMuted
            )
            Spacer(Modifier.height(6.dp))
            if (result.duplicateGroups.isEmpty()) {
                Text(
                    "중복 의심 곡이 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HifiMuted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth()) {
                    itemsIndexed(result.duplicateGroups, key = { index, group -> "$index:${group.normalizedTitle}" }) { _, group ->
                        DuplicateGroupCard(
                            group = group,
                            expanded = expandedKey == group.normalizedTitle,
                            onToggle = {
                                expandedKey = if (expandedKey == group.normalizedTitle) null else group.normalizedTitle
                            },
                            onPlay = { track -> vm.playTrack(track, group.tracks) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanupStatCard(label: String, count: Int, unit: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .border(1.dp, HifiBorder, RoundedCornerShape(10.dp))
            .background(HifiBrushed, RoundedCornerShape(10.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            count.toString(),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = ChampagneGold
        )
        Text(
            "$label",
            fontSize = 10.sp,
            color = HifiMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPlay: (TrackItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .border(1.dp, if (expanded) ChampagneGold.copy(alpha = 0.5f) else HifiBorder, RoundedCornerShape(10.dp))
            .background(HifiBrushed, RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                group.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = HifiIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${group.count}개",
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneSoft
            )
        }
        if (expanded) {
            group.tracks.forEach { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(track) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = HifiIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${track.folderPath} · ${track.ext}",
                            style = MaterialTheme.typography.labelSmall,
                            color = HifiMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "재생",
                        tint = ChampagneGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

// ── 4-1. 스마트 믹스 (조건 재생) ─────────────────────────────────────────────

@Composable
fun SmartMixSection(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    // 기본값은 전체(라이브러리 전체 재생/셔플). 무손실 0곡인 라이브러리에서도 버튼이 바로 살아 있다.
    var selected by rememberSaveable { mutableStateOf(SmartMixFilter.ALL.name) }
    val filter = remember(selected) {
        runCatching { SmartMixFilter.valueOf(selected) }.getOrDefault(SmartMixFilter.ALL)
    }
    val filtered by produceState<List<TrackItem>>(
        initialValue = emptyList(),
        key1 = vm.libraryVersion,
        key2 = filter
    ) {
        value = withContext(Dispatchers.Default) { SmartMix.filter(vm.tracks, filter) }
    }
    val counts by produceState<Map<SmartMixFilter, Int>>(
        initialValue = emptyMap(),
        key1 = vm.libraryVersion
    ) {
        val snapshot = vm.tracks
        value = withContext(Dispatchers.Default) {
            SmartMixFilter.values().associateWith { SmartMix.count(snapshot, it) }
        }
    }

    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .background(GoldButtonBrush, RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "스마트 믹스",
                style = MaterialTheme.typography.labelLarge,
                color = GoldSectionLabel,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${filtered.size}곡 선택됨",
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneSoft
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SmartMixFilter.values().forEach { f ->
                val isSelected = filter == f
                val c = counts[f]
                HifiFilterChip(
                    label = if (c != null) "${f.label} ${c}" else f.label,
                    selected = isSelected,
                    onClick = { selected = f.name }
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        PlayShuffleButtons(
            tracks = filtered,
            onPlayAll = { vm.playAll(filtered) },
            onShufflePlay = { vm.shufflePlay(filtered) }
        )
    }
}

// ── 4-2. 드라이브 모드 (큰 버튼 전용 화면) ────────────────────────────────────

/** 드라이브 모드 동안 화면이 꺼지지 않게 FLAG_KEEP_SCREEN_ON 을 설정하고 닫으면 원복한다. */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) {
        var c: Context? = context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        c as? Activity
    }
    DisposableEffect(enabled, activity) {
        val window = activity?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (enabled) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}

@Composable
fun DriveModeScreen(vm: PlayerViewModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    KeepScreenOn(true)

    val track = vm.currentTrack
    val lines = track?.let { vm.lrcLinesByTrack[it.id] }.orEmpty()
    val activeIdx = vm.activeLyricIndex
    val currentLine = lines.getOrNull(activeIdx)?.text
    val nextLine = if (activeIdx >= 0) lines.getOrNull(activeIdx + 1)?.text else lines.firstOrNull()?.text

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0D0D0F)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "🚗 드라이브 모드",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ChampagneGold
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) {
                    Text("닫기", color = HifiSilver)
                }
            }

            Spacer(Modifier.weight(1f))

            if (track != null) {
                Text(
                    text = track.title,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = HifiIvory,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = track.artist ?: track.folderPath,
                    fontSize = 20.sp,
                    color = HifiMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                FormatBadge(track.ext)
                Spacer(Modifier.height(26.dp))
                if (!currentLine.isNullOrBlank()) {
                    Text(
                        text = currentLine,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!nextLine.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = nextLine,
                        fontSize = 19.sp,
                        color = HifiMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = "재생 중인 곡이 없습니다.",
                    fontSize = 20.sp,
                    color = HifiMuted
                )
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DriveModeToggle(
                    icon = Icons.Filled.Shuffle,
                    label = if (vm.shuffle) "셔플 켬" else "셔플 끔",
                    active = vm.shuffle,
                    onClick = { vm.toggleShuffle() }
                )
                DriveModeToggle(
                    icon = if (vm.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    label = when (vm.repeatMode) {
                        RepeatMode.OFF -> "반복 끔"
                        RepeatMode.ALL -> "전체 반복"
                        RepeatMode.ONE -> "한 곡 반복"
                    },
                    active = vm.repeatMode != RepeatMode.OFF,
                    onClick = { vm.cycleRepeat() }
                )
            }
            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { vm.playPrevious() },
                    modifier = Modifier
                        .size(104.dp)
                        .border(1.dp, HifiBorder, CircleShape)
                        .background(HifiBrushed, CircleShape)
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "이전 곡",
                        tint = HifiIvory,
                        modifier = Modifier.size(58.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(136.dp)
                        .border(2.dp, ChampagneGold, CircleShape)
                        .background(BadgeGoldDim, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = { vm.togglePlayPause() },
                        modifier = Modifier.size(136.dp)
                    ) {
                        Icon(
                            imageVector = if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (vm.isPlaying) "일시정지" else "재생",
                            tint = ChampagneGold,
                            modifier = Modifier.size(84.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { vm.playNext() },
                    modifier = Modifier
                        .size(104.dp)
                        .border(1.dp, HifiBorder, CircleShape)
                        .background(HifiBrushed, CircleShape)
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "다음 곡",
                        tint = HifiIvory,
                        modifier = Modifier.size(58.dp)
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun DriveModeToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) ChampagneGold else HifiMuted,
            modifier = Modifier.size(30.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (active) ChampagneGold else HifiMuted,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
        )
    }
}
