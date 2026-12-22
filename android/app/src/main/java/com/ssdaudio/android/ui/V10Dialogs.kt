package com.ssdaudio.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ssdaudio.android.core.EqPresets
import com.ssdaudio.android.core.FolderNode
import com.ssdaudio.android.core.SleepTimer
import com.ssdaudio.android.core.SleepTimerMode
import com.ssdaudio.android.player.PlayerViewModel

/** v10 다이얼로그 공통 배경: 브러시드 다크 메탈 + 골드 베젤 */
@Composable
private fun MetalDialogFrame(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF262930), Color(0xFF1A1C21), Color(0xFF121317))
                    )
                )
                .border(1.dp, goldBezelBrush(0.75f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun DialogHeader(title: String, subtitle: String?, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = ChampagneGold,
                letterSpacing = 0.5.sp
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 10.sp,
                    color = HifiMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "닫기",
                tint = HifiSilver,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    GoldHairline(Modifier.fillMaxWidth())
}

// ── 하이파이 EQ (골드 메탈 슬라이더 · 프리셋) ────────────────────────────────

@Composable
fun EqDialog(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val bands = vm.eqBands
    val preset = vm.currentEqPreset
    MetalDialogFrame(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            DialogHeader(
                title = "HIFI EQ",
                subtitle = if (vm.eqStatus.isNotBlank()) vm.eqStatus else "5밴드 그래픽 이퀄라이저",
                onDismiss = onDismiss
            )
            Spacer(Modifier.height(8.dp))

            // 켜기/끄기 토글
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Tune,
                    contentDescription = null,
                    tint = if (vm.eqEnabled) GoldBright else HifiMuted,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "이퀄라이저",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HifiIvory
                    )
                    Text(
                        if (vm.eqEnabled) "켜짐 · ${preset.label}" else "꺼짐 · 켜면 선택한 프리셋이 적용됩니다",
                        fontSize = 10.sp,
                        color = HifiMuted
                    )
                }
                Switch(
                    checked = vm.eqEnabled,
                    onCheckedChange = { vm.updateEqEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = GoldInk,
                        checkedTrackColor = ChampagneGold,
                        uncheckedThumbColor = HifiMuted,
                        uncheckedTrackColor = HifiBorder,
                        uncheckedBorderColor = HifiBorder
                    )
                )
            }
            Spacer(Modifier.height(8.dp))

            // 프리셋 칩 (Flat · 보컬 · 베이스 · 차량용(K8) · 재즈 · 락 · 사용자 커스텀)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EqPresets.PRESETS.forEach { p ->
                    HifiFilterChip(
                        label = p.label,
                        selected = vm.eqPresetKey == p.key,
                        onClick = { vm.selectEqPreset(p.key) }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // 세로 골드 슬라이더 5밴드
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF15171B))
                    .border(1.dp, HifiBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                for (i in 0 until EqPresets.BAND_COUNT) {
                    val db = bands.getOrElse(i) { 0f }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = EqPresets.formatDb(db),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (db > 0f) GoldBright else if (db < 0f) RoseGold else HifiSilver,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(180.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Slider(
                                value = db.coerceIn(EqPresets.MIN_DB, EqPresets.MAX_DB),
                                onValueChange = { vm.updateEqBand(i, it) },
                                valueRange = EqPresets.MIN_DB..EqPresets.MAX_DB,
                                steps = 23, // 1dB 단위 (-12 ~ +12)
                                modifier = Modifier
                                    .width(180.dp)
                                    .graphicsLayer(rotationZ = 270f),
                                colors = SliderDefaults.colors(
                                    thumbColor = GoldBright,
                                    activeTrackColor = ChampagneGold,
                                    inactiveTrackColor = MetalTrack,
                                    activeTickColor = GoldDeep,
                                    inactiveTickColor = HifiBorder
                                )
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = EqPresets.BAND_LABELS[i],
                            fontSize = 10.sp,
                            color = ChampagneSoft,
                            maxLines = 1,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "슬라이더를 움직이면 '사용자 커스텀'으로 저장됩니다",
                    fontSize = 9.sp,
                    color = HifiMuted,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.resetCustomEq() }) {
                    Text("커스텀 초기화", color = ChampagneSoft, fontSize = 12.sp)
                }
            }
            HifiGoldButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                height = 40.dp
            ) {
                Text("완료", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GoldInk)
            }
        }
    }
}

