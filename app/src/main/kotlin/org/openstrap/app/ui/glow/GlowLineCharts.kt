package org.openstrap.app.ui.glow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstrap.app.R
import org.openstrap.app.ui.components.rememberScrubHaptics
import org.openstrap.app.ui.components.scrub
import org.openstrap.app.ui.glow.draw.ChartInk
import org.openstrap.app.ui.glow.draw.drawGhostLine
import org.openstrap.app.ui.glow.draw.drawLineChartBody
import org.openstrap.app.ui.glow.draw.drawLineChartEnd
import org.openstrap.app.ui.glow.draw.ghostLinePaths
import org.openstrap.app.ui.glow.draw.lineChartPaths
import org.openstrap.app.ui.glow.draw.ghostLineGeometry
import org.openstrap.app.ui.glow.draw.lineChartGeometry
import kotlin.math.roundToInt
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.ui.theme.Ink

/*
 * The line and trend charts: the day line, the ghost line, the trend dots, the plain line and the peak bars.
 */

/* ------------------------------------------------------------------------------------------------ */

/**
 * A day of readings as one smooth white line with a faint halo, a soft fill, three hairline grid rows, a solid
 * average line and a glowing dot on the latest value. [values] are evenly spaced; nulls break the line.
 */
@Composable
fun GlowLineChart(
    values: List<Float?>,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
    labels: List<String> = emptyList(),
    showAverage: Boolean = true,
    /** The line's colour; white suits glow cards, a metric colour can suit a black panel. */
    color: Color = Ink.Primary,
    /** A fixed value axis (e.g. 0..100 for scores); null fits the data. */
    yRange: ClosedFloatingPointRange<Float>? = null,
    /** A usual range drawn as a band of the colour at 12%, no edge lines (e.g. your normal). */
    band: ClosedFloatingPointRange<Float>? = null,
    /** The readings, by index, to shade lightly behind the line (e.g. the hours asleep); null for none. */
    shade: IntRange? = null,
    /** How the average label prints a value. */
    format: (Float) -> String = { it.roundToInt().toString() },
    /**
     * Scrubbing that moves the card's headline instead of a readout (spec 2.7): the reading under the finger, or null
     * on release. Used without [describe].
     */
    onScrub: ((Int?) -> Unit)? = null,
    /** Text for the touch readout at a reading; null turns scrubbing off. */
    describe: ((index: Int, value: Float) -> String)? = null,
) {
    val m = rememberTextMeasurer()
    // Read while drawing: the average is only known there.
    val resources = LocalResources.current
    var touchX by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableStateOf(0f) }
    val inset = with(androidx.compose.ui.platform.LocalDensity.current) { 7.dp.toPx() }
    val scrubbing = describe != null || onScrub != null
    val tick = rememberScrubHaptics()
    Spacer(
        modifier.fillMaxWidth().height(height)
            .onSizeChanged { width = it.width.toFloat() }
            .let {
                if (!scrubbing) it else it.scrub(values) { x ->
                    touchX = x
                    val i = x?.let { tx -> nearestReading(values, tx, width, inset) }
                    tick(i, values, band, true)
                    onScrub?.invoke(i)
                }
            }
            .drawWithCache {
                // The shared line geometry ([lineChartGeometry]), as a widget's chart draws it.
                val g = lineChartGeometry(
                    values, size.width, size.height, density, inset, axis = labels.isNotEmpty(), yRange = yRange, band = band,
                ) ?: return@drawWithCache nothing()
                val paths = lineChartPaths(g, color, density)
                val average = if (showAverage) {
                    m.measure(resources.getString(R.string.glow_metrics_chart_average, format(g.average)), averageText)
                } else {
                    null
                }
                val axisLabels = m.measureAll(labels)
                val h = g.plotBottom
                onDrawBehind {
                    if (shade != null) {
                        val x0 = g.xOf(shade.first)
                        val box = Size(g.xOf(shade.last) - x0, g.plotBottom - g.top)
                        drawRect(Ink.Faint, Offset(x0, g.top), box)
                    }
                    drawLineChartBody(g, paths, color)

                    if (average != null) {
                        val y = g.averageY
                        gridLine(y, Target)
                        text(average, size.width, y - 16.dp.toPx(), align = 1f)
                    }

                    drawLineChartEnd(g, color)

                    axis(axisLabels, h + 4.dp.toPx())

                    // Scrubbing: the reading nearest the finger (gaps are skipped, not bridged). Read here, so a scrub
                    // only redraws.
                    val tx = touchX
                    if (scrubbing && tx != null) {
                        val i = nearestReading(values, tx, size.width, inset)
                        if (i != null) {
                            val p = Offset(g.xOf(i), g.yOf(values[i]!!))
                            guide(p.x, h)
                            drawCircle(Ink.ScrimDeep, 6.dp.toPx(), p)
                            drawCircle(color, 4.dp.toPx(), p)
                            if (describe != null) readout(m, describe(i, values[i]!!), p.x, p.y)
                        }
                    }
                }
            },
    )
}

