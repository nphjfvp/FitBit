package org.openstrap.app.ui.glow.pictures

import org.openstrap.app.ui.theme.Greys
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstrap.app.data.SleepHistory
import org.openstrap.app.presentation.StageSpan
import org.openstrap.app.ui.glow.draw.ChartInk
import org.openstrap.app.ui.glow.draw.stageColor
import org.openstrap.app.ui.glow.drawZoneLine
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import org.openstrap.app.ui.theme.Ink

/*
 * The line-like pictures (spec 2.7): Heart rate's day line through your resting band, Stress's day strip, Skin
 * temperature's dial, Sleep regularity's bed and wake bars and the day with the naps on it. Each draws in its metric's
 * ink to fill its modifier, solid, never dotted or dashed and with no digits (but the dial's reading). The geometry is
 * in plain functions so it is tested without a screen.
 */

/* ------------------------------------------------------------------------------------------------ */
/* Where a picture sits on its card                                                                  */
/* ------------------------------------------------------------------------------------------------ */

/** The least room a picture takes when its modifier gives it none. */
private fun Modifier.pictureArea(size: PictureSize): Modifier =
    if (size == PictureSize.Small) defaultMinSize(136.dp, 60.dp) else defaultMinSize(324.dp, 70.dp)

/** Your normal behind a picture: the ink at 12% (spec 2.7). */
private fun Color.normalBand(): Color = copy(alpha = ChartInk.NORMAL_BAND_ALPHA)

/** A level inside your normal is drawn a little dimmer than one outside it. */
internal const val INSIDE_ALPHA = 0.7f

/* ------------------------------------------------------------------------------------------------ */
/* Heart rate: the day's line through your resting band                                              */
/* ------------------------------------------------------------------------------------------------ */

/** The values a line spans top to bottom: its readings and the band, with a little room above and under. */
internal data class LineScale(val lo: Float, val hi: Float) {
    /** How far down the picture [v] sits, 0 at the top. */
    fun down(v: Float): Float = ((hi - v) / (hi - lo)).coerceIn(0f, 1f)
}

/** The scale for [values] and [band], or null with no reading. Never flatter than 10 units, so a still line sits mid. */
internal fun lineScale(values: List<Float?>, band: ClosedFloatingPointRange<Float>?): LineScale? {
    val known = values.filterNotNull()
    if (known.isEmpty()) return null
    var lo = minOf(known.min(), band?.start ?: Float.MAX_VALUE)
    var hi = maxOf(known.max(), band?.endInclusive ?: -Float.MAX_VALUE)
    if (hi - lo < 10f) {
        val mid = (hi + lo) / 2
        lo = mid - 5f
        hi = mid + 5f
    }
    val pad = (hi - lo) * 0.08f
    return LineScale(lo - pad, hi + pad)
}

/** The fraction across the day of reading [i] of [slots]. */
internal fun slotX(i: Int, slots: Int): Float = if (slots <= 1) 1f else i / (slots - 1f)

/** The index of the latest reading, or null with none. */
internal fun lastReading(values: List<Float?>): Int? = values.indexOfLast { it != null }.takeIf { it >= 0 }

/**
 * Heart rate's picture (spec 2.7, Line): the day's readings as a solid 2 dp line in [ink] through your resting [band],
 * drawn as the ink at 12% with no edge lines. [values] are the day's buckets in order, a null a gap that breaks the
 * line, over [slots] buckets for the whole day (more than the readings so far leaves the hours to come empty). Parts
 * inside the band are a little dimmer, the latest reading a dot.
 */
