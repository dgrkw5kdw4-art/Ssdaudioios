package com.ssdaudio.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ssdaudio.android.core.ScanProgress
import com.ssdaudio.android.core.ScanProgressFormat
import com.ssdaudio.android.player.PlayerViewModel
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val LedEmerald = Color(0xFF4CD38A)
private val LedAmber = Color(0xFFF2B84B)
private val LedOff = Color(0xFF4A4D55)
private val BrassDark = Color(0xFF3A2C10)
private val SegmentOff = Color(0xFF34373E)

/** 스캔 경과 시간을 0.5초마다 갱신해 반환한다. startedAtMs <= 0 이면 0. */
@Composable
internal fun rememberElapsedMs(startedAtMs: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    return if (startedAtMs <= 0L) 0L else (now - startedAtMs).coerceAtLeast(0L)
}

/**
 * 상태 LED 점.
 * - 헤더: 연결·스캔 중이면 빛나는 앰버 LED (주변에 은은한 글로우 링)
 * - 미연결: 꺼진 회색 점
 */
@Composable
fun StatusLed(
    connected: Boolean,
    scanning: Boolean,
    modifier: Modifier = Modifier,
    size: Int = 8,
    amberWhenConnected: Boolean = false,
    emeraldWhenConnected: Boolean = false
) {
    val lit = connected || scanning
    val tint = when {
        scanning -> LedAmber
        connected && emeraldWhenConnected -> LedEmerald
        connected && amberWhenConnected -> LedAmber
        connected -> LedEmerald
        else -> LedOff
    }
    Box(contentAlignment = Alignment.Center, modifier = modifier.size((size + 8).dp)) {
        if (lit) {
            Canvas(Modifier.size((size + 8).dp)) {
                val r = this.size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.12f), Color.Transparent),
                        center = Offset(r, r),
                        radius = r
                    ),
                    radius = r,
                    center = Offset(r, r)
                )
            }
        }
        Box(
            Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(
                    if (lit) Brush.radialGradient(
                        listOf(Color(0xFFFFF3C4), tint, tint.copy(alpha = 0.85f)),
                        center = Offset(size * 0.35f, size * 0.3f),
                        radius = size * 1.1f
                    ) else Brush.verticalGradient(listOf(LedOff, LedOff.copy(alpha = 0.7f)))
                )
                .border(0.5.dp, Color.Black.copy(alpha = 0.5f), CircleShape)
        )
    }
}

/** 하이파이 메탈릭 골드 스캔 진행 바 (fraction == null 이면 indeterminate 애니메이션) */
@Composable
internal fun ScanProgressTrack(
    fraction: Float?,
    modifier: Modifier = Modifier,
    height: Int = 10
) {
    val indeterminate = fraction == null
    val transition = rememberInfiniteTransition(label = "scan_track")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scan_track_sweep"
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
    ) {
        val cy = size.height / 2f
        val h = 4.dp.toPx().coerceAtMost(size.height / 2f)
        val radius = CornerRadius(h / 2f, h / 2f)
        // 오목한 트랙
        drawRoundRect(
            color = Color(0xFF0E0F12),
            topLeft = Offset(0f, cy - h / 2f),
            size = Size(size.width, h),
            cornerRadius = radius
        )
        drawRoundRect(
            color = MetalTrack.copy(alpha = 0.75f),
            topLeft = Offset(0f, cy - h / 4f),
            size = Size(size.width, h / 2f),
            cornerRadius = CornerRadius(h / 4f, h / 4f)
        )
        if (indeterminate) {
            val seg = size.width * 0.32f
            val rawStart = (size.width + seg) * sweep - seg
            val s = rawStart.coerceAtLeast(0f)
            val e = (rawStart + seg).coerceAtMost(size.width)
            if (e > s + 0.5f) {
                drawRoundRect(
                    color = GoldBright.copy(alpha = 0.22f),
                    topLeft = Offset(s, cy - h),
                    size = Size(e - s, h * 2f),
                    cornerRadius = CornerRadius(h, h)
                )
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            ChampagneGold.copy(alpha = 0.25f),
                            GoldBright,
                            ChampagneGold.copy(alpha = 0.25f)
                        ),
                        startX = s,
                        endX = e
                    ),
                    topLeft = Offset(s, cy - h / 2f),
                    size = Size(e - s, h),
                    cornerRadius = radius
                )
            }
        } else {
            val frac = fraction!!.coerceIn(0f, 1f)
            val e = size.width * frac
            if (e > 0.5f) {
                // 빛나는 글로우
                drawRoundRect(
                    color = ChampagneGold.copy(alpha = 0.22f),
                    topLeft = Offset(0f, cy - h),
                    size = Size(e, h * 2f),
                    cornerRadius = CornerRadius(h, h)
                )
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(GoldDeep, ChampagneGold, GoldBright),
                        endX = e
                    ),
                    topLeft = Offset(0f, cy - h / 2f),
                    size = Size(e, h),
                    cornerRadius = radius
                )
                drawCircle(color = Color(0xFF121317), radius = h * 1.3f, center = Offset(e, cy))
                drawCircle(color = GoldBright, radius = h * 0.85f, center = Offset(e, cy))
                drawCircle(
                    color = GoldDeep,
                    radius = h * 1.3f,
                    center = Offset(e, cy),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}

