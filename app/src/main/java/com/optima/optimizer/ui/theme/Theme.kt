package com.optima.optimizer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** OPTIMA "Premium Dark Technology" palette. */
object OptimaColors {
    val Background = Color(0xFF090D16)
    val Card = Color(0xFF121A27)
    val CardHigh = Color(0xFF182235)
    val Stroke = Color(0xFF1F2B3F)
    val Accent = Color(0xFF35C8FF)
    val Accent2 = Color(0xFF36E0BD)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF8B9AAF)
    val TextTertiary = Color(0xFF5D6B80)
    val Warning = Color(0xFFFFB547)
    val Danger = Color(0xFFFF5C7A)
    val Violet = Color(0xFF8C7CFF)
    val Track = Color(0xFF1A2536)

    val AccentGradient = Brush.linearGradient(listOf(Accent, Accent2))
    val gaugeColors = listOf(Accent, Accent2, Accent)

    /** Color for a 0..100 "goodness" value. */
    fun forScore(score: Int): Color = when {
        score >= 75 -> Accent2
        score >= 50 -> Accent
        score >= 30 -> Warning
        else -> Danger
    }

    /** Color for a usage fraction where higher is worse (storage, RAM). */
    fun forUsage(fraction: Float): Color = when {
        fraction < 0.75f -> Accent
        fraction < 0.9f -> Warning
        else -> Danger
    }

    fun forTemperature(tempC: Float?): Color = when {
        tempC == null -> TextSecondary
        tempC < 38f -> Accent2
        tempC < 42f -> Warning
        else -> Danger
    }
}

private val colorScheme = darkColorScheme(
    primary = OptimaColors.Accent,
    onPrimary = OptimaColors.Background,
    primaryContainer = OptimaColors.CardHigh,
    onPrimaryContainer = OptimaColors.TextPrimary,
    secondary = OptimaColors.Accent2,
    onSecondary = OptimaColors.Background,
    secondaryContainer = OptimaColors.CardHigh,
    onSecondaryContainer = OptimaColors.TextPrimary,
    tertiary = OptimaColors.Violet,
    background = OptimaColors.Background,
    onBackground = OptimaColors.TextPrimary,
    surface = OptimaColors.Card,
    onSurface = OptimaColors.TextPrimary,
    surfaceVariant = OptimaColors.CardHigh,
    onSurfaceVariant = OptimaColors.TextSecondary,
    surfaceTint = Color.Transparent,
    outline = OptimaColors.Stroke,
    outlineVariant = OptimaColors.Stroke,
    error = OptimaColors.Danger,
    onError = OptimaColors.TextPrimary,
    surfaceBright = OptimaColors.CardHigh,
    surfaceDim = OptimaColors.Background,
    surfaceContainerLowest = OptimaColors.Background,
    surfaceContainerLow = OptimaColors.Card,
    surfaceContainer = OptimaColors.Card,
    surfaceContainerHigh = OptimaColors.CardHigh,
    surfaceContainerHighest = OptimaColors.CardHigh,
)

private val base = TextStyle(fontFamily = FontFamily.Default, color = OptimaColors.TextPrimary)

/** Tabular figures keep live numbers from jittering while they update. */
val NumberStyle = TextStyle(fontFeatureSettings = "tnum")

private val typography = Typography(
    displayLarge = base.copy(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    displayMedium = base.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineLarge = base.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineMedium = base.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = base.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = base.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = base.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    bodyLarge = base.copy(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp, color = OptimaColors.TextSecondary),
    labelLarge = base.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = base.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = base.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun OptimaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = shapes, content = content)
}
