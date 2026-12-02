package com.optima.optimizer.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors

/** Soft radial glow drawn behind content (premium "light source" look). */
fun Modifier.glow(color: Color, radiusFraction: Float = 0.75f, alpha: Float = 0.22f): Modifier = drawBehind {
    val radius = size.maxDimension * radiusFraction
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), Color.Transparent),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}

/** Screen-wide background: deep base with two faint accent lights at the top. */
fun Modifier.optimaBackground(): Modifier = drawBehind {
    drawRect(OptimaColors.Background)
    val r = size.width * 0.9f
    drawCircle(
        brush = Brush.radialGradient(listOf(OptimaColors.Accent.copy(alpha = 0.10f), Color.Transparent), Offset(size.width * 0.15f, 0f), r),
        radius = r, center = Offset(size.width * 0.15f, 0f),
    )
    drawCircle(
        brush = Brush.radialGradient(listOf(OptimaColors.Accent2.copy(alpha = 0.07f), Color.Transparent), Offset(size.width * 0.95f, size.height * 0.12f), r),
        radius = r, center = Offset(size.width * 0.95f, size.height * 0.12f),
    )
}

/** Number that counts up/down smoothly when it changes. */
@Composable
fun AnimatedNumber(value: Int, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, suffix: String = "") {
    val animated by animateIntAsState(value, tween(1100, easing = FastOutSlowInEasing), label = "number")
    Text("$animated$suffix", style = style.merge(NumberStyle), color = color, modifier = modifier)
}

/** Full-width gradient call-to-action with a slow "breathing" glow. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    pulse: Boolean = true,
    height: Dp = 58.dp,
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val glowAlpha by transition.animateFloat(
        initialValue = 0.18f, targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glowAlpha",
    )
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .then(if (pulse && enabled) Modifier.glow(OptimaColors.Accent, 0.9f, glowAlpha) else Modifier)
            .clip(shape)
            .background(
                if (enabled) Brush.horizontalGradient(listOf(OptimaColors.Accent, OptimaColors.Accent2))
                else Brush.horizontalGradient(listOf(OptimaColors.CardHigh, OptimaColors.CardHigh)),
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = OptimaColors.Background, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = MaterialTheme.typography.titleMedium, color = OptimaColors.Background)
        }
    }
}

/** Indeterminate rotating gradient ring used while something is being analyzed. */
@Composable
fun SpinningRing(size: Dp, strokeWidth: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val transition = rememberInfiniteTransition(label = "spin")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "angle")
    val breathe by transition.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breathe")
    Box(modifier.size(size).glow(OptimaColors.Accent, 0.6f, 0.25f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().rotate(angle).scale(breathe)) {
            val s = strokeWidth.toPx()
            drawArc(OptimaColors.Track, 0f, 360f, false, Offset(s / 2, s / 2), Size(this.size.width - s, this.size.height - s), style = Stroke(s))
            drawArc(
                brush = Brush.sweepGradient(listOf(Color.Transparent, OptimaColors.Accent, OptimaColors.Accent2)),
                startAngle = 0f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(s / 2, s / 2), size = Size(this.size.width - s, this.size.height - s),
                style = Stroke(s, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Small round status mark (check / dot) for step lists. */
@Composable
fun StepMark(done: Boolean, active: Boolean, size: Dp = 22.dp) {
    val color = when {
        done -> OptimaColors.Accent2
        active -> OptimaColors.Accent
        else -> OptimaColors.Track
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = if (done || active) 0.2f else 1f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size * 0.45f).clip(CircleShape).background(color))
    }
}
