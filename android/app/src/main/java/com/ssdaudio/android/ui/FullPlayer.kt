package com.ssdaudio.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * 풀스크린 Hi-Fi 플레이어 (design_hifi.png 시안 반영).
 * - 이중 샴페인 골드 베젤 앨범 커버
 * - 중앙 알루미늄 원판 다이얼: 270° 아날로그 눈금 + 골드 진행 아크/노브 (드래그·탭 시크)
 * - 골드 베벨 원형 컨트롤 + 브러시드 메탈 하단 패널 (즐겨찾기·담기·가사·설정)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerSheet(
    vm: PlayerViewModel,
    onDismiss: () -> Unit,
    onAddToPlaylist: (TrackItem) -> Unit,
    onOpenDriveMode: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showLyrics by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    val track = vm.currentTrack

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141518),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1C1D21), Color(0xFF141518), Color(0xFF0E0F11))
                    )
                )
                .verticalScroll(rememberScrollState())
                .padding(bottom = 18.dp)
        ) {
            // ── 상단 밸런스/하이파이 헤더 ────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "BAL 4.4mm",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneSoft,
                        letterSpacing = 0.6.sp
                    )
                    Text(
                        if (track != null && isHiResExt(track.ext)) "BIT-PERFECT" else "HI-FI PCM",
                        fontSize = 8.sp,
                        color = HifiMuted,
                        letterSpacing = 1.2.sp
                    )
                }
                Text(
                    "HI-RES AUDIO PLAYER",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ChampagneSoft,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showSettings = !showSettings }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "재생 설정",
                        tint = if (showSettings) GoldBright else HifiMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "플레이어 닫기",
                        tint = HifiSilver,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            GoldHairline(Modifier.fillMaxWidth())

            if (track == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(200.dp)
                            .border(1.dp, GoldBezelBrush, RoundedCornerShape(22.dp))
                            .padding(6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MetalButtonBrush),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = ChampagneSoft,
                            modifier = Modifier.size(72.dp)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "재생 중인 곡이 없습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HifiMuted
                    )
                }
                return@Column
            }

            // ── 이중 골드 베젤 앨범 커버 ──────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .border(1.dp, GoldBezelBrush, RoundedCornerShape(24.dp))
                        .padding(4.dp)
                        .border(
                            1.dp,
                            ChampagneSoft.copy(alpha = 0.45f),
                            RoundedCornerShape(20.dp)
                        )
                        .padding(3.dp)
                ) {
                    val artwork = vm.currentArtwork
                    if (artwork != null) {
                        Image(
                            bitmap = artwork,
                            contentDescription = "앨범 커버",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(212.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(212.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MetalDiscBrush),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.MusicNote,
                                contentDescription = "앨범 커버 없음",
                                tint = ChampagneSoft,
                                modifier = Modifier.size(72.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Text(
                text = track.title,
                style = MaterialTheme.typography.titleLarge,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                color = HifiIvory,
                letterSpacing = 0.4.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = track.artist ?: "알 수 없는 가수",
                style = MaterialTheme.typography.bodyMedium,
                color = ChampagneSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.folderPath,
                style = MaterialTheme.typography.labelSmall,
                color = HifiMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(7.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FormatBadge(track.ext)
                Text(
                    text = if (isHiResExt(track.ext)) "HI-RES · BIT-PERFECT" else "PCM · HI-FI",
                    fontSize = 9.sp,
                    color = HifiMuted,
                    letterSpacing = 1.2.sp
                )
            }
            Spacer(Modifier.height(4.dp))

            // ── 중앙 알루미늄 다이얼 + 좌우 시간 ──────────────────────────
            val duration = vm.durationMs
            var dragFraction by remember { mutableStateOf<Float?>(null) }
            val currentFraction = if (duration > 0) (vm.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val shownFraction = dragFraction ?: currentFraction
            val shownPositionMs = if (dragFraction != null && duration > 0) {
                (dragFraction!! * duration).toLong()
            } else vm.positionMs

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatTime(shownPositionMs),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = HifiIvory
                    )
                    Text(
                        formatTime(duration),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = HifiIvory
                    )
                }
                HifiDial(
                    fraction = shownFraction,
                    enabled = duration > 0,
                    onSeek = { dragFraction = it },
                    onSeekFinished = {
                        val fraction = dragFraction
                        if (fraction != null && duration > 0) {
                            vm.seekTo((fraction * duration).toLong())
                        }
                        dragFraction = null
                    },
                    modifier = Modifier.size(226.dp)
                )
            }
            Spacer(Modifier.height(2.dp))

            // ── 골드 베벨 컨트롤 (셔플 · 이전 · 재생/일시정지 · 다음 · 반복) ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.toggleShuffle() }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = if (vm.shuffle) "셔플 끄기" else "셔플 켜기",
                        tint = if (vm.shuffle) GoldBright else HifiMuted,
                        modifier = Modifier.size(24.dp)
                    )
                }
                HifiCircleIconButton(
                    icon = Icons.Filled.SkipPrevious,
                    contentDescription = "이전 곡",
                    size = 54.dp,
                    iconSize = 28.dp,
                    onClick = { vm.playPrevious() }
                )
                HifiPlayPauseButton(
                    playing = vm.isPlaying,
                    onClick = { vm.togglePlayPause() }
                )
                HifiCircleIconButton(
                    icon = Icons.Filled.SkipNext,
                    contentDescription = "다음 곡",
                    size = 54.dp,
                    iconSize = 28.dp,
                    onClick = { vm.playNext() }
                )
                IconButton(onClick = { vm.cycleRepeat() }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (vm.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (vm.repeatMode) {
                            RepeatMode.OFF -> "반복 끔"
                            RepeatMode.ALL -> "전체 반복"
                            RepeatMode.ONE -> "한 곡 반복"
                        },
                        tint = if (vm.repeatMode == RepeatMode.OFF) HifiMuted else GoldBright,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // ── 하단 브러시드 메탈 컨트롤 패널 ──────────────────────────────
            val isFavorite = vm.favorites.contains(track.id)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .hifiMetalPanel(RoundedCornerShape(16.dp))
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HifiPanelButton(
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    label = "즐겨찾기",
                    active = isFavorite,
                    activeTint = RoseGold,
                    onClick = { vm.toggleFavorite(track.id) }
                )
                PanelDivider()
                HifiPanelButton(
                    icon = Icons.Filled.Add,
                    label = "담기",
                    active = false,
                    onClick = { onAddToPlaylist(track) }
                )
                PanelDivider()
                HifiPanelButton(
                    icon = Icons.Filled.Lyrics,
                    label = "가사",
                    active = showLyrics,
                    onClick = { showLyrics = !showLyrics }
                )
                PanelDivider()
                HifiPanelButton(
                    icon = Icons.Filled.Settings,
                    label = "설정",
                    active = showSettings,
                    onClick = { showSettings = !showSettings }
                )
            }
            if (!showLyrics && !showSettings) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "🚗 드라이브 모드",
                    fontSize = 11.sp,
                    color = HifiMuted,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clickable(onClick = onOpenDriveMode)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // ── v10: 하이파이 EQ · 취침 타이머 바로 열기 ───────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HifiMetalButton(
                    onClick = { showEq = true },
                    modifier = Modifier.weight(1f),
                    height = 36.dp,
                    horizontalPadding = 10.dp
                ) {
                    Text(
                        text = if (vm.eqEnabled) "🎛 EQ · ${vm.currentEqPreset.label}" else "🎛 하이파이 EQ",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (vm.eqEnabled) GoldBright else HifiIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HifiMetalButton(
                    onClick = { showSleepTimer = true },
                    modifier = Modifier.weight(1f),
                    height = 36.dp,
                    horizontalPadding = 10.dp
                ) {
                    Text(
                        text = if (vm.sleepTimerActive) {
                            "🌙 ${com.ssdaudio.android.core.SleepTimer.formatCountdown(vm.sleepTimerRemainingMs)}"
                        } else {
                            "🌙 취침 타이머"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (vm.sleepTimerActive) GoldBright else HifiIvory,
                        maxLines = 1
                    )
                }
            }

            if (showLyrics) {
                Spacer(Modifier.height(10.dp))
                FullPlayerLyrics(vm = vm, track = track)
            }
            if (showSettings) {
                Spacer(Modifier.height(8.dp))
                GoldHairline(Modifier.fillMaxWidth())
                PlaybackSettingsSection(vm)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "🚗 드라이브 모드",
                    fontSize = 11.sp,
                    color = HifiMuted,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clickable(onClick = onOpenDriveMode)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }

    if (showEq) {
        EqDialog(vm = vm, onDismiss = { showEq = false })
    }
    if (showSleepTimer) {
        SleepTimerDialog(vm = vm, onDismiss = { showSleepTimer = false })
    }
}

private fun isHiResExt(ext: String): Boolean {
    val up = ext.uppercase(Locale.US)
    return up == "FLAC" || up == "WAV" || up == "ALAC" || up == "AIFF"
}

/**
 * Hi-Fi 턴테이블 감성 원형 다이얼.
 * 270° 눈금(54틱, 6틱마다 주눈금) + 샴페인 골드 진행 아크/노브 + 알루미늄 원판(선반 가공 동심원).
 * 좌우 드래그 또는 탭으로 시크한다.
 */
@Composable
private fun HifiDial(
    fraction: Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var dragBase by remember { mutableStateOf(fraction) }
    val shown = if (dragging) dragBase else fraction

    Canvas(
        modifier = modifier
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val dx = offset.x - cx
                    val dy = offset.y - cy
                    // 12시 방향이 0, 시계 방향 각도 → 135°~405°(270°) 범위를 0~1 로 매핑
                    var deg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    if (deg < 0f) deg += 360f
                    // 시작 각도 135° 기준 상대 각도
                    var rel = deg - 135f
                    if (rel < 0f) rel += 360f
                    val f = (rel / 270f).coerceIn(0f, 1f)
                    dragBase = f
                    onSeek(f)
                    onSeekFinished()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragBase = fraction
                        dragging = true
                    },
                    onDragEnd = {
                        dragging = false
                        onSeekFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onSeekFinished()
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        dragBase = (dragBase + dragAmount / (width * 0.9f)).coerceIn(0f, 1f)
                        onSeek(dragBase)
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val outerR = minOf(w, h) / 2f
        val tickOuter = outerR * 0.98f
        val tickInnerMajor = outerR * 0.855f
        val tickInnerMinor = outerR * 0.91f
        val arcR = outerR * 0.82f
        val discR = outerR * 0.63f
        val startAngle = 135f
        val sweepTotal = 270f
        val f = shown.coerceIn(0f, 1f)

        // 1) 아날로그 눈금
        val tickCount = 54
        for (i in 0..tickCount) {
            val t = i / tickCount.toFloat()
            val angle = Math.toRadians((startAngle + sweepTotal * t).toDouble())
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            val isMajor = i % 6 == 0
            val inner = if (isMajor) tickInnerMajor else tickInnerMinor
            val passed = t <= f
            drawLine(
                color = when {
                    passed -> GoldBright
                    isMajor -> HifiMuted.copy(alpha = 0.8f)
                    else -> HifiMuted.copy(alpha = 0.42f)
                },
                start = Offset(cx + cosA * inner, cy + sinA * inner),
                end = Offset(cx + cosA * tickOuter, cy + sinA * tickOuter),
                strokeWidth = if (isMajor) 2.2f else 1.1f,
                cap = StrokeCap.Round
            )
        }

        // 2) 진행 아크 (트랙 + 골드 글로우 + 골드 아크)
        val arcTopLeft = Offset(cx - arcR, cy - arcR)
        val arcSize = Size(arcR * 2f, arcR * 2f)
        drawArc(
            color = HifiBorder.copy(alpha = 0.65f),
            startAngle = startAngle,
            sweepAngle = sweepTotal,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
        if (f > 0f) {
            drawArc(
                color = ChampagneGold.copy(alpha = 0.22f),
                startAngle = startAngle,
                sweepAngle = sweepTotal * f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = GoldBright,
                startAngle = startAngle,
                sweepAngle = sweepTotal * f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            // 3) 아크 끝 골드 노브
            val endRad = Math.toRadians((startAngle + sweepTotal * f).toDouble())
            val knob = Offset(
                cx + cos(endRad).toFloat() * arcR,
                cy + sin(endRad).toFloat() * arcR
            )
            drawCircle(color = ChampagneGold.copy(alpha = 0.35f), radius = 8.dp.toPx(), center = knob)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(GoldBright, ChampagneGold, GoldDeep),
                    center = knob,
                    radius = 5.dp.toPx()
                ),
                radius = 5.dp.toPx(),
                center = knob
            )
        }

        // 4) 알루미늄 원판: 베벨 그림자 → 방사형 금속 그라데이션 → 선반 가공 동심원
        drawCircle(color = Color(0xFF0B0C0E), radius = discR + 4.dp.toPx(), center = Offset(cx, cy))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF5D6169),
                    Color(0xFF34373D),
                    Color(0xFF1D1E22),
                    Color(0xFF2B2D32)
                ),
                center = Offset(cx - discR * 0.28f, cy - discR * 0.32f),
                radius = discR * 1.45f
            ),
            radius = discR,
            center = Offset(cx, cy)
        )
        val rings = 22
        for (i in 1..rings) {
            val rr = discR * i / rings
            drawCircle(
                color = if (i % 2 == 0) Color.White.copy(alpha = 0.035f) else Color.Black.copy(alpha = 0.09f),
                radius = rr,
                center = Offset(cx, cy),
                style = Stroke(width = 1f)
            )
        }
        // 5) 금속 광택(스윕 그라데이션) + 베벨 테두리
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.10f),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = Offset(cx, cy)
            ),
            radius = discR * 0.97f,
            center = Offset(cx, cy)
        )
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFF6E727B),
                    Color(0xFF23252A),
                    Color(0xFF8F949D),
                    Color(0xFF1B1C20),
                    Color(0xFF6E727B)
                ),
                center = Offset(cx, cy)
            ),
            radius = discR,
            center = Offset(cx, cy),
            style = Stroke(width = 2.5.dp.toPx())
        )
        drawCircle(
            color = ChampagneSoft.copy(alpha = 0.55f),
            radius = discR + 1.2.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 1f)
        )
        // 6) 중앙 캡
        val capR = discR * 0.27f
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF4E525A), Color(0xFF1F2125))
            ),
            radius = capR,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = GoldBright.copy(alpha = 0.55f),
            radius = capR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(color = GoldBright, radius = capR * 0.16f, center = Offset(cx, cy))
    }
}

