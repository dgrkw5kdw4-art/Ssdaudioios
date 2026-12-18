package com.ssdaudio.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val IndigoAccent = Color(0xFF818CF8)
val PinkAccent = Color(0xFFF472B6)
val BadgeGreen = Color(0xFF4ADE80)
val FolderYellow = Color(0xFFFACC15)

private val SsdDarkColors = darkColorScheme(
    primary = IndigoAccent,
    onPrimary = Color(0xFF0B1020),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFA5B4FC),
    onSecondary = Color(0xFF1E1B4B),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = PinkAccent,
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF10141D),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF1B2130),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF374151)
)

@Composable
fun SsdAudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SsdDarkColors,
        content = content
    )
}