/**
 * 상단 전체 가로 폭 스캔 진행 배너 (헤더 바로 아래, 스캔·재스캔 중).
 * 오목한(recessed) 메탈 바 + 얇은 골드/실버 테두리.
 * 예: "14,280곡 스캔 중 · 폴더 128 / 320" + 빛나는 골드 진행 바
 */
@Composable
internal fun ScanLiveBanner(progress: ScanProgress) {
    val bannerText = buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = GoldBright,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp
            )
        ) {
            append(ScanProgressFormat.count(progress.trackCount))
        }
        withStyle(
            SpanStyle(
                color = HifiIvory,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        ) {
            append("곡 ")
            append(if (progress.incremental) "재스캔 중" else "스캔 중")
            append(" · ")
            append(ScanProgressFormat.folderLine(progress))
        }
        if (progress.skippedCount > 0) {
            withStyle(
                SpanStyle(
                    color = RoseGold,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            ) {
                append(" · 불량 ")
                append(ScanProgressFormat.count(progress.skippedCount))
                append("개")
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF22252B), Color(0xFF16181C))
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            ChampagneSoft.copy(alpha = 0.55f),
                            HifiBorder,
                            Color(0xFF0A0B0D)
                        )
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = bannerText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            ScanProgressTrack(
                fraction = progress.fraction,
                modifier = Modifier.fillMaxWidth(),
                height = 8
            )
        }
    }
}

/** 스캔 완료 요약 배너 (10초 뒤 자동으로 사라지고 X로 바로 닫을 수 있다) */
@Composable
internal fun ScanFinishedBanner(progress: ScanProgress) {
    var visible by remember(progress) { mutableStateOf(true) }
    LaunchedEffect(progress) {
        delay(10_000)
        visible = false
    }
    if (!visible) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1F2126), Color(0xFF17181B))
                )
            )
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusLed(connected = true, scanning = false, size = 7)
        Spacer(Modifier.width(4.dp))
        Text(
            text = ScanProgressFormat.summary(progress),
            fontSize = 12.sp,
            color = HifiIvory,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = { visible = false },
            modifier = Modifier.size(30.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "스캔 요약 닫기",
                tint = HifiMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
    GoldHairline(Modifier.fillMaxWidth())
}

/** 모서리 황동/골드 나사 (둥근 헤드 + 일자 슬롯) */
@Composable
private fun BoxScope.Screw(alignment: Alignment) {
    Canvas(
        modifier = Modifier
            .align(alignment)
            .padding(9.dp)
            .size(11.dp)
    ) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = Color.Black.copy(alpha = 0.6f), radius = r, center = Offset(c.x, c.y + 0.7.dp.toPx()))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFF7E4A4), GoldBright, ChampagneGold, Color(0xFF7A5F1E)),
                center = Offset(c.x - r * 0.3f, c.y - r * 0.3f),
                radius = r * 1.6f
            ),
            radius = r,
            center = c
        )
        drawCircle(color = BrassDark.copy(alpha = 0.9f), radius = r, center = c, style = Stroke(width = 0.8.dp.toPx()))
        // 일자 슬롯 (45° 대각선)
        val d = r * 0.55f
        drawLine(
            color = BrassDark,
            start = Offset(c.x - d, c.y + d),
            end = Offset(c.x + d, c.y - d),
            strokeWidth = 1.3.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/** 은색 브러시드 명판: SSD AUDIO DECK */
@Composable
private fun DeckNameplate() {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFE2E2DE), Color(0xFFC2C1BA), Color(0xFF9A9992))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFF6E6D66))),
                shape = shape
            )
            .padding(horizontal = 18.dp, vertical = 4.dp)
    ) {
        Text(
            text = "SSD AUDIO DECK",
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF1B1C20),
            letterSpacing = 1.2.sp,
            maxLines = 1
        )
    }
}