@Composable
private fun HifiCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MetalButtonBrush)
            .border(1.dp, goldBezelBrush(0.7f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = HifiIvory,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun HifiPlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(84.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(Color(0xFF0D0E10))
                .border(2.2.dp, GoldBezelBrush, CircleShape)
        )
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF50545C), Color(0xFF26282D), Color(0xFF141518))
                    )
                )
                .border(1.dp, ChampagneSoft.copy(alpha = 0.42f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "일시정지" else "재생",
                tint = GoldBright,
                modifier = Modifier.size(38.dp)
            )
        }
    }
}

@Composable
private fun RowScope.HifiPanelButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    activeTint: Color = GoldBright
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeTint else HifiMuted,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) activeTint else HifiMuted
        )
    }
}

@Composable
private fun PanelDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(30.dp)
            .background(HifiBorder)
    )
}

@Composable
private fun FullPlayerLyrics(vm: PlayerViewModel, track: TrackItem) {
    val lines = vm.lrcLinesByTrack[track.id].orEmpty()
    if (lines.isEmpty()) {
        Text(
            "이 곡과 매칭되는 가사가 없습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = HifiMuted,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.activeLyricIndex, lines) {
        val idx = vm.activeLyricIndex
        if (idx in lines.indices) {
            val viewportHeight = listState.layoutInfo.viewportSize.height
            val centerOffset = if (viewportHeight > 0) -(viewportHeight / 2 - 24) else 0
            listState.animateScrollToItem(idx, centerOffset)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(lines) { idx, line ->
            val active = idx == vm.activeLyricIndex
            Text(
                text = line.text,
                fontSize = if (active) 17.sp else 14.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = if (active) GoldBright else HifiMuted.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val offset = vm.lrcOffsets[track.id] ?: 0.0
                        val targetSeconds = (line.time - offset).coerceAtLeast(0.0)
                        vm.seekTo((targetSeconds * 1000.0).toLong())
                    }
                    .padding(vertical = 2.dp)
            )
        }
    }
}