/** Your normal behind a chart: a band of the ink at 12% (spec 2.7). */
private const val NormalBandAlpha = ChartInk.NORMAL_BAND_ALPHA

/** The reading nearest [x] on a line chart [width] wide, its ends [inset] in; gaps are skipped, not bridged. */
internal fun nearestReading(values: List<Float?>, x: Float, width: Float, inset: Float): Int? {
    if (values.isEmpty() || width <= inset * 2) return null
    val near = ((x - inset) / (width - inset * 2) * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1)
    return (0..values.size).asSequence().flatMap { d -> sequenceOf(near - d, near + d) }
        .firstOrNull { it in values.indices && values[it] != null && kotlin.math.abs(it - near) <= values.size / 48 + 1 }
}

/* ------------------------------------------------------------------------------------------------ */

/**
 * The ghost line of your usual (chart kit): [today] so far as a solid line in [color] ending in a dot, and [usual]
 * by this time of day as a solid ghost line at 35% white behind it, when there is one. Both are evenly spaced over the same span
 * (a day, say) on a value axis from 0 to [max]; nulls in [today] are the hours still to come.
 */
@Composable
fun GhostLine(today: List<Float?>, color: Color, max: Float, modifier: Modifier = Modifier, usual: List<Float>? = null, height: Dp = 56.dp) {
    Spacer(
        modifier.fillMaxWidth().height(height).drawWithCache {
            // The shared ghost line geometry ([ghostLineGeometry]), as a widget's chart draws it.
            val g = ghostLineGeometry(today, usual, max, size.width, size.height, density) ?: return@drawWithCache nothing()
            val paths = ghostLinePaths(g, density)
            onDrawBehind { drawGhostLine(g, paths, color) }
        },
    )
}

/* ------------------------------------------------------------------------------------------------ */

/**
 * Trend dots (chart kit): a few days as dots joined by a faint line, the last (today) the only full dot, with a ring.
 * Days with no value are left out of the line. With a [band] (your normal) it's drawn dim behind the dots, and days
 * outside it are lit up while those inside stay dim.
 */
@Composable
fun TrendDots(values: List<Int?>, modifier: Modifier = Modifier, height: Dp = 52.dp, band: ClosedFloatingPointRange<Float>? = null) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val known = values.filterNotNull()
        if (known.isEmpty()) return@Canvas
        val ring = 11.dp.toPx()
        val lo = minOf(known.min().toFloat(), band?.start ?: Float.MAX_VALUE) - 5f
        val hi = maxOf(known.max().toFloat(), band?.endInclusive ?: -Float.MAX_VALUE).plus(5f).coerceAtLeast(lo + 1f)
        fun xOf(i: Int) = ring + i / (values.size - 1f).coerceAtLeast(1f) * (size.width - ring * 2)
        fun yOf(v: Float) = ring + (size.height - ring * 2) * (1f - (v - lo) / (hi - lo))
        band?.let { b ->
            val y0 = yOf(b.endInclusive)
            drawRoundRect(Ink.Edge, Offset(0f, y0), Size(size.width, yOf(b.start) - y0), CornerRadius(6.dp.toPx()))
        }
        val pts = values.mapIndexedNotNull { i, v -> v?.let { i to Offset(xOf(i), yOf(it.toFloat())) } }
        pts.zipWithNext { (_, a), (_, b) -> drawLine(Ink.Disabled, a, b, 1.5.dp.toPx()) }
        pts.forEach { (i, p) ->
            val outside = band != null && values[i]!!.toFloat() !in band
            if (i == values.lastIndex) {
                drawCircle(Ink.Tertiary, ring, p, style = Stroke(1.dp.toPx()))
                drawCircle(Ink.Primary, 6.dp.toPx(), p)
            } else drawCircle(if (outside) Ink.Primary else Ink.Tertiary, 4.dp.toPx(), p)
        }
    }
}

