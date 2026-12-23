package com.qcomtoolbox.calques.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qcomtoolbox.calques.R

val Accent = Color(0xFFC8F169)
val Danger = Color(0xFFFF7A6B)

// Interface sombre et neutre dans tous les cas : une teinte fausserait la perception des couleurs.
private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1B2400),
    primaryContainer = Color(0xFF35431A),
    onPrimaryContainer = Color(0xFFE3FFA6),
    secondary = Color(0xFFB9C4C6),
    onSecondary = Color(0xFF1E2628),
    secondaryContainer = Color(0xFF2E3639),
    onSecondaryContainer = Color(0xFFE3E9EA),
    background = Color(0xFF0E1112),
    onBackground = Color(0xFFECF0F0),
    surface = Color(0xFF0E1112),
    onSurface = Color(0xFFECF0F0),
    surfaceVariant = Color(0xFF242A2C),
    onSurfaceVariant = Color(0xFFA7B1B3),
    surfaceContainerLowest = Color(0xFF090B0C),
    surfaceContainerLow = Color(0xFF14181A),
    surfaceContainer = Color(0xFF191E20),
    surfaceContainerHigh = Color(0xFF202628),
    surfaceContainerHighest = Color(0xFF2A3134),
    outline = Color(0xFF5B6568),
    outlineVariant = Color(0xFF30383B),
    error = Danger,
    onError = Color(0xFF3B0700),
)

private val Display = FontFamily(Font(R.font.outfit, FontWeight.SemiBold))

@Composable
fun CalquesTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = Colors,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        typography = base.copy(
            displaySmall = base.displaySmall.copy(fontFamily = Display),
            headlineLarge = base.headlineLarge.copy(fontFamily = Display),
            headlineMedium = base.headlineMedium.copy(fontFamily = Display),
            headlineSmall = base.headlineSmall.copy(fontFamily = Display),
            titleLarge = base.titleLarge.copy(fontFamily = Display),
            titleMedium = base.titleMedium.copy(fontFamily = Display),
        ),
        content = content,
    )
}
