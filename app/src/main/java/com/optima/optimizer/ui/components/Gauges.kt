package com.optima.optimizer.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.optima.optimizer.ui.theme.OptimaColors

/**
 * Animated circular indicator. [fraction] is 0..1. Draws a 300° arc with a gradient,
 * leaving a gap at the bottom like a premium gauge.
 */
@Composable
fun CircularGauge(
    fraction: Float,
    size: Dp,
    strokeWidth: Dp,
    modifier: Modifier = Modifier,
    colors: List<Color> = OptimaColors.gaugeColors,
    trackColor: Color = OptimaColors.Track,
    fullCircle: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "gauge",
    )
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            val sweepTotal = if (fullCircle) 360f else 300f
            val start = if (fullCircle) -90f else 120f
            drawArc(
                color = trackColor,
                startAngle = start,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (animated > 0.001f) {
                // Rotate so the sweep gradient starts where the arc starts.
                rotate(start) {
                    drawArc(
                        brush = Brush.sweepGradient(if (colors.size >= 2) colors else listOf(colors.first(), colors.first())),
                        startAngle = 0f,
                        sweepAngle = sweepTotal * animated,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
        }
        content()
    }
}

/** Rounded horizontal meter. */
@Composable
fun LinearMeter(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = OptimaColors.Accent,
    height: Dp = 6.dp,
    trackColor: Color = OptimaColors.Track,
) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing), label = "meter")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(trackColor),
    ) {
        Box(
            Modifier
                .fillMaxWidth(animated)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.75f), color))),
        )
    }
}

/** Stacked horizontal bar, e.g. storage by category. Fractions should sum to <= 1. */
@Composable
fun SegmentedBar(segments: List<Pair<Float, Color>>, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(OptimaColors.Track),
    ) {
        segments.filter { it.first > 0.002f }.forEach { (fraction, color) ->
            Box(
                Modifier
                    .weight(fraction.coerceAtLeast(0.004f))
                    .fillMaxHeight()
                    .background(color),
            )
        }
        val rest = 1f - segments.sumOf { it.first.toDouble() }.toFloat()
        if (rest > 0.002f) Box(Modifier.weight(rest).fillMaxHeight())
    }
}