@Composable
// The readings arrive whole with each update and never change in place.
fun DayLine(
    values: List<Float?>,
    band: ClosedFloatingPointRange<Float>?,
    ink: Color,
    size: PictureSize,
    modifier: Modifier = Modifier,
    slots: Int = values.size,
) {
    val scale = lineScale(values, band)
    Canvas(modifier.pictureArea(size)) {
        if (scale == null) return@Canvas
        val pad = 4.dp.toPx()
        val h = this.size.height - 2 * pad
        val w = this.size.width - 2 * pad
        fun y(v: Float) = pad + scale.down(v) * h
        if (band != null) {
            val top = y(band.endInclusive)
            drawRoundRect(ink.normalBand(), Offset(0f, top), Size(this.size.width, (y(band.start) - top).coerceAtLeast(1f)), CornerRadius(4.dp.toPx()))
        }
        fun inside(v: Float) = band != null && v in band
        val at = { i: Int -> values.getOrNull(i)?.let { Offset(pad + slotX(i, slots) * w, y(it)) } }
        drawZoneLine(values.size, 2.dp.toPx(), at) { i ->
            val a = values[i]!!
            val b = values[i + 1]!!
            if (inside(a) && inside(b)) ink.copy(alpha = INSIDE_ALPHA) else ink
        }
        lastReading(values)?.let { i -> at(i)?.let { drawCircle(ink, 3.5.dp.toPx(), it) } }
    }
}

/* ------------------------------------------------------------------------------------------------ */
/* Stress: the day as one strip, calm to high                                                         */
/* ------------------------------------------------------------------------------------------------ */

/** One stretch of the strip: from [x0] to [x1] as fractions across, its stress as the ink's [alpha]. */
@Immutable
internal data class Stretch(val x0: Float, val x1: Float, val alpha: Float)

/** The ink's strength for a stress [level] 0 to 1: 0.15 calm to 1 high. */
internal fun stressAlpha(level: Float): Float = 0.15f + 0.85f * level.coerceIn(0f, 1f)

/** The stretches drawn for [levels] across [slots]: one per known level, a null or an hour to come left out. */
internal fun stripStretches(levels: List<Float?>, slots: Int = levels.size): List<Stretch> {
    val n = slots.coerceAtLeast(levels.size).coerceAtLeast(1)
    return levels.mapIndexedNotNull { i, l -> l?.let { Stretch(i / n.toFloat(), (i + 1) / n.toFloat(), stressAlpha(it)) } }
}

/**
 * Stress's picture (spec 2.7, Day strip): the day as one rounded strip, each stretch's stress in [levels] (0 calm to 1
 * high, null with no reading) as the strength of [ink]. [slots] is the whole day's stretches: the ones past [levels]
 * are hours to come and not drawn.
 */
@Composable
// The levels arrive whole with each update and never change in place.
fun DayStrip(levels: List<Float?>, ink: Color, size: PictureSize, modifier: Modifier = Modifier, slots: Int = levels.size) {
    val stretches = stripStretches(levels, slots)
    Canvas(modifier.pictureArea(size)) {
        val h = min((if (size == PictureSize.Small) 18.dp else 20.dp).toPx(), this.size.height)
        val top = (this.size.height - h) / 2
        val clip = Path().apply { addRoundRect(RoundRect(Rect(0f, top, this@Canvas.size.width, top + h), CornerRadius(h / 2))) }
        clipPath(clip) {
            // Each stretch reaches a hair over the next so no seam shows between them.
            stretches.forEach { s ->
                drawRect(ink.copy(alpha = s.alpha), Offset(s.x0 * this.size.width, top), Size((s.x1 - s.x0) * this.size.width + 0.5f, h))
            }
        }
    }
}

/* ------------------------------------------------------------------------------------------------ */
/* Skin temperature: a half dial centred on your normal                                               */
/* ------------------------------------------------------------------------------------------------ */

/** How far either way the dial reaches at least, in °C. */
const val DIAL_RANGE = 1.5f

/** Your normal's edge sits at most this share of the way to the dial's end, leaving the end for its zone. */
private const val DIAL_EDGE_SHARE = 0.6f

/** Tonight's marker sits at most this share of the way to the dial's end, so it never hides in the end's cap. */
private const val DIAL_MARKER_SHARE = 0.9f

/**
 * How far either way the dial reaches: [DIAL_RANGE], or wider when your [normal] (a deviation range in °C) is so wide
 * that its edges would leave no room for their zones, or tonight's [deviation] would be past the end. A wide normal
 * comes from nights that vary a lot, and the dial still reads as "inside your normal or past it".
 */
