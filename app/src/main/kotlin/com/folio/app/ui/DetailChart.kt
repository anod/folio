package com.folio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.folio.app.market.ChartSeries
import com.folio.app.market.ChartTimeAxis
import com.folio.app.market.chartFractions
import com.folio.app.market.exchangeDateTime
import com.folio.app.market.number
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun DetailChart(series: ChartSeries, axis: ChartTimeAxis?, color: Color, modifier: Modifier,
                         currency: String?, previousClose: Double?, regularCount: Int) {
    val points = series.points
    val colors = MaterialTheme.colorScheme
    val neutral = colors.onSurfaceVariant
    val x = remember(points, axis) { axis?.fractions ?: List(points.size) { it.toFloat() / points.lastIndex } }
    val scale = remember(points, previousClose) { chartFractions(if (previousClose == null) points else points + previousClose) }
    val high = remember(points) { points.indices.maxBy { points[it] } }
    val low = remember(points) { points.indices.minBy { points[it] } }
    var selected by remember { mutableStateOf<Int?>(null) }
    val index = selected
    val price = index?.let { listOfNotNull(number(points[it]), currency).joinToString(" ") }
    val time = if (index != null && axis != null) exchangeDateTime(series.pointTimes[index], axis.timezone) else null
    val labelStyle = MaterialTheme.typography.labelMedium
    val band = with(LocalDensity.current) { labelStyle.lineHeight.toPx() + 14.dp.toPx() }
    Box(modifier.semantics {
        contentDescription = "Price chart"
        stateDescription = if (price != null) listOfNotNull(price, time).joinToString(", ")
            else if (high == low) "Flat ${number(points[high])}" else "High ${number(points[high])}, low ${number(points[low])}"
        customActions = buildList {
            if (index != 0) add(CustomAccessibilityAction("Previous price") { selected = (index ?: points.size) - 1; true })
            if (index != points.lastIndex) add(CustomAccessibilityAction("Next price") { selected = (index ?: -1) + 1; true })
            if (index != null) add(CustomAccessibilityAction("Show highlights") { selected = null; true })
        }
    }.pointerInput(x) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun select(px: Float) {
                val fraction = px / size.width
                selected = x.indices.minBy { abs(x[it] - fraction) }
            }
            select(down.position.x)
            var scrubbing = false
            try {
                while (true) {
                    val touch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!touch.pressed || touch.isConsumed) break
                    val delta = touch.position - down.position
                    if (!scrubbing && delta.getDistance() >= viewConfiguration.touchSlop) {
                        if (abs(delta.y) > abs(delta.x)) break // Let the detail screen scroll vertically.
                        scrubbing = true
                    }
                    if (scrubbing) touch.consume()
                    select(touch.position.x)
                }
            } finally { selected = null }
        }
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = band.coerceAtMost(size.height / 3)
            fun y(fraction: Float) = inset + (size.height - 2 * inset) * (1 - fraction)
            fun point(i: Int) = Offset(size.width * x[i], y(scale[i]))
            if (previousClose != null) {
                val ref = y(scale.last())
                drawLine(neutral.copy(alpha = .65f), Offset(0f, ref), Offset(size.width, ref),
                    1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            }
            fun segment(first: Int, last: Int, tint: Color) {
                if (first > last) return
                val line = Path().apply {
                    moveTo(point(first).x, point(first).y)
                    for (i in first + 1..last) lineTo(point(i).x, point(i).y)
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(point(last).x, size.height)
                    lineTo(point(first).x, size.height)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = .22f), Color.Transparent)))
                drawPath(line, tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            segment(0, regularCount - 1, color)
            if (regularCount < points.size) segment(maxOf(0, regularCount - 1), points.lastIndex, neutral)
            if (regularCount > 0) drawCircle(color, 3.dp.toPx(), point(regularCount - 1))

            fun marker(i: Int, tint: Color) {
                drawCircle(colors.surface, 4.dp.toPx(), point(i))
                drawCircle(tint, 4.dp.toPx(), point(i), style = Stroke(1.5.dp.toPx()))
            }
            if (index != null) {
                val center = point(index)
                drawLine(colors.onSurface.copy(alpha = .65f), Offset(center.x, 0f), Offset(center.x, size.height), 1.dp.toPx())
                marker(index, colors.onSurface)
            } else {
                fun highlight(i: Int, top: Boolean) {
                    val center = point(i)
                    val tint = if (i < regularCount) color else neutral
                    drawLine(tint.copy(alpha = .55f), center, Offset(center.x, if (top) inset - 4.dp.toPx() else size.height - inset + 4.dp.toPx()))
                    marker(i, tint)
                }
                highlight(high, true)
                if (high != low) highlight(low, false)
            }
        }
        fun anchor(i: Int, top: Boolean) = Alignment { child, space, _ ->
            IntOffset((space.width * x[i] - child.width / 2f).roundToInt().coerceIn(0, space.width - child.width),
                if (top) 0 else space.height - child.height)
        }
        if (index != null && price != null) {
            ChartLabel(price, time, colors.onSurface, Modifier.align(anchor(index, scale[index] < .65f)))
        } else {
            ChartLabel("${if (high == low) "Flat" else "High"}  ${number(points[high])}", null,
                if (high < regularCount) color else neutral, Modifier.align(anchor(high, true)))
            if (high != low) ChartLabel("Low  ${number(points[low])}", null,
                if (low < regularCount) color else neutral, Modifier.align(anchor(low, false)))
        }
    }
}

@Composable
private fun ChartLabel(label: String, detail: String?, tint: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.padding(horizontal = 6.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
        .border(1.dp, tint.copy(alpha = .38f), shape).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = tint)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
