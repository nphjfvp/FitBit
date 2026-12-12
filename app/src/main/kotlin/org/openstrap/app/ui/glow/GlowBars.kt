package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstrap.app.ui.theme.Ink

/*
 * Bars, legend and rings for glow cards.
 */

/* ------------------------------------------------------------------------------------------------ */

/**
 * One part of a [SegmentBar]: as long as its [weight] against the others, in [color]. A part under way is [filled]
 * that share of its length from the start in [fill], over its own colour.
 */
@androidx.compose.runtime.Immutable
data class Segment(val weight: Float, val color: Color, val filled: Float = 0f, val fill: Color = Color.Unspecified)

/**
 * The segment bar (chart kit): one bar split into parts side by side, [gap] apart, each rounded by [corner] and the
 * bar's two ends by [ends]. Zones, stages, effort steps, rounds and the goal's workouts are all drawn with it, so
 * they read as one kind of bar. A part with no weight is left out, and nothing draws without any.
 */
@Composable
// The parts arrive whole with each reading and never change in place.
fun SegmentBar(
    segments: List<Segment>,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    gap: Dp = 2.dp,
    corner: Dp = height / 2,
    ends: Dp = corner,
) {
    if (segments.none { it.weight > 0f }) return
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(corner)
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().height(height).clip(androidx.compose.foundation.shape.RoundedCornerShape(ends)),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap),
    ) {
        segments.forEach { s ->
            if (s.weight <= 0f) return@forEach
            Box(Modifier.weight(s.weight).fillMaxHeight().clip(shape).background(s.color)) {
                if (s.filled > 0f) Box(Modifier.fillMaxWidth(s.filled.coerceAtMost(1f)).fillMaxHeight().clip(shape).background(s.fill))
            }
        }
    }
}

/**
 * The zone bar (chart kit): how a workout's time was spent, a thin bar split by the seconds in each heart rate zone,
 * easy to max, in the zone colours. Zones with no time are left out, and nothing draws without any. Square parts in
 * a bar with round ends by default, as the cards draw it. The summary and share boards round each part ([corner]).
 */
@Composable
fun ZoneBar(
    zoneSeconds: List<Int>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    gap: Dp = 2.dp,
    corner: Dp = 0.dp,
    ends: Dp = height / 2,
) {
    val segments = remember(zoneSeconds, colors) { zoneSeconds.mapIndexed { z, secs -> Segment(secs.toFloat(), colors[z % colors.size]) } }
    SegmentBar(segments, modifier, height, gap, corner, ends)
}

/** How a [Legend] lays its keys out: in a row, wrapping onto more rows, or spread across the width. */
enum class LegendLayout { Row, Flow, Spread }

/**
 * A chart's legend (chart kit): each colour as an 8 dp [swatch], round or square, and its name in Secondary. Keys sit
 * 16 dp apart in a row by default ([layout]).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
// The keys arrive whole with each chart and never change in place.
fun Legend(
    items: List<Pair<String, Color>>,
    modifier: Modifier = Modifier,
    swatch: androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.CircleShape,
    layout: LegendLayout = LegendLayout.Row,
) {
    val keys: @Composable () -> Unit = {
        items.forEach { (name, color) ->
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(color, swatch))
                Spacer(Modifier.width(Space.S8))
                androidx.compose.material3.Text(
                    name, color = Ink.Secondary, style = GlowType.secondary, maxLines = 1,
                )
            }
        }
    }
    val apart = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.S16)
    when (layout) {
        LegendLayout.Row -> androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = apart) { keys() }
        LegendLayout.Spread -> androidx.compose.foundation.layout.Row(
            modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        ) { keys() }
        LegendLayout.Flow -> androidx.compose.foundation.layout.FlowRow(
            modifier, horizontalArrangement = apart,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.S8),
        ) { keys() }
    }
}

/**
 * The fill bar (chart kit): a pill [height] tall, a faint white track the whole way and [color] from the start to
 * [share] of it. A day toward its goal, an edge card's progress, a stage's share of the night.
 */
@Composable
fun FillBar(share: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val shape = androidx.compose.foundation.shape.CircleShape
    Box(modifier.fillMaxWidth().height(height).background(Ink.Faint, shape)) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(color, shape))
    }
}

/** A [FillBar]'s track: white at 8%. */

/**
 * The progress ring (chart kit): a circle of white at the [track] ink the whole way round and, from the top clockwise, the
 * [share] of it in [color] with round caps, [stroke] thick, inside the box it's given. [share] is read in draw, so a
 * ring that runs with a clock redraws without composing again.
 */
@Composable
fun ProgressRing(share: () -> Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 8.dp, track: Color = Ink.Edge) {
    Canvas(modifier) {
        val w = stroke.toPx()
        val at = Offset(w / 2, w / 2)
        val box = Size(size.width - w, size.height - w)
        drawArc(track, 0f, FULL_TURN, false, at, box, style = Stroke(w))
        val sweep = FULL_TURN * share().coerceIn(0f, 1f)
        if (sweep > 0f) drawArc(color, RING_START, sweep, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** A ring's track: white at 10%. */

/** A whole turn, and the ring's start at the top, in degrees. */
private const val FULL_TURN = 360f
private const val RING_START = -90f
