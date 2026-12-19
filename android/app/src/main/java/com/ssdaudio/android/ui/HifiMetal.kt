package com.ssdaudio.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// ── 브러시드 다크 메탈 · 샴페인 골드 추가 팔레트 ───────────────────────────
val MetalHi = Color(0xFF5C6068)          // 브러시드 하이라이트
val MetalMid = Color(0xFF2C2E34)         // 메탈 중간톤
val MetalLow = Color(0xFF17181B)         // 메탈 어두운톤
val GoldBright = Color(0xFFF1D77E)       // 밝은 샴페인 골드 하이라이트
val GoldDeep = Color(0xFF8A6B20)         // 골드 음영
val GoldInk = Color(0xFF1A1508)          // 골드 버튼 위 글자(먹색)
val MetalTrack = Color(0xFF3A3C42)       // 아날로그 눈금 트랙

/** 겹겹의 골드 베젤(테두리) 브러시 */
val GoldBezelBrush = Brush.linearGradient(
    listOf(GoldBright, ChampagneSoft, GoldDeep, HifiBorder, ChampagneGold, GoldDeep)
)

/** 알파를 적용한 골드 베젤 브러시 */
fun goldBezelBrush(alpha: Float): Brush = Brush.linearGradient(
    listOf(
        GoldBright.copy(alpha = alpha),
        ChampagneSoft.copy(alpha = alpha),
        GoldDeep.copy(alpha = alpha),
        HifiBorder.copy(alpha = alpha),
        ChampagneGold.copy(alpha = alpha)
    )
)

/** 골드 메탈 버튼 표면 (위→아래 하이라이트) */
val GoldButtonBrush = Brush.verticalGradient(
    listOf(GoldBright, ChampagneGold, Color(0xFF9A7A28))
)

/** 브러시드 건메탈 패널 표면 */
val MetalPanelBrush = Brush.verticalGradient(
    listOf(Color(0xFF2B2D33), Color(0xFF212329), Color(0xFF16171A))
)

/** 어두운 금속 버튼/원판 표면 */
val MetalButtonBrush = Brush.verticalGradient(
    listOf(Color(0xFF383B43), Color(0xFF202227), Color(0xFF131417))
)

/** 가운데가 밝고 가장자리가 어두운 알루미늄 원판 표면 */
val MetalDiscBrush = Brush.verticalGradient(
    listOf(Color(0xFF474A52), Color(0xFF27292E), Color(0xFF33363C), Color(0xFF191A1E))
)

/** 브러시드 금속 패널 배경 + 골드 헤어라인 테두리 */
fun Modifier.hifiMetalPanel(shape: Shape = RoundedCornerShape(14.dp)): Modifier = this
    .clip(shape)
    .background(MetalPanelBrush)
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            listOf(ChampagneSoft.copy(alpha = 0.55f), HifiBorder, Color(0xFF0C0D0F))
        ),
        shape = shape
    )

/**
 * 화면 전체 배경: 딥 차콜 위에 세로 브러시드 메탈 스트리크와 은은한 골드 톱라이트.
 * 브러시드 알루미늄 패널 질감을 저렴한 drawBehind 로 표현한다.
 */
@Composable
fun HifiBackdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF1B1C20), Color(0xFF121214), Color(0xFF0D0E10))
                    )
                )
                // 세로 브러시드 메탈 스트리크 (결정적 의사난수)
                val stripes = 110
                for (i in 0 until stripes) {
                    val h = ((i * 73 + 19) % 101) / 100f
                    val x = size.width * ((i * 37 + 11) % 113) / 113f
                    val alpha = 0.025f + h * 0.045f
                    drawLine(
                        color = if (i % 3 == 0) MetalHi.copy(alpha = alpha) else Color.Black.copy(alpha = alpha * 1.4f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = if (i % 5 == 0) 2f else 1f
                    )
                }
                // 상단 은은한 샴페인 골드 톱라이트
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(ChampagneGold.copy(alpha = 0.07f), Color.Transparent),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.95f
                    )
                )
            }
    ) {
        content()
    }
}

/** 골드 그라데이션 메탈 버튼 (전체 재생 등 주 동작) */
@Composable
fun HifiGoldButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    horizontalPadding: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(shape)
            .background(GoldButtonBrush)
            .border(1.dp, GoldBezelBrush, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content
    )
}

/** 브러시드 건메탈 + 골드 헤어라인 보조 버튼 (셔플 재생 등) */
@Composable
fun HifiMetalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    horizontalPadding: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(shape)
            .background(MetalButtonBrush)
            .border(1.dp, goldBezelBrush(0.72f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content
    )
}

