package com.ssdaudio.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ── Hi-Fi 오디오 기기 스타일 팔레트 (메탈릭 다크 · 샴페인 골드) ──────────────
val HifiBackground = Color(0xFF121214)     // 딥 매트 차콜
val HifiGunmetal = Color(0xFF1A1B1E)       // 건메탈
val HifiBrushed = Color(0xFF222328)        // 브러시드 다크 그레이 (카드/바 표면)
val HifiBorder = Color(0xFF33353C)         // 얇은 메탈릭 보더
val HifiBorderSoft = Color(0xFF2A2C32)
val ChampagneGold = Color(0xFFD4AF37)      // 샴페인 골드 포인트
val ChampagneSoft = Color(0xFFC9A96E)      // 샴페인 골드 (부드러운 톤)
val HifiIvory = Color(0xFFF2EFE9)          // 실버/아이보리 텍스트
val HifiMuted = Color(0xFF9A9CA2)          // 보조 텍스트
val HifiSilver = Color(0xFFB8BAC0)         // 실버 포인트
val RoseGold = Color(0xFFD9A07A)           // 웜 로즈골드 (즐겨찾기 등)
val BadgeGoldDim = Color(0xFF3A3222)       // 골드 뱃지 배경
val GoldSectionLabel = Color(0xFFC9A96E)   // 섹션 헤더 골드 톤

// 기존 이름 호환 (모든 강조색을 샴페인 골드·웜 메탈릭 톤으로 통일)
val IndigoAccent = ChampagneGold
val PinkAccent = RoseGold
val BadgeGreen = ChampagneSoft
val FolderYellow = ChampagneSoft

private val SsdDarkColors = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = Color(0xFF16130A),
    primaryContainer = BadgeGoldDim,
    onPrimaryContainer = Color(0xFFF5E6BE),
    secondary = ChampagneSoft,
    onSecondary = Color(0xFF1A1610),
    secondaryContainer = HifiBrushed,
    onSecondaryContainer = HifiIvory,
    tertiary = RoseGold,
    onTertiary = Color(0xFF1F130C),
    background = HifiBackground,
    onBackground = HifiIvory,
    surface = HifiGunmetal,
    onSurface = HifiIvory,
    surfaceVariant = HifiBrushed,
    onSurfaceVariant = HifiMuted,
    surfaceContainer = HifiGunmetal,
    surfaceContainerHigh = HifiBrushed,
    surfaceContainerHighest = Color(0xFF2A2B31),
    surfaceContainerLow = Color(0xFF17181B),
    outline = HifiBorder,
    outlineVariant = HifiBorderSoft,
    error = Color(0xFFE57373),
    onError = Color(0xFF2A0E0E),
    errorContainer = Color(0xFF3B2222),
    onErrorContainer = Color(0xFFFFD9D9)
)

@Composable
fun SsdAudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SsdDarkColors,
        content = content
    )
}