/**
 * A detail's chart over days (chart kit, trend dots on a detail): each day's value as a dot on a line in [color], your
 * normal as a dim band behind them with its [bandLabel], days inside it dim and days outside it lit with a halo
 * ([levels]). At a gap in the days the line stops and starts again, nothing joins it. [labels] go under each dot when there's one a day,
 * otherwise spread across. Holding scrubs: [onScrub] gets the point under the finger, or null on release, so the
 * headline can follow it (spec 2.7).
 */
@Composable
internal fun NormalTrend(
    values: List<Float?>,
    // Arrives whole with each day and never changes in place, as before its type moved to presentation.
    levels: List<DetailCopy.Level?>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 230.dp,
    labels: List<String> = emptyList(),
    band: ClosedFloatingPointRange<Float>? = null,
    bandLabel: String? = null,
    onScrub: ((Int?) -> Unit)? = null,
) {
    val m = rememberTextMeasurer()
    var touchX by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableStateOf(0f) }
    val inset = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toPx() }
    val tick = rememberScrubHaptics()
    Spacer(
        modifier.fillMaxWidth().height(height)
            .onSizeChanged { width = it.width.toFloat() }
            .let {
                if (onScrub == null) it else it.scrub(values) { x ->
                    touchX = x
                    val i = x?.let { tx -> nearestReading(values, tx, width, inset) }
                    tick(i, values, band, true)
                    onScrub(i)
                }
            }
            .drawWithCache {
                // Labels measured and points placed once per size and data. The scrub is read in draw only.
                val known = values.filterNotNull()
                if (known.isEmpty()) return@drawWithCache nothing()
                val axisH = if (labels.isEmpty()) 0f else 24.dp.toPx()
                // Fewer, bigger dots for a week; a month or a year of them get smaller.
                val scale = when {
                    values.size <= 7 -> 1f
                    values.size <= 31 -> 0.55f
                    else -> 0.4f
                }
                // The band's label has a row of its own above the plot, clear of the biggest halo, so it never sits on a point
                // or the line wherever the data goes. A swatch of the band's colour ties it to the band.
                val bandText = bandLabel?.takeIf { band != null }?.let { m.measure(it, trendLabelText) }
                val labelH = bandText?.size?.height?.toFloat()
                val top = (labelH?.plus(6.dp.toPx()) ?: 0f) + 14.dp.toPx() * scale + 4.dp.toPx()
                val h = size.height - axisH - 16.dp.toPx()
                val lo0 = minOf(known.min(), band?.start ?: Float.MAX_VALUE)
                val hi0 = maxOf(known.max(), band?.endInclusive ?: -Float.MAX_VALUE)
                val pad = ((hi0 - lo0) * 0.12f).coerceAtLeast(0.5f)
                val lo = lo0 - pad
                val hi = hi0 + pad
                fun xOf(i: Int) = inset + i / (values.size - 1f).coerceAtLeast(1f) * (size.width - inset * 2)
                fun yOf(v: Float) = top + (h - top) * (1f - (v - lo) / (hi - lo))
                val pts = values.mapIndexedNotNull { i, v -> v?.let { i to Offset(xOf(i), yOf(it)) } }
                val stroke = 2.4.dp.toPx() * (0.6f + 0.4f * scale)
                val dim = lerp(color, Color.Black, 0.5f)
                val perDay = labels.size == values.size
                val dayLabels = m.measureAll(labels, if (perDay) trendLabelText else axisText)
                onDrawBehind {
                    band?.let { b ->
                        val y0 = yOf(b.endInclusive)
                        drawRoundRect(color.copy(alpha = NormalBandAlpha), Offset(0f, y0), Size(size.width, yOf(b.start) - y0), CornerRadius(12.dp.toPx()))
                        if (bandText != null && labelH != null) {
                            val w = bandText.size.width
                            val sw = 14.dp.toPx()
                            val x = size.width - w
                            drawRoundRect(color.copy(alpha = 0.35f), Offset(x - sw - 6.dp.toPx(), labelH / 2 - 4.dp.toPx()), Size(sw, 8.dp.toPx()), CornerRadius(3.dp.toPx()))
                            text(bandText, size.width, 0f, align = 1f)
                        }
                    }

                    pts.zipWithNext { (i, a), (j, b) ->
                        // A missing day between two dots: the line stops there.
                        if (j - i == 1) drawLine(color.copy(alpha = 0.85f), a, b, stroke, StrokeCap.Round)
                    }
                    pts.forEach { (i, p) ->
                        when (levels.getOrNull(i)) {
                            org.openstrap.app.presentation.DetailCopy.Level.Above,
                            org.openstrap.app.presentation.DetailCopy.Level.Below,
                            -> {
                                val lit = lerp(color, Color.White, 0.3f)
                                drawCircle(lit.copy(alpha = 0.35f), 14.dp.toPx() * scale, p)
                                drawCircle(lit, 7.dp.toPx() * scale, p)
                            }
                            else -> {
                                drawCircle(dim, 5.dp.toPx() * scale, p)
                                drawCircle(color, 5.dp.toPx() * scale, p, style = Stroke(2.dp.toPx() * scale.coerceAtLeast(0.6f)))
                            }
                        }
                    }

                    if (perDay) dayLabels.forEachIndexed { i, l -> text(l, xOf(i), size.height - axisH + 6.dp.toPx(), align = 0.5f) }
                    else axis(dayLabels, size.height - axisH + 6.dp.toPx())

                    val tx = touchX
                    if (onScrub != null && tx != null) {
                        nearestReading(values, tx, size.width, inset)?.let { i ->
                            val p = Offset(xOf(i), yOf(values[i]!!))
                            guide(p.x, h)
                            drawCircle(Ink.ScrimDeep, 8.dp.toPx(), p)
                            drawCircle(Ink.Primary, 5.dp.toPx(), p)
                        }
                    }
                }
            },
    )
}