/** 세로형 LED 세그먼트 VU 미터 컬럼 (아래에서 위로 켜짐, 스캔 중 잔잔한 레벨 애니메이션) */
@Composable
private fun VuMeterColumn(active: Boolean, seed: Int) {
    val transition = rememberInfiniteTransition(label = "vu_col_$seed")
    val animated by transition.animateFloat(
        initialValue = 0.22f + (seed % 3) * 0.06f,
        targetValue = 0.72f - (seed % 2) * 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720 + seed * 180, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vu_col_level_$seed"
    )
    val level = if (active) animated else 0.1f
    Canvas(
        modifier = Modifier
            .width(14.dp)
            .height(118.dp)
    ) {
        val segs = 15
        val gap = 2.dp.toPx()
        val segH = (size.height - gap * (segs - 1)) / segs
        val litCount = (level * segs).roundToInt().coerceAtLeast(1)
        for (i in 0 until segs) {
            val y = size.height - (i + 1) * segH - i * gap
            val t = i / (segs - 1f)
            val lit = active && i < litCount
            val color = when {
                lit -> lerp(LedAmber, GoldBright, t)
                !active && i < 2 -> LedAmber.copy(alpha = 0.3f)
                else -> SegmentOff
            }
            if (lit) {
                // 발광 세그먼트 주변의 은은한 글로우
                drawRoundRect(
                    color = color.copy(alpha = 0.16f),
                    topLeft = Offset(-1.dp.toPx(), y - 0.5.dp.toPx()),
                    size = Size(size.width + 2.dp.toPx(), segH + 1.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, y),
                size = Size(size.width, segH),
                cornerRadius = CornerRadius(1.4.dp.toPx(), 1.4.dp.toPx())
            )
        }
    }
}

/** VU 미터 dB 눈금 라벨 (+3 / 0 / -5 / -10 / -20) */
@Composable
private fun VmScaleLabels(alignEnd: Boolean = false) {
    Column(
        modifier = Modifier.height(118.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start
    ) {
        listOf("+3", "0", "-5", "-10", "-20").forEach { label ->
            Text(
                text = label,
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                color = HifiMuted,
                lineHeight = 8.sp,
                maxLines = 1
            )
        }
    }
}

/** 방사형 브러시드 메탈 골드 노브 (SweepGradient 질감 + 너링 림 + 상단 마커) */
@Composable
private fun HifiBrassKnob(active: Boolean, size: Dp = 138.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)

        // 바닥 그림자
        drawCircle(
            color = Color.Black.copy(alpha = 0.6f),
            radius = r * 0.99f,
            center = Offset(c.x, c.y + 2.5.dp.toPx())
        )

        // 너링(knurled) 외곽 림
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFF6E3A1), ChampagneGold, GoldDeep, Color(0xFF3A2D11)),
                center = Offset(c.x - r * 0.25f, c.y - r * 0.28f),
                radius = r * 1.7f
            ),
            radius = r * 0.94f,
            center = c
        )
        val ticks = 72
        for (i in 0 until ticks) {
            val a = Math.toRadians(i * 360.0 / ticks)
            val inner = r * 0.80f
            val outer = r * 0.94f
            val p1 = Offset(c.x + (cos(a) * inner).toFloat(), c.y + (sin(a) * inner).toFloat())
            val p2 = Offset(c.x + (cos(a) * outer).toFloat(), c.y + (sin(a) * outer).toFloat())
            drawLine(
                color = if (i % 2 == 0) BrassDark.copy(alpha = 0.72f) else GoldBright.copy(alpha = 0.55f),
                start = p1,
                end = p2,
                strokeWidth = 1.1.dp.toPx()
            )
        }
        drawCircle(
            color = BrassDark.copy(alpha = 0.85f),
            radius = r * 0.94f,
            center = c,
            style = Stroke(width = 1.dp.toPx())
        )

        // 방사형 브러시드 메탈 골드 면
        val sweepColors = List(48) { i ->
            when (i % 6) {
                0 -> Color(0xFFF6E3A1)
                1 -> Color(0xFFD9B85C)
                2 -> Color(0xFFA9863A)
                3 -> Color(0xFFE3C56F)
                4 -> Color(0xFFB89444)
                else -> Color(0xFF8A6B22)
            }
        }
        drawCircle(
            brush = Brush.sweepGradient(sweepColors, center = c),
            radius = r * 0.79f,
            center = c
        )
        // 위쪽 하이라이트 (그릴 것 같은 은은한 광택)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f), Color.Transparent),
                center = Offset(c.x - r * 0.22f, c.y - r * 0.28f),
                radius = r * 0.95f
            ),
            radius = r * 0.79f,
            center = c
        )
        // 안쪽 베벨 링
        drawCircle(
            color = BrassDark.copy(alpha = 0.9f),
            radius = r * 0.79f,
            center = c,
            style = Stroke(width = 1.6.dp.toPx())
        )
        drawCircle(
            color = GoldBright.copy(alpha = 0.75f),
            radius = r * 0.72f,
            center = c,
            style = Stroke(width = 0.9.dp.toPx())
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.12f),
            radius = r * 0.5f,
            center = c,
            style = Stroke(width = 0.7.dp.toPx())
        )

        // 상단 눈금 마커 (12시 방향)
        drawLine(
            color = BrassDark,
            start = Offset(c.x, c.y - r * 0.70f),
            end = Offset(c.x, c.y - r * 0.44f),
            strokeWidth = 2.4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = GoldBright.copy(alpha = 0.85f),
            start = Offset(c.x + 2.dp.toPx(), c.y - r * 0.68f),
            end = Offset(c.x + 2.dp.toPx(), c.y - r * 0.46f),
            strokeWidth = 0.9.dp.toPx(),
            cap = StrokeCap.Round
        )
        // 중앙 축
        drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = r * 0.07f, center = c)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(GoldBright, GoldDeep),
                center = Offset(c.x - r * 0.02f, c.y - r * 0.02f),
                radius = r * 0.1f
            ),
            radius = r * 0.055f,
            center = c
        )
        if (active) {
            // 스캔 중엔 노브 링에 은은한 앰버 글로우
            drawCircle(
                color = LedAmber.copy(alpha = 0.18f),
                radius = r * 0.85f,
                center = c,
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

/**
 * 첫 화면 중앙의 하이파이 앰프 덱 카드.
 * - 스캔 중: 명판 + 좌우 VU 미터 + 골드 노브 + 큰 골드 발견 곡수·폴더·현재 폴더·진행 바·경과 시간
 * - 미연결/대기: 같은 덱 디자인에서 "SSD 대기 중" + 메탈릭 골드 "SSD 폴더 연결" 버튼
 */
@Composable
internal fun ScanDeckCard(
    vm: PlayerViewModel,
    onConnectFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = vm.scanProgress
    val active = vm.isScanning || progress.isActive
    val outerShape = RoundedCornerShape(17.dp)
    val innerShape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clip(outerShape)
            .background(MetalPanelBrush)
            .border(1.5.dp, goldBezelBrush(0.8f), outerShape)
            .padding(3.dp)
            .clip(innerShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF2C2F35), Color(0xFF1C1E22), Color(0xFF141518))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(ChampagneSoft.copy(alpha = 0.5f), HifiBorder, Color(0xFF090A0C))
                ),
                shape = innerShape
            )
    ) {
        // 브러시드 알루미늄 질감 + 은은한 골드 톱라이트
        Canvas(Modifier.matchParentSize()) {
            val stripes = 70
            for (i in 0 until stripes) {
                val h = ((i * 73 + 19) % 101) / 100f
                val x = size.width * ((i * 37 + 11) % 113) / 113f
                val alpha = 0.02f + h * 0.035f
                drawLine(
                    color = if (i % 3 == 0) MetalHi.copy(alpha = alpha) else Color.Black.copy(alpha = alpha * 1.4f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = if (i % 5 == 0) 2f else 1f
                )
            }
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(ChampagneGold.copy(alpha = 0.07f), Color.Transparent),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.width
                )
            )
        }
        // 네 모서리 황동 나사 4개
        Screw(Alignment.TopStart)
        Screw(Alignment.TopEnd)
        Screw(Alignment.BottomStart)
        Screw(Alignment.BottomEnd)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DeckNameplate()
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VuMeterColumn(active = active, seed = 0)
                VmScaleLabels(alignEnd = false)
                Box(contentAlignment = Alignment.Center) {
                    HifiBrassKnob(active = active, size = 140.dp)
                    Text(
                        text = "dB",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = HifiMuted,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp)
                    )
                }
                VmScaleLabels(alignEnd = true)
                VuMeterColumn(active = active, seed = 1)
            }
            Spacer(Modifier.height(6.dp))
            if (active) {
                ActiveDeckReadout(progress)
            } else {
                IdleDeckReadout(onConnectFolder)
            }
        }
    }
}