internal fun dialRange(deviation: Float?, normal: ClosedFloatingPointRange<Float>?): Float {
    val edge = normal?.let { kotlin.math.max(-it.start, it.endInclusive) } ?: 0f
    val tonight = deviation?.let { abs(it) } ?: 0f
    return maxOf(DIAL_RANGE, edge / DIAL_EDGE_SHARE, tonight / DIAL_MARKER_SHARE)
}

/**
 * The angle of [deviation] on the dial in degrees, maths style: 180 at the left end, 90 at the top for your normal, 0 at
 * the right end. Past [range] it stops at the end.
 */
internal fun dialAngle(deviation: Float, range: Float = DIAL_RANGE): Float = 90f - 90f * (deviation / range).coerceIn(-1f, 1f)

/** A half dial in a box: its [center] at the foot of the arc and its [radius]. */
internal data class DialFit(val center: Offset, val radius: Float)

/** The biggest half dial that fits [width] by [height] with [margin] all round, centred in the box. */
internal fun dialFit(width: Float, height: Float, margin: Float): DialFit {
    val r = min(width / 2 - margin, height - 2 * margin).coerceAtLeast(1f)
    return DialFit(Offset(width / 2, height / 2 + r / 2), r)
}

/** The point on a dial of [fit] at [angle] degrees, [inset] in from the arc. */
internal fun dialPoint(fit: DialFit, angle: Float, inset: Float = 0f): Offset {
    val a = Math.toRadians(angle.toDouble())
    val r = fit.radius - inset
    return Offset(fit.center.x + (r * cos(a)).toFloat(), fit.center.y - (r * sin(a)).toFloat())
}

/**
 * Skin temperature's picture (board HaloRecovery): a half dial reaching [dialRange] either side of your normal, a 6 dp
 * track of white at 10%, a short tick at the top for your normal, a cool zone just past the low edge of your [normal]
 * (a deviation range in °C, like -0.3..0.3) and a warm zone just past its high edge, and a light marker with a dark
 * ring at tonight's [deviation]. Centred in its modifier: on a Wide the card puts the number left and gives the dial a
 * square-ish box at the right. [ink] and [reading] are no longer drawn: the change is said
 * under the number.
 */
@Suppress("UnusedParameter", "UNUSED_PARAMETER")
@Composable
fun TempDial(
    deviation: Float?,
    normal: ClosedFloatingPointRange<Float>?,
    ink: Color,
    size: PictureSize,
    modifier: Modifier = Modifier,
    reading: String? = null,
) {
    Canvas(modifier.pictureArea(size)) {
        val track = 6.dp.toPx()
        val marker = 6.dp.toPx()
        val ring = 3.dp.toPx()
        val fit = dialFit(this.size.width, this.size.height, marker + ring / 2 + 1.dp.toPx())
        val box = Size(fit.radius * 2, fit.radius * 2)
        val corner = Offset(fit.center.x - fit.radius, fit.center.y - fit.radius)
        val round = Stroke(track, cap = StrokeCap.Round)
        drawArc(DialTrack, 180f, 180f, false, corner, box, style = round)
        val range = dialRange(deviation, normal)
        if (normal != null) {
            // Compose sweeps clockwise from 3 o'clock with y down, so a maths angle a is at -a. Each zone stops at its
            // end of the dial, never running on under it.
            val warmFrom = dialAngle(normal.endInclusive, range)
            val coolFrom = dialAngle(normal.start, range)
            drawArc(DialWarm, -warmFrom, min(DIAL_ZONE_SWEEP, warmFrom), false, corner, box, style = round)
            val coolSweep = min(DIAL_ZONE_SWEEP, HALF_TURN - coolFrom)
            drawArc(DialCool, -coolFrom - coolSweep, coolSweep, false, corner, box, style = round)
        }
        // Your normal, a short tick across the top of the arc.
        drawLine(
            Ink.Tertiary, dialPoint(fit, 90f, 8.dp.toPx()), dialPoint(fit, 90f, -4.dp.toPx()),
            1.5.dp.toPx(),
        )
        if (deviation != null) {
            val at = dialPoint(fit, dialAngle(deviation, range))
            drawCircle(Greys.Card, marker + ring / 2, at)
            drawCircle(DialMarker, marker - ring / 2, at)
        }
    }
}