// ── 취침 타이머 (15·30·45·60분 · 현재 곡 끝 · 해제) ───────────────────────────

@Composable
fun SleepTimerDialog(vm: PlayerViewModel, onDismiss: () -> Unit) {
    val active = vm.sleepTimerMode
    val remaining = vm.sleepTimerRemainingMs
    MetalDialogFrame(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            DialogHeader(
                title = "🌙 취침 타이머",
                subtitle = "종료 전 마지막 10초 동안 볼륨이 서서히 줄어들고 일시정지합니다",
                onDismiss = onDismiss
            )
            Spacer(Modifier.height(10.dp))

            // 현재 상태 / 카운트다운
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF14161A))
                    .border(1.dp, HifiBorder, RoundedCornerShape(12.dp))
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (active != null) {
                    Text(
                        text = SleepTimer.formatCountdown(remaining),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = GoldBright,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = when (active) {
                            SleepTimerMode.MINUTES -> "남은 시간 후 일시정지 · 마지막 10초 페이드아웃"
                            SleepTimerMode.END_OF_TRACK -> "현재 곡이 끝나면 일시정지 · 마지막 10초 페이드아웃"
                        },
                        fontSize = 10.sp,
                        color = ChampagneSoft,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        text = "타이머 꺼짐",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = HifiMuted
                    )
                    Text(
                        text = "아래에서 시간을 선택하세요",
                        fontSize = 10.sp,
                        color = HifiMuted
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // 15 · 30 · 45 · 60분 (2×2)
            for (row in SleepTimer.MINUTE_OPTIONS.chunked(2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (minutes in row) {
                        val selected = active == SleepTimerMode.MINUTES &&
                            remaining in (minutes * 60_000L - 60_000L)..(minutes * 60_000L + 60_000L)
                        SleepOptionButton(
                            label = "${minutes}분",
                            selected = selected,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.startSleepTimerMinutes(minutes) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            SleepOptionButton(
                label = "🎵 현재 곡 끝",
                selected = active == SleepTimerMode.END_OF_TRACK,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.startSleepTimerEndOfTrack() }
            )
            Spacer(Modifier.height(6.dp))
            SleepOptionButton(
                label = "해제",
                selected = false,
                enabled = active != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = { vm.cancelSleepTimer() }
            )
            Spacer(Modifier.height(10.dp))
            HifiGoldButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                height = 40.dp
            ) {
                Text("닫기", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GoldInk)
            }
        }
    }
}

@Composable
private fun SleepOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(
                when {
                    selected -> Brush.verticalGradient(listOf(Color(0xFF40361F), Color(0xFF241E12)))
                    else -> MetalButtonBrush
                }
            )
            .border(
                width = 1.dp,
                brush = if (selected) GoldBezelBrush else Brush.verticalGradient(listOf(HifiBorder, HifiBorderSoft)),
                shape = shape
            )
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = when {
                !enabled -> HifiMuted.copy(alpha = 0.45f)
                selected -> GoldBright
                else -> HifiIvory
            }
        )
    }
}

// ── "오늘의 숨은 폴더" 랜덤 추천 버튼 (폴더 탭 상단) ─────────────────────────

@Composable
fun HiddenFolderRecommendCard(
    vm: PlayerViewModel,
    onOpenFolder: (FolderNode) -> Unit
) {
    val version = vm.folderStatsVersion
    val unplayed = remember(vm.libraryVersion, version) { vm.unplayedFolderCount() }
    val totalFolders = vm.folderTree.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2A2D33), Color(0xFF191B1F))))
            .border(1.dp, goldBezelBrush(0.35f), RoundedCornerShape(10.dp))
            .clickable {
                val node = vm.recommendHiddenFolder()
                if (node != null) onOpenFolder(node)
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "🎲",
            fontSize = 16.sp,
            color = GoldBright
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "숨은 폴더",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = GoldBright
            )
            Text(
                text = when {
                    totalFolders == 0 -> "추천할 폴더가 없습니다"
                    unplayed > 0 -> "안 들어본 폴더 ${unplayed}개 중 랜덤 추천"
                    else -> "모두 들어봤어요 · 가장 오래된 폴더에서 랜덤 추천"
                },
                fontSize = 10.sp,
                color = HifiMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "뽑기 ›",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = ChampagneSoft
        )
    }
}
