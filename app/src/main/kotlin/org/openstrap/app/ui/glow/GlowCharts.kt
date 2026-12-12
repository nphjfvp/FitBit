package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openstrap.app.ui.theme.FunnelSans
import org.openstrap.app.ui.glow.draw.ChartInk
import org.openstrap.app.ui.glow.draw.chartHairline
import org.openstrap.app.ui.theme.Ink

/*
 * Charts for glow cards. The card's colour carries the mood, so the marks are white: lines get a soft halo, and grids,
 * guides and bars are solid (spec 2.7). Only the digits are made of dots.
 */

private val Muted = Ink.Tertiary
/** Grid rows and stage guides: solid, white at 8%, 1 dp. */
private val Grid = ChartInk.Grid
/** A target, goal or average across a chart: solid, white at 40%, 1 dp. */
internal val Target = ChartInk.Target

internal val axisText = TextStyle(color = Muted, fontSize = 10.sp, fontFamily = FunnelSans)
private val readoutText = TextStyle(color = Ink.Primary, fontSize = 12.sp, fontFamily = FunnelSans)

/** A solid horizontal hairline across the chart: a grid row by default, or a target in [color]. */
internal fun DrawScope.gridLine(y: Float, color: Color = Grid, x0: Float = 0f, x1: Float = size.width) = chartHairline(y, color, x0, x1)

/*
 * Chart text is measured in each chart's drawWithCache block, once per size and data, and only drawn on each frame:
 * measuring in draw churned the measurer's small cache on every scrub frame.
 */

/** A label measured once ([TextMeasurer.measure]) and drawn at [x], [align] of its width left of it, kept on the chart. */
internal fun DrawScope.text(r: TextLayoutResult, x: Float, y: Float, align: Float = 0f) {
    drawText(r, topLeft = Offset((x - r.size.width * align).coerceIn(0f, size.width - r.size.width), y))
}

/** The average's label: the axis text a touch brighter. */
internal val averageText = axisText.copy(color = Ink.Strong)
/** A [NormalTrend]'s band label and day labels. */
internal val trendLabelText = axisText.copy(fontSize = 12.sp)

/** The touch readout: a dark glass pill with white text, above [anchorY] when there's room, else below. */
internal fun DrawScope.readout(m: TextMeasurer, s: String, x: Float, anchorY: Float) {
    val r = m.measure(s, readoutText)
    val bw = r.size.width + 18.dp.toPx()
    val bh = r.size.height + 10.dp.toPx()
    val bx = (x - bw / 2).coerceIn(0f, (size.width - bw).coerceAtLeast(0f))
    val by = (anchorY - bh - 12.dp.toPx()).let { if (it < 0f) anchorY + 12.dp.toPx() else it }
    drawRoundRect(Ink.ScrimDeep, Offset(bx, by), Size(bw, bh), CornerRadius(bh / 2))
    drawRoundRect(Ink.Line, Offset(bx, by), Size(bw, bh), CornerRadius(bh / 2), style = Stroke(1.dp.toPx()))
    drawText(r, topLeft = Offset(bx + 9.dp.toPx(), by + 5.dp.toPx()))
}

/** A solid vertical guide under the finger. */
internal fun DrawScope.guide(x: Float, bottom: Float) = drawLine(Target, Offset(x, 0f), Offset(x, bottom), strokeWidth = 1.dp.toPx())

/** [labels] measured in [style], for a chart's cache block. */
internal fun TextMeasurer.measureAll(labels: List<String>, style: TextStyle = axisText): List<TextLayoutResult> =
    labels.map { measure(it, style) }

/** Bottom axis labels, measured, spread evenly from the left edge to the right edge. */
internal fun DrawScope.axis(labels: List<TextLayoutResult>, y: Float) {
    if (labels.isEmpty()) return
    labels.forEachIndexed { i, l ->
        val f = if (labels.size == 1) 0f else i / (labels.size - 1f)
        text(l, size.width * f, y, align = f)
    }
}

/** A chart's cache block that draws nothing (no data yet). */
internal fun CacheDrawScope.nothing() = onDrawBehind {}
