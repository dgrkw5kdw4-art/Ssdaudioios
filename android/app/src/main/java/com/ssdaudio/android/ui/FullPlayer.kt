package com.ssdaudio.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.RepeatMode
import com.ssdaudio.android.core.TrackItem
import com.ssdaudio.android.player.PlayerViewModel

/**
 * 풀스크린 재생 화면 (미니 플레이어의 앨범커버·제목 영역을 탭하면 열린다).
 * 큰 앨범 커버, 곡 정보, 시크바, 큰 컨트롤, 즐겨찾기·플레이리스트 담기·가사 보기를 제공한다.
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
    val track = vm.currentTrack

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HifiGunmetal
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.size(76.dp))
                Text(
                    "재생 중",
                    style = MaterialTheme.typography.labelLarge,
                    color = ChampagneSoft,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = onOpenDriveMode) {
                    Text("🚗 드라이브", fontSize = 12.sp, color = ChampagneGold, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))

            if (track == null) {
                Box(
                    modifier = Modifier
                        .size(240.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(84.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "재생 중인 곡이 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            // 큰 앨범 커버 (없으면 음표 플레이스홀더) — 얇은 골드/메탈릭 베젤 프레임
            val artwork = vm.currentArtwork
            val bezelBrush = Brush.linearGradient(
                listOf(ChampagneGold, HifiBorder, ChampagneSoft, HifiBorder, ChampagneGold)
            )
            Box(
                modifier = Modifier
                    .border(1.dp, bezelBrush, RoundedCornerShape(22.dp))
                    .padding(5.dp)
            ) {
                if (artwork != null) {
                    Image(
                        bitmap = artwork,
                        contentDescription = "앨범 커버",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(250.dp)
                            .clip(RoundedCornerShape(18.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(250.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(HifiBrushed),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = "앨범 커버 없음",
                            tint = HifiMuted,
                            modifier = Modifier.size(84.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            Text(
                text = track.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = HifiIvory,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = track.artist ?: "알 수 없는 가수",
                style = MaterialTheme.typography.bodyMedium,
                color = HifiMuted,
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
            Spacer(Modifier.height(8.dp))
            FormatBadge(track.ext)
            Spacer(Modifier.height(12.dp))

            // 시크바 + 현재/전체 시간
            val duration = vm.durationMs
            var dragFraction by remember { mutableStateOf<Float?>(null) }
            val currentFraction = if (duration > 0) (vm.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val shownFraction = dragFraction ?: currentFraction
            val shownPositionMs = if (dragFraction != null && duration > 0) {
                (dragFraction!! * duration).toLong()
            } else vm.positionMs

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
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatTime(shownPositionMs),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatTime(duration),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))

            // 큰 컨트롤 버튼: 셔플 · 이전 · 재생/일시정지 · 다음 · 반복
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { vm.toggleShuffle() }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = if (vm.shuffle) "셔플 끄기" else "셔플 켜기",
                        tint = if (vm.shuffle) IndigoAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
                IconButton(onClick = { vm.playPrevious() }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "이전 곡",
                        tint = HifiIvory,
                        modifier = Modifier.size(38.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .border(1.5.dp, ChampagneGold.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = { vm.togglePlayPause() }, modifier = Modifier.size(72.dp)) {
                        Icon(
                            imageVector = if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (vm.isPlaying) "일시정지" else "재생",
                            tint = ChampagneGold,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                }
                IconButton(onClick = { vm.playNext() }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "다음 곡",
                        tint = HifiIvory,
                        modifier = Modifier.size(38.dp)
                    )
                }
                IconButton(onClick = { vm.cycleRepeat() }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (vm.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (vm.repeatMode) {
                            RepeatMode.OFF -> "반복 끔"
                            RepeatMode.ALL -> "전체 반복"
                            RepeatMode.ONE -> "한 곡 반복"
                        },
                        tint = if (vm.repeatMode == RepeatMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else IndigoAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            // 즐겨찾기 · 플레이리스트 담기 · 가사 보기
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isFavorite = vm.favorites.contains(track.id)
                IconButton(onClick = { vm.toggleFavorite(track.id) }) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (isFavorite) "즐겨찾기 해제" else "즐겨찾기",
                        tint = if (isFavorite) PinkAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { onAddToPlaylist(track) }) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "플레이리스트에 담기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(
                        Icons.Filled.Lyrics,
                        contentDescription = if (showLyrics) "가사 닫기" else "가사 보기",
                        tint = if (showLyrics) IndigoAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showLyrics) {
                Spacer(Modifier.height(6.dp))
                val lines = vm.lrcLinesByTrack[track.id].orEmpty()
                if (lines.isEmpty()) {
                    Text(
                        "이 곡과 매칭되는 가사가 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HifiMuted,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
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
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(lines) { idx, line ->
                            val active = idx == vm.activeLyricIndex
                            Text(
                                text = line.text,
                                fontSize = if (active) 17.sp else 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) ChampagneGold else HifiMuted.copy(alpha = 0.75f),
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
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = HifiBorder, thickness = 1.dp)
            PlaybackSettingsSection(vm)
        }
    }
}
