package com.optima.optimizer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.optima.optimizer.ui.theme.OptimaColors

/**
 * Smooth line chart with a gradient fill. Draws only real points; with fewer than two
 * points it shows [emptyText] instead of inventing data.
 */
@Composable
fun LineChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    color: Color = OptimaColors.Accent,
    height: Dp = 140.dp,
    minY: Float? = null,
    maxY: Float? = null,
    emptyText: String,
    startLabel: String? = null,
    endLabel: String? = null,
    topLabel: String? = null,
    bottomLabel: String? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (values.size < 2) {
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                Text(emptyText, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            ChartBody(values, color, height, minY, maxY, topLabel, bottomLabel)
        }
        if (values.size >= 2 && (startLabel != null || endLabel != null)) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(startLabel ?: "", style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextTertiary, modifier = Modifier.weight(1f))
                Text(endLabel ?: "", style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextTertiary)
            }
        }
    }
}

@Composable
private fun ChartBody(
    values: List<Float>,
    color: Color,
    height: Dp,
    minY: Float?,
    maxY: Float?,
    topLabel: String?,
    bottomLabel: String?,
) {
    Row(Modifier.fillMaxWidth()) {
        Canvas(Modifier.weight(1f).height(height).padding(vertical = 6.dp)) {
            val lo = minY ?: values.min()
            val hi = (maxY ?: values.max()).let { if (it - lo < 0.0001f) lo + 1f else it }
            val w = size.width
            val h = size.height
            val stepX = w / (values.size - 1)
            fun y(v: Float) = h - ((v.coerceIn(lo, hi) - lo) / (hi - lo)) * h

            // Grid
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))
            for (i in 0..3) {
                val gy = h * i / 3f
                drawLine(OptimaColors.Stroke, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f, pathEffect = dash)
            }

            val line = Path()
            values.forEachIndexed { i, v ->
                val x = i * stepX
                val yy = y(v)
                if (i == 0) {
                    line.moveTo(x, yy)
                } else {
                    val px = (i - 1) * stepX
                    val py = y(values[i - 1])
                    val cx = (px + x) / 2f
                    line.cubicTo(cx, py, cx, yy, x, yy)
                }
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f)), startY = 0f, endY = h))
            drawPath(line, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val last = Offset(w, y(values.last()))
            drawCircle(color.copy(alpha = 0.25f), radius = 7.dp.toPx(), center = last)
            drawCircle(color, radius = 3.5.dp.toPx(), center = last)
        }
        if (topLabel != null || bottomLabel != null) {
            Column(
                Modifier.height(height).padding(start = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(topLabel ?: "", style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextTertiary)
                Text(bottomLabel ?: "", style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextTertiary)
            }
        }
    }
}

/** Vertical bars (e.g. per-core CPU frequency). Values are 0..1. */
@Composable
fun BarChart(
    values: List<Float?>,
    modifier: Modifier = Modifier,
    height: Dp = 90.dp,
    color: Color = OptimaColors.Accent2,
    labels: List<String> = emptyList(),
) {
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            if (values.isEmpty()) return@Canvas
            val gap = 8.dp.toPx()
            val barW = (size.width - gap * (values.size - 1)) / values.size
            values.forEachIndexed { i, v ->
                val x = i * (barW + gap)
                drawRoundRect(
                    color = OptimaColors.Track,
                    topLeft = Offset(x, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
                if (v != null && v > 0f) {
                    val bh = size.height * v.coerceIn(0f, 1f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f))),
                        topLeft = Offset(x, size.height - bh),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                }
            }
        }
        if (labels.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.forEach {
                    Text(
                        it, style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextTertiary,
                        modifier = Modifier.weight(1f), maxLines = 1,
                    )
                }
            }
        }
    }
}