/** 스마트 믹스 필터용 메탈릭 캡슐 칩 */
@Composable
fun HifiFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) Brush.verticalGradient(listOf(Color(0xFF40361F), Color(0xFF241E12)))
                else MetalButtonBrush
            )
            .border(
                width = 1.dp,
                brush = if (selected) GoldBezelBrush
                else Brush.verticalGradient(listOf(HifiBorder, HifiBorderSoft)),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) GoldBright else HifiMuted
        )
    }
}

/**
 * 아날로그 눈금이 있는 진행 바.
 * 손가락 탭/드래그로 원하는 위치로 시크한다. (track 이 비어 있으면 비활성)
 */
@Composable
fun HifiProgressBar(
    fraction: Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSeekFinished: () -> Unit = {},
    barHeight: Dp = 22.dp,
    showTicks: Boolean = true
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    Box(
        modifier = modifier
            .height(barHeight)
            .onGloballyPositioned { coords ->
                val w = coords.size.width.toFloat()
                if (w > 1f) widthPx = w
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                    onSeekFinished()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onSeekFinished() },
                    onDragCancel = { onSeekFinished() },
                    onHorizontalDrag = { change, _ ->
                        onSeek((change.position.x / widthPx).coerceIn(0f, 1f))
                    }
                )
            }
            .drawBehind {
                val cy = size.height / 2f
                val trackH = 3.dp.toPx()
                val frac = fraction.coerceIn(0f, 1f)
                if (showTicks) {
                    val ticks = 28
                    for (i in 0..ticks) {
                        val x = size.width * i / ticks
                        val tickHalf = if (i % 7 == 0) 4.5.dp.toPx() else 2.dp.toPx()
                        drawLine(
                            color = HifiBorder.copy(alpha = 0.75f),
                            start = Offset(x, cy - tickHalf),
                            end = Offset(x, cy + tickHalf),
                            strokeWidth = 1f
                        )
                    }
                }
                drawLine(
                    color = MetalTrack,
                    start = Offset(0f, cy),
                    end = Offset(size.width, cy),
                    strokeWidth = trackH,
                    cap = StrokeCap.Round
                )
                val fx = size.width * frac
                if (fx > 0f) {
                    drawLine(
                        color = ChampagneGold.copy(alpha = 0.22f),
                        start = Offset(0f, cy),
                        end = Offset(fx, cy),
                        strokeWidth = trackH * 2.6f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = GoldBright,
                        start = Offset(0f, cy),
                        end = Offset(fx, cy),
                        strokeWidth = trackH,
                        cap = StrokeCap.Round
                    )
                }
                // 골드 노브
                drawCircle(
                    color = Color(0xFF121317),
                    radius = 5.5.dp.toPx(),
                    center = Offset(fx, cy)
                )
                drawCircle(
                    color = GoldBright,
                    radius = 3.2.dp.toPx(),
                    center = Offset(fx, cy)
                )
                drawCircle(
                    color = GoldDeep,
                    radius = 5.5.dp.toPx(),
                    center = Offset(fx, cy),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
    )
}

/** 재생 중일 때 움직이는 미니 VU 미터 (브리핑용 4-bar) */
@Composable
fun VuMeterBars(
    active: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 4,
    barWidth: Dp = 2.5.dp,
    maxHeight: Dp = 14.dp,
    tint: Color = ChampagneGold
) {
    val transition = rememberInfiniteTransition(label = "vu_meter")
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (i in 0 until barCount) {
            val heightDp = if (active) {
                val animated by transition.animateFloat(
                    initialValue = 0.25f + (i % 3) * 0.18f,
                    targetValue = 0.95f - (i % 2) * 0.22f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 380 + i * 140, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "vu_bar_$i"
                )
                maxHeight * animated
            } else {
                maxHeight * 0.2f
            }
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(heightDp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(tint.copy(alpha = if (active) 0.9f else 0.35f))
            )
        }
    }
}

/** 큰 숫자/통계 표시용 골드 장식 구분선 */
@Composable
fun GoldHairline(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, ChampagneSoft.copy(alpha = 0.7f), ChampagneGold, ChampagneSoft.copy(alpha = 0.7f), Color.Transparent)
                )
            )
    )
}

/** 오래된 dp 반올림 헬퍼 (Canvas 텍스트 정렬 등에 사용) */
internal fun Dp.toPxRounded(density: Float): Int = (value * density).roundToInt()
