package com.ssdaudio.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.player.PlayerViewModel
import java.util.Locale

@Composable
fun MiniPlayerBar(vm: PlayerViewModel) {
    val duration = vm.durationMs
    var dragFraction by remember { mutableStateOf<Float?>(null) }

    val currentFraction = if (duration > 0) {
        (vm.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    } else 0f
    val shownFraction = dragFraction ?: currentFraction
    val shownPositionMs = if (dragFraction != null && duration > 0) {
        (dragFraction!! * duration).toLong()
    } else vm.positionMs

    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatTime(shownPositionMs),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = shownFraction,
                    onValueChange = { dragFraction = it },
                    onValueChangeFinished = {
                        val fraction = dragFraction
                        if (fraction != null && duration > 0) {
                            vm.seekTo((fraction * duration).toLong())
                        }
                        dragFraction = null
                    },
                    enabled = duration > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = IndigoAccent,
                        activeTrackColor = IndigoAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
                Text(
                    text = formatTime(duration),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = vm.currentTrack?.title ?: "재생 중인 곡 없음",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = vm.currentTrack?.folderPath ?: "SSD Audio",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = { vm.toggleShuffle() }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = if (vm.shuffle) "셔플 끄기" else "셔플 켜기",
                        tint = if (vm.shuffle) IndigoAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = { vm.playPrevious() }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "이전 곡",
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = { vm.togglePlayPause() }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (vm.isPlaying) "일시정지" else "재생",
                        tint = IndigoAccent,
                        modifier = Modifier.size(32.dp)
                    )
                }
                IconButton(onClick = { vm.playNext() }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "다음 곡",
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = { vm.cycleRepeat() }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (vm.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (vm.repeatMode) {
                            RepeatMode.OFF -> "반복 끔"
                            RepeatMode.ALL -> "전체 반복"
                            RepeatMode.ONE -> "한 곡 반복"
                        },
                        tint = if (vm.repeatMode == RepeatMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else IndigoAccent,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
