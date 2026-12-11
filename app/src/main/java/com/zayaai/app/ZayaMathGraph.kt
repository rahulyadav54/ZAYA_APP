package com.zayaai.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.zayaai.app.ui.theme.ZayaTheme
import kotlin.math.abs
import kotlin.math.floor

private data class GraphPoint(val x: Double, val y: Double)

@Composable
fun ZayaMathGraph(expression: String, modifier: Modifier = Modifier) {
    val palette = ZayaTheme.colors
    var zoom by remember(expression) { mutableFloatStateOf(1f) }
    var pan by remember(expression) { mutableStateOf(Offset.Zero) }
    val parsed = remember(expression) { parseGraph(expression) }

    Column(modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.cardBackground).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Graph: y = ${parsed.source}", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
        if (parsed.error != null) {
            Text(parsed.error, color = palette.error)
        } else {
            Canvas(
                Modifier.fillMaxWidth().height(260.dp)
                    .pointerInput(expression) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(0.5f, 12f)
                            pan += panChange
                        }
                    }
            ) {
                val cx = size.width / 2f + pan.x
                val cy = size.height / 2f + pan.y
                val unit = (size.width / 20f) * zoom
                val step = when {
                    zoom > 5f -> 0.25f
                    zoom > 2f -> 0.5f
                    else -> 1f
                }
                var xv = floor((-cx / unit) / step) * step
                while (xv * unit + cx <= size.width) {
                    val x = xv * unit + cx
                    drawLine(palette.divider, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    xv += step
                }
                var yv = floor((cy - size.height) / unit / step) * step
                while (cy - yv * unit >= 0f) {
                    val y = cy - yv * unit
                    drawLine(palette.divider, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    yv += step
                }
                if (cx in 0f..size.width) drawLine(palette.textSecondary, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2f)
                if (cy in 0f..size.height) drawLine(palette.textSecondary, Offset(0f, cy), Offset(size.width, cy), strokeWidth = 2f)

                var path = Path()
                var drawing = false
                var previous: GraphPoint? = null
                val roots = mutableListOf<Offset>()
                val leftX = (-cx / unit).toDouble()
                val rightX = ((size.width - cx) / unit).toDouble()
                val samples = 720
                for (index in 0..samples) {
                    val x = leftX + (rightX - leftX) * index / samples
                    val y = parsed.evaluate(x)
                    if (y == null || !y.isFinite() || abs(y) > 1.0e6) {
                        drawing = false
                        path.moveTo(-10000f, -10000f)
                        previous = null
                        continue
                    }
                    val point = Offset(cx + x.toFloat() * unit, cy - y.toFloat() * unit)
                    if (drawing && previous != null && abs(y - previous!!.y) < 80.0) path.lineTo(point.x, point.y)
                    else {
                        path.moveTo(point.x, point.y)
                        drawing = true
                    }
                    if (previous != null && y * previous!!.y < 0.0 && roots.size < 12) {
                        val rootX = previous!!.x + (x - previous!!.x) * (abs(previous!!.y) / (abs(previous!!.y) + abs(y)))
                        roots.add(Offset(cx + rootX.toFloat() * unit, cy))
                    }
                    previous = GraphPoint(x, y)
                }
                drawPath(path, palette.primary, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
                roots.forEach { drawCircle(palette.accent, radius = 5f, center = it) }
            }
            Text("Pinch or drag to zoom and pan. Blue markers show sampled x-intercepts.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
    }
}

private data class ParsedGraph(val source: String, val error: String?, val evaluate: (Double) -> Double?)

private fun parseGraph(raw: String): ParsedGraph {
    val source = raw.trim()
        .replace(Regex("(?i)^y\\s*="), "")
        .replace(Regex("(?i)^f\\s*\\(\\s*x\\s*\\)\\s*="), "")
        .replace("×", "*").replace("÷", "/").replace("−", "-")
        .replace("²", "^2").replace("³", "^3")
    if (source.isBlank() || !source.matches(Regex("[A-Za-z0-9_+*/^().,\\-π ]+"))) {
        return ParsedGraph(source, "Enter a supported function such as x^2, sin(x), or 2*x+1.") { null }
    }
    val engine = CalculatorEngine()
    return ParsedGraph(source, null) { x ->
        try {
            val value = String.format(java.util.Locale.US, "(%.7f)", x)
            var concrete = source.replace(Regex("(?i)(\\d)(x)"), "$1*$2")
            concrete = concrete.replace(Regex("(?i)(x)(\\d)"), "$1*$2")
            concrete = concrete.replace(Regex("(?i)(\\d|\\))(x)"), "$1*$2")
            concrete = concrete.replace(Regex("(?i)(x)(\\d|\\()"), "$1*$2")
            concrete = concrete.replace(Regex("(?i)x"), value).replace("π", Math.PI.toString())
            engine.evaluate(concrete, isDegree = false).takeIf { it.isFinite() }
        } catch (_: Exception) { null }
    }
}