/** Which readings a [PlainLine] marks with a dot. The highest also gets a hairline along the foot. */
enum class LineDots { None, Last, Ends, Highest }

/**
 * A plain line (chart kit): readings edge to edge in [color], no grid and no numbers, the low and high 4 dp in from the
 * foot and the top. Gaps are bridged. [smooth] bends it through the midpoints, each reading the control point, so it
 * never overshoots, else it runs straight from reading to reading. [dots] marks readings in the colour at full strength.
 * [day] gives a reading's day by its index, so a break shows as one; without it they stand evenly apart.
 */
@Composable
// The readings arrive whole with each update and never change in place.
fun PlainLine(
    values: List<Float?>,
    color: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    smooth: Boolean = true,
    dots: LineDots = LineDots.None,
    stroke: Dp = 2.5.dp,
    day: ((Int) -> Long)? = null,
) {
    val points = values.withIndex().mapNotNull { (i, v) -> v?.let { i to it } }
    if (points.size < 2) return
    Spacer(
        modifier.fillMaxWidth().height(height).drawWithCache {
            // Built once per size and readings, not on every draw.
            val inset = 4.dp.toPx()
            val lo = points.minOf { it.second }
            val hi = points.maxOf { it.second }.let { if (it - lo < 1f) lo + 1f else it }
            val p = points.map { (i, v) ->
                val x = lineShare(i, values.size, day)
                Offset(inset + x * (size.width - 2 * inset), inset + (hi - v) / (hi - lo) * (size.height - 2 * inset))
            }
            val path = Path().apply {
                moveTo(p[0].x, p[0].y)
                for (k in 1 until p.size) {
                    if (smooth) quadraticTo(p[k - 1].x, p[k - 1].y, (p[k - 1].x + p[k].x) / 2, (p[k - 1].y + p[k].y) / 2)
                    else lineTo(p[k].x, p[k].y)
                }
                if (smooth) lineTo(p.last().x, p.last().y)
            }
            val line = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dot = color.copy(alpha = 1f)
            val marked = when (dots) {
                LineDots.None -> emptyList()
                LineDots.Last -> listOf(p.last())
                LineDots.Ends -> listOf(p.first(), p.last())
                LineDots.Highest -> listOf(p[points.indices.maxBy { points[it].second }])
            }
            val r = (if (dots == LineDots.Highest) 3.5.dp else 4.dp).toPx()
            onDrawBehind {
                if (dots == LineDots.Highest) gridLine(size.height - ChartInk.HAIRLINE_DP * density / 2, Ink.Edge)
                drawPath(path, color, style = line)
                marked.forEach { drawCircle(dot, r, it) }
            }
        },
    )
}