/** How far each of the cool and warm zones runs past your normal, in degrees. */
private const val DIAL_ZONE_SWEEP = 34f
private const val HALF_TURN = 180f
private val DialTrack = Ink.Edge
private val DialCool = org.openstrap.app.ui.theme.MetricColors.temperatureCool.copy(alpha = 0.55f)
private val DialWarm = org.openstrap.app.ui.theme.MetricColors.temperatureWarm.copy(alpha = 0.55f)
private val DialMarker = Ink.Strong

/* ------------------------------------------------------------------------------------------------ */
/* Sleep regularity: the week's bed and wake bars                                                     */
/* ------------------------------------------------------------------------------------------------ */

/** A night's [bed] and [wake] times, or the usual ones. */
@Immutable
data class BedWake(val bed: LocalTime, val wake: LocalTime)

/** Minutes since the noon before the night, so a night never wraps: bed and wake. Wake is always after bed. */
internal fun sinceNoon(night: BedWake): Pair<Int, Int> {
    val bed = SleepHistory.minutesAfterNoon(night.bed)
    val wake = SleepHistory.minutesAfterNoon(night.wake).let { if (it <= bed) it + 24 * 60 else it }
    return bed to wake
}

/** How far either way of your usual a bed or wake time still counts as usual, in minutes. */
const val USUAL_BAND_MINUTES = 45

/**
 * Which [nights] are off [usual]: bed or wake more than [band] minutes from the usual time, either way. A night with no
 * record, or no usual yet, is never off.
 */
internal fun offNights(nights: List<BedWake?>, usual: BedWake?, band: Int = USUAL_BAND_MINUTES): List<Boolean> {
    if (usual == null) return nights.map { false }
    val (ub, uw) = sinceNoon(usual)
    return nights.map { n -> n != null && sinceNoon(n).let { (b, w) -> abs(b - ub) > band || abs(w - uw) > band } }
}

/** The span of minutes since noon a bed and wake picture covers: every night and the usual bands, with room. */
internal fun bedWakeSpan(nights: List<BedWake?>, usual: BedWake?, band: Int = USUAL_BAND_MINUTES): IntRange {
    val known = nights.filterNotNull().map(::sinceNoon)
    val u = usual?.let(::sinceNoon)
    val top = listOfNotNull(known.minOfOrNull { it.first }, u?.first?.minus(band)).minOrNull() ?: (10 * 60)
    val bottom = listOfNotNull(known.maxOfOrNull { it.second }, u?.second?.plus(band)).maxOrNull() ?: (20 * 60)
    return (top - 20)..(bottom + 20)
}

/** The fraction across the picture of night [i]'s bar centre, of [count]. */
internal fun nightX(i: Int, count: Int): Float = (i + 0.5f) / count.coerceAtLeast(1)

/**
 * Sleep regularity's picture (spec 2.7, Bed and wake bars): a night a column, oldest first, each a vertical bar from
 * bedtime down to wake, against bands of [ink] at 12% at your [usual] bed and wake times ([band] minutes either way).
 * Off nights ([offNights]) are in full ink, usual ones dimmer. A night with no record is left empty.
 */
@Composable
// The week arrives whole with each update and never changes in place.
fun BedWakeBars(
    nights: List<BedWake?>,
    usual: BedWake?,
    ink: Color,
    size: PictureSize,
    modifier: Modifier = Modifier,
    band: Int = USUAL_BAND_MINUTES,
) {
    val off = offNights(nights, usual, band)
    val span = bedWakeSpan(nights, usual, band)
    Canvas(modifier.pictureArea(size)) {
        val total = (span.last - span.first).coerceAtLeast(1).toFloat()
        fun y(m: Int) = (m - span.first) / total * this.size.height
        usual?.let(::sinceNoon)?.toList()?.forEach { m ->
            val top = y(m - band)
            drawRect(ink.normalBand(), Offset(0f, top), Size(this.size.width, y(m + band) - top))
        }
        val slot = this.size.width / nights.size.coerceAtLeast(1)
        val w = min(slot * 0.45f, (if (size == PictureSize.Small) 8.dp else 10.dp).toPx())
        nights.forEachIndexed { i, n ->
            if (n == null) return@forEachIndexed
            val (b, k) = sinceNoon(n)
            val cx = nightX(i, nights.size) * this.size.width
            val top = y(b)
            drawRoundRect(
                if (off[i]) ink else ink.copy(alpha = 0.45f),
                Offset(cx - w / 2, top), Size(w, (y(k) - top).coerceAtLeast(w)), CornerRadius(w / 2),
            )
        }
    }
}