@Composable
private fun ActiveDeckReadout(progress: ScanProgress) {
    val elapsedMs = rememberElapsedMs(progress.startedAtMs)
    val glowStyle = TextStyle(
        shadow = Shadow(
            color = GoldBright.copy(alpha = 0.55f),
            offset = Offset(0f, 0f),
            blurRadius = 22f
        )
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = ScanProgressFormat.count(progress.trackCount),
            fontSize = 50.sp,
            fontWeight = FontWeight.ExtraBold,
            color = GoldBright,
            style = glowStyle,
            maxLines = 1
        )
        Text(
            text = "곡 발견됨",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = HifiSilver,
            letterSpacing = 1.sp
        )
        Spacer(Modifier.height(10.dp))
        val folder = ScanProgressFormat.folderLine(progress)
        val nowPlaying = progress.currentFolder.ifBlank { "…" }
        Text(
            text = "$folder · 현재: $nowPlaying",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = HifiIvory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScanProgressTrack(
                fraction = progress.fraction,
                modifier = Modifier.weight(1f),
                height = 10
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = ScanProgressFormat.elapsed(elapsedMs),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ChampagneSoft,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
        if (progress.skippedCount > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "불량 파일 ${ScanProgressFormat.count(progress.skippedCount)}개 건너뜀",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = RoseGold,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "첫 스캔 후 캐시로 즉시 열립니다",
            fontSize = 11.sp,
            color = HifiMuted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun IdleDeckReadout(onConnectFolder: () -> Unit) {
    val glowStyle = TextStyle(
        shadow = Shadow(
            color = GoldBright.copy(alpha = 0.5f),
            offset = Offset(0f, 0f),
            blurRadius = 20f
        )
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "SSD 대기 중",
            fontSize = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            color = GoldBright,
            style = glowStyle,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "USB-C 외장 SSD를 연결해 주세요",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = HifiSilver,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        Spacer(Modifier.height(16.dp))
        HifiGoldButton(
            onClick = onConnectFolder,
            height = 50.dp,
            horizontalPadding = 26.dp
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = GoldInk,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "SSD 폴더 연결",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = GoldInk
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = "최초 1회 선택 후 자동 연결",
            fontSize = 10.sp,
            color = HifiMuted,
            textAlign = TextAlign.Center
        )
    }
}

/** 곡이 있을 때 폴더 탭 상단의 작은 SSD 요약 바 (볼륨명 · LED · 총 곡수 · 폴더 수) */
@Composable
internal fun SsdSummaryBar(vm: PlayerViewModel) {
    val progress = vm.scanProgress
    val connected = vm.connectedRootName != null && vm.tracks.isNotEmpty()
    val root = vm.connectedRootName ?: "SSD"
    val trackTotal = vm.tracks.size
    val folderTotal = if (progress.phase == com.ssdaudio.android.core.ScanPhase.FINISHED && progress.folderCount > 0) {
        progress.folderCount
    } else {
        vm.folderTree.size
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF2A2D33), Color(0xFF191B1F))))
            .border(1.dp, goldBezelBrush(0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusLed(connected = connected, scanning = vm.isScanning, size = 7, amberWhenConnected = true)
        Spacer(Modifier.width(2.dp))
        Text(
            text = root,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ChampagneSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${ScanProgressFormat.count(trackTotal)}곡 · ${ScanProgressFormat.count(folderTotal)}폴더",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = HifiIvory,
            maxLines = 1
        )
    }
}