/** How far along a line of [count] readings the one at [i] stands, 0 to 1: by its [day] unless they are all on one. */
internal fun lineShare(i: Int, count: Int, day: ((Int) -> Long)?): Float {
    val first = day?.invoke(0) ?: 0
    val span = day?.let { it(count - 1) - first } ?: 0
    return if (day != null && span > 0) (day(i) - first).toFloat() / span else i / (count - 1f)
}

/**
 * Peak bars (chart kit): each round's peak heart rate as a column [gap] apart, as tall as it sits between a little
 * under the lowest and the highest, never under a third of the [height], in the colour [colorOf] gives its peak. A
 * round without a peak, or still to come up to [rounds], is a faint stub.
 */
@Composable
// The peaks arrive whole with each round and never change in place.
fun PeakBars(
    peaks: List<Int?>,
    colorOf: (Int) -> Color,
    modifier: Modifier = Modifier,
    height: Dp = 72.dp,
    rounds: Int = peaks.size,
    corner: Dp = 5.dp,
) {
    val known = peaks.filterNotNull()
    val lo = (known.minOrNull() ?: 0) - PEAK_FLOOR_BPM
    val hi = known.maxOrNull() ?: 1
    Canvas(modifier.fillMaxWidth().height(height)) {
        val n = rounds.coerceAtLeast(peaks.size).coerceAtLeast(1)
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val p = peaks.getOrNull(i)
            val h = if (p == null || hi <= lo) 4.dp.toPx() else (PEAK_LEAST + (1f - PEAK_LEAST) * (p - lo) / (hi - lo)) * size.height
            val c = if (p == null) Ink.Edge else colorOf(p)
            drawRoundRect(c, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(corner.toPx()))
        }
    }
}

/** How far under the lowest peak a [PeakBars] column starts, in bpm, and the shortest a column with a peak is. */
private const val PEAK_FLOOR_BPM = 8
private const val PEAK_LEAST = 0.35f

/**
 * A heart rate line drawn step by step (the workout's zone line, the day's range chart): the line from reading `i` to
 * `i + 1` of [count] in the colour [colorOf] gives step `i`, [stroke] wide with round caps. [at] places a reading, and
 * a null from either leaves that step out, so a missing reading or a gap breaks the line.
 */
internal inline fun DrawScope.drawZoneLine(count: Int, stroke: Float, at: (Int) -> Offset?, colorOf: (Int) -> Color?) {
    for (i in 0 until count - 1) {
        val a = at(i)
        val b = at(i + 1)
        if (a == null || b == null) continue
        colorOf(i)?.let { drawLine(it, a, b, strokeWidth = stroke, cap = StrokeCap.Round) }
    }
}