/* ------------------------------------------------------------------------------------------------ */
/* Naps: the day with the nap on it                                                                   */
/* ------------------------------------------------------------------------------------------------ */

/** A nap from [start] to [end] (epoch seconds) with its [stages], empty when the strap gave none. */
@Immutable
data class Nap(val start: Long, val end: Long, val stages: List<StageSpan> = emptyList())

/** One part of a nap on the day: [stage] (null for a nap with no stages) from [x0] to [x1] as fractions across. */
internal data class NapPart(val stage: Int?, val x0: Float, val x1: Float)

/** A nap placed on the day: its pill from [x0] to [x1] and its [parts], fractions across. */
internal data class NapPlace(val x0: Float, val x1: Float, val parts: List<NapPart>)

/**
 * Each of [naps] placed on the day from [dayStart] to [dayEnd], as fractions across. A pill is never narrower than
 * [least], a fraction too, so a short nap still shows: it grows about its middle and its stages with it.
 */
internal fun napPlaces(naps: List<Nap>, dayStart: Long, dayEnd: Long, least: Float): List<NapPlace> {
    val day = (dayEnd - dayStart).coerceAtLeast(1).toFloat()
    fun f(t: Long) = ((t - dayStart) / day).coerceIn(0f, 1f)
    return naps.filter { it.end > dayStart && it.start < dayEnd }.map { nap ->
        val a = f(nap.start)
        val b = f(nap.end)
        val w = maxOf(b - a, least)
        val x0 = ((a + b) / 2 - w / 2).coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val len = (nap.end - nap.start).coerceAtLeast(1).toFloat()
        val parts = if (nap.stages.isEmpty()) listOf(NapPart(null, x0, x0 + w)) else nap.stages.sortedBy { it.start }.map { s ->
            NapPart(s.stage, x0 + w * ((s.start - nap.start) / len).coerceIn(0f, 1f), x0 + w * ((s.end - nap.start) / len).coerceIn(0f, 1f))
        }
        NapPlace(x0, x0 + w, parts)
    }
}

/** The nap strip's height on the day's hairline. */
private val NapStrip: Dp = 10.dp

/**
 * Naps' picture (spec 2.7, The day with the nap on it): the day from [dayStart] to [dayEnd] (epoch seconds, like 06:00
 * to 22:00) as a white hairline at 8%, each of [naps] as its stage strip in the stage colours at its time. A nap with no
 * stages is drawn in [ink]. No rim: naps have no usual.
 */
@Composable
// The naps arrive whole with each update and never change in place.
fun NapDay(naps: List<Nap>, dayStart: Long, dayEnd: Long, ink: Color, size: PictureSize, modifier: Modifier = Modifier) {
    Canvas(modifier.pictureArea(size)) {
        val h = min(NapStrip.toPx(), this.size.height)
        val mid = this.size.height / 2
        drawLine(ChartInk.Grid, Offset(0f, mid), Offset(this.size.width, mid), ChartInk.HAIRLINE_DP.dp.toPx())
        napPlaces(naps, dayStart, dayEnd, h / this.size.width.coerceAtLeast(1f)).forEach { p ->
            val clip = Path().apply {
                addRoundRect(RoundRect(Rect(p.x0 * this@Canvas.size.width, mid - h / 2, p.x1 * this@Canvas.size.width, mid + h / 2), CornerRadius(h / 2)))
            }
            clipPath(clip) {
                p.parts.forEach { part ->
                    drawRect(
                        part.stage?.let(::stageColor) ?: ink,
                        Offset(part.x0 * this.size.width, mid - h / 2), Size((part.x1 - part.x0) * this.size.width + 0.5f, h),
                    )
                }
            }
        }
    }
}
