package com.ssdaudio.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel
import java.util.Locale

@Composable
fun MiniPlayerBar(
    vm: PlayerViewModel,
    onAddToPlaylist: (TrackItem) -> Unit = {},
    onOpenDriveMode: () -> Unit = {}
) {
    val duration = vm.durationMs
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var showFullPlayer by remember { mutableStateOf(false) }

    val currentFraction = if (duration > 0) {
        (vm.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    } else 0f
    val shownFraction = dragFraction ?: currentFraction
    val shownPositionMs = if (dragFraction != null && duration > 0) {
        (dragFraction!! * duration).toLong()
    } else vm.positionMs

    // 브러시드 건메탈 하단 패널 + 금색 헤어라인
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF2B2D33), Color(0xFF202227), Color(0xFF15161A))
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        GoldHairline(Modifier.fillMaxWidth())
        Spacer(Modifier.height(2.dp))

        // 아날로그 눈금 진행 바 + 현재/전체 시간
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatTime(shownPositionMs),
                fontSize = 10.sp,
                color = ChampagneSoft,
                fontWeight = FontWeight.Medium
            )
            HifiProgressBar(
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
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            )
            Text(
                text = formatTime(duration),
                fontSize = 10.sp,
                color = HifiMuted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 앨범커버·곡 제목 영역을 누르면 풀스크린 Hi-Fi 플레이어가 열린다.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showFullPlayer = true }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val artwork = vm.currentArtwork
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .border(1.dp, GoldBezelBrush, RoundedCornerShape(9.dp))
                        .padding(2.dp)
                ) {
                    if (artwork != null) {
                        Image(
                            bitmap = artwork,
                            contentDescription = "앨범 커버",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(MetalButtonBrush),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = "앨범 커버 없음",
                                tint = ChampagneSoft,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        VuMeterBars(
                            active = vm.isPlaying,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(
                            text = vm.currentTrack?.title ?: "재생 중인 곡 없음",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = HifiIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = vm.currentTrack?.let { t ->
                            if (!t.artist.isNullOrBlank()) t.artist else t.folderPath
                        } ?: "SSD Audio",
                        style = MaterialTheme.typography.labelSmall,
                        color = HifiMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = { vm.toggleShuffle() }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Filled.Shuffle,
                    contentDescription = if (vm.shuffle) "셔플 끄기" else "셔플 켜기",
                    tint = if (vm.shuffle) GoldBright else HifiMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = { vm.playPrevious() }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = "이전 곡",
                    tint = HifiIvory,
                    modifier = Modifier.size(23.dp)
                )
            }
            // 골드 베벨 원형 재생 버튼
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MetalButtonBrush)
                    .border(1.5.dp, GoldBezelBrush, CircleShape)
                    .clickable { vm.togglePlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (vm.isPlaying) "일시정지" else "재생",
                    tint = GoldBright,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = { vm.playNext() }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = "다음 곡",
                    tint = HifiIvory,
                    modifier = Modifier.size(23.dp)
                )
            }
            IconButton(onClick = { vm.cycleRepeat() }, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (vm.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = when (vm.repeatMode) {
                        RepeatMode.OFF -> "반복 끔"
                        RepeatMode.ALL -> "전체 반복"
                        RepeatMode.ONE -> "한 곡 반복"
                    },
                    tint = if (vm.repeatMode == RepeatMode.OFF) HifiMuted else GoldBright,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (showFullPlayer) {
        FullPlayerSheet(
            vm = vm,
            onDismiss = { showFullPlayer = false },
            onAddToPlaylist = { track ->
                showFullPlayer = false
                onAddToPlaylist(track)
            },
            onOpenDriveMode = {
                showFullPlayer = false
                onOpenDriveMode()
            }
        )
    }
}

internal fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
