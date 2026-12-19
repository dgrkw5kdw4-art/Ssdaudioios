package com.ssdaudio.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.TrackItem

@Composable
fun LrcBadge() {
    Text(
        text = "LRC",
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = ChampagneSoft,
        modifier = Modifier
            .background(BadgeGoldDim, RoundedCornerShape(4.dp))
            .clip(RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

/** 골드 틱 + 헤어라인이 있는 하이파이 섹션 헤더 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(GoldButtonBrush)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = GoldSectionLabel,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(ChampagneSoft.copy(alpha = 0.4f), Color.Transparent)
                    )
                )
        )
    }
}

/** 전체 재생(골드 메탈) · 셔플 재생(브러시드 건메탈) 버튼 행 */
@Composable
fun PlayShuffleButtons(
    tracks: List<TrackItem>,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit
) {
    val enabled = tracks.isNotEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
    ) {
        HifiGoldButton(
            onClick = onPlayAll,
            enabled = enabled,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = GoldInk,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text("전체 재생", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GoldInk)
        }
        HifiMetalButton(
            onClick = onShufflePlay,
            enabled = enabled,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                Icons.Filled.Shuffle,
                contentDescription = null,
                tint = ChampagneGold,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text("셔플 재생", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = HifiIvory)
        }
    }
}

@Composable
fun TrackRow(
    track: TrackItem,
    isCurrent: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    canMoveUp: Boolean = true,
    canMoveDown: Boolean = true,
    /** 플레이리스트 순서 변경용 ≡ 드래그 핸들에 붙일 modifier (null 이면 핸들 미표시) */
    dragHandleModifier: Modifier? = null
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isCurrent) {
                Box(
                    Modifier
                        .padding(end = 7.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(GoldBright)
                )
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) ChampagneGold else HifiIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.lrcUri != null) {
                        Spacer(Modifier.width(6.dp))
                        LrcBadge()
                    }
                }
                Text(
                    text = if (!track.artist.isNullOrBlank()) {
                        "${track.artist} · ${track.ext} · ${track.folderPath}"
                    } else {
                        "${track.ext} · ${track.folderPath}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (dragHandleModifier != null) {
                Icon(
                    imageVector = Icons.Filled.DragHandle,
                    contentDescription = "드래그해서 순서 변경",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = dragHandleModifier.size(32.dp)
                )
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (isFavorite) "즐겨찾기 해제" else "즐겨찾기",
                    tint = if (isFavorite) RoseGold else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
            if (onAddToPlaylist != null) {
                IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "플레이리스트에 담기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onMoveUp != null) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowUp,
                        contentDescription = "위로 이동",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onMoveDown != null) {
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "아래로 이동",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "플레이리스트에서 삭제",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HorizontalDivider(
            color = HifiBorderSoft.copy(alpha = 0.55f),
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
fun FolderNodeRow(node: FolderNode, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = ChampagneGold,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HifiIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (node.children.isNotEmpty()) {
                    Text(
                        text = "직속 ${node.directTrackCount}곡 · 하위 포함 ${node.trackCount}곡",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "${node.trackCount}곡",
                style = MaterialTheme.typography.labelMedium,
                color = ChampagneSoft
            )
            Spacer(Modifier.width(4.dp))
            Text("›", color = ChampagneGold.copy(alpha = 0.8f), fontSize = 18.sp)
        }
        HorizontalDivider(
            color = HifiBorderSoft.copy(alpha = 0.55f),
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}
