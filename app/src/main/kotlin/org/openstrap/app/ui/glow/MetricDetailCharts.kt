package org.openstrap.app.ui.glow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.openstrap.app.R
import org.openstrap.app.data.DayStat
import org.openstrap.app.data.History
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.ChartPoint
import org.openstrap.app.presentation.DayClock
import org.openstrap.app.presentation.DayWords
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.Range
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.LatestReading
import org.openstrap.app.ui.dashboard.SleepCopy
import org.openstrap.app.ui.glow.pictures.DayStrip
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.theme.Corner
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.Space

/**
 * The night's readings of [metric] while asleep as a line to scrub, from falling asleep to waking ([SleepCopy.nightSeries]);
 * scrubbing moves the headline.
 */
@Composable
internal fun NightChart(metric: Metric, state: DayUiState, color: Color, onScrub: (DetailHeadline?) -> Unit) {
    val session = state.sleep
    val series = SleepCopy.nightSeries(state, metric)
    if (session == null || series.isEmpty()) {
        DetailEmpty(
            if (session == null) {
                SleepCopy.noNight(state.date == LocalDate.now())
            } else {
                stringResource(R.string.glow_metrics_none_asleep)
            },
        )
        return
    }
    val window = session.start..session.end
    // Heart rate and breathing come every few minutes in sleep, the rest more sparsely.
    val slot = if (metric == Metric.HeartRate || metric == Metric.Breathing) 5 * 60L else 15 * 60L
    val values = remember(series, window) { bucket(series, window, slot) }
    Column(Modifier.padding(top = Space.S8)) {
        DetailLineChart(
            values, color, listOf(clock(window.first), clock(window.last)), yRange = SPO2_AXIS.takeIf { metric == Metric.Spo2 },
            format = metric::format,
            onScrub = { i ->
                onScrub(i?.let { values[it] }?.let { v -> scrubAt(metric, v, window.first + i * slot, slot) })
            },
        )
        FirstReadingNote(series.minOf { it.x }, window.first)
    }
}

/**
 * The strap reads some vitals only once you are settled, so a night's line can start well after its axis does: when the
 * first reading at [first] comes over an hour after the night's [start], a note under the chart says when.
 */
@Composable
private fun FirstReadingNote(first: Long, start: Long) {
    if (first - start > LATE_START_S) Text(
        stringResource(R.string.glow_metrics_first_reading, clock(first)),
        color = GlowType.noteInk, style = GlowType.secondary, modifier = Modifier.padding(top = Space.S8, start = Space.S4),
    )
}

/** How long after falling asleep a night's first reading may come before the chart says so: an hour. */
private const val LATE_START_S = 60 * 60L

/** Blood oxygen's chart scale, so the lowest reading doesn't sit on the bottom edge: a fixed 80 to 100 %. */
private val SPO2_AXIS = 80f..100f

/**
 * The selected day's own chart, 200 dp tall whatever the data (the frame never moves with it, P1): steps by the hour,
 * the week of resting heart rates from your normal, or the day's readings as a line to scrub, which moves the headline
 * ([onScrub], null on release).
 */
@Composable
internal fun DayChart(metric: Metric, state: DayUiState, color: Color, hasValue: Boolean, normalOf: @Composable (Metric) -> History.Normal?, onScrub: (DetailHeadline?) -> Unit) {
    val day = state.dayStart..state.dayEnd
    val (series, window) = when (metric) {
        Metric.HeartRate -> state.heartRate to day
        Metric.Hrv -> state.hrv to day
        Metric.Spo2 -> state.spo2 to day
        Metric.Stress -> state.stress to day
        Metric.SkinTemperature -> state.skinTemperature to day
        Metric.Breathing -> state.breathRate to (state.sleep?.let { it.start..it.end } ?: day)
        else -> emptyList<ChartPoint>() to day
    }
    val empty = !hasValue || when (metric) {
        Metric.Steps -> false
        Metric.RestingHr -> state.restingTrend.none { it.value != null }
        else -> series.isEmpty()
    }
    if (empty) {
        DetailEmpty(
            if (metric == Metric.Breathing) {
                stringResource(R.string.glow_metrics_breathing_in_sleep)
            } else {
                stringResource(R.string.glow_metrics_none_this_day)
            },
        )
        return
    }
    Column(Modifier.padding(top = Space.S8)) {
        when (metric) {
            // Holding an hour puts its steps in the headline. The hour now is white (board HaloDetailSteps). Hours that
            // haven't happened yet are not drawn, rather than drawn as zero.
            Metric.Steps -> {
                val nowHour = java.time.LocalTime.now().hour.takeIf { state.date == LocalDate.now() }
                val hours = remember(state.hourlySteps, nowHour) {
                    state.hourlySteps.mapIndexed { h, v -> if (nowHour != null && h > nowHour) null else v }
                }
                DetailColumns(
                    hours, color, DayClock.HOUR_LABELS, alpha = 0.75f, highlight = nowHour,
                    format = { Units.count(Math.round(it), Units.DOT_LOCALE) },
                    onScrub = { h -> onScrub(h?.let { hourSteps(it, state.hourlySteps[it]) }) },
                )
            }
            // A vital: the week's nights as columns from your normal, the band behind them (rules, Vital).
            Metric.RestingHr -> {
                val normal = normalOf(Metric.RestingHr)
                DetailColumns(
                    state.restingTrend.map { it.value }, color, state.restingTrend.map { it.label },
                    highlight = state.restingTrend.indexOfLast { it.value != null },
                    baseline = normal?.mean, band = normal?.let { it.low..it.high },
                    bandLabel = stringResource(R.string.glow_detail_your_normal), format = { metric.format(it) },
                )
            }
            else -> {
                // Readings come every minute for heart rate, sparser for the rest.
                val slot = if (metric == Metric.HeartRate) 5 * 60L else 15 * 60L
                val values = remember(series, window) { bucket(series, window, slot) }
                val labels = if (window == day) DayClock.HOUR_LABELS else listOf(clock(window.first), clock(window.last))
                // The hour bands run from the stored minute readings, so the day's low and high are on the chart.
                val spread = if (metric == Metric.HeartRate) {
                    remember(state.heartMinutes, window, slot, values.size) { spreadOf(state.heartMinutes, window, slot, values.size) }
                } else null
                // Blood oxygen's hours inside the sleep window are shaded, so a night reading shows as one.
                val sleep = LatestReading.sleepWindow(state)
                val shade = if (metric == Metric.Spo2) LatestReading.shadeIndices(sleep, window, slot, values.size) else null
                val stripe = metric == Metric.Stress && state.stressStrip.any { it != null }
                // Stress's day as one strip, calm to high, is part of its picture and shares its 200 dp.
                DetailLineChart(
                    values, color, labels, shade = shade, spread = spread,
                    shadeLabel = stringResource(R.string.glow_detail_asleep_note).takeIf { shade != null },
                    hourBands = window == day && metric != Metric.SkinTemperature,
                    height = if (metric == Metric.Stress) STRESS_LINE_HEIGHT else DetailChartHeight,
                    yRange = (SPO2_AXIS.takeIf { metric == Metric.Spo2 }) ?: state.heartRateRange?.takeIf { metric == Metric.HeartRate }
                        ?.let { (lo, hi) -> lo.toFloat()..hi.toFloat() },
                    format = metric::format,
                    onScrub = { i ->
                        onScrub(i?.let { values[it] }?.let { v -> scrubAt(metric, v, window.first + i * slot, slot) })
                    },
                )
                // A night's line (breathing in sleep) that starts late says so, as the night chart does.
                if (window != day && series.isNotEmpty()) FirstReadingNote(series.minOf { it.x }, window.first)
                if (metric == Metric.Stress) {
                    if (stripe) DetailPicture(height = 24.dp) { m -> DayStrip(state.stressStrip, color, PictureSize.Wide, m) }
                    else Spacer(Modifier.height(Space.S24 + Space.S12 + Space.S4))
                    StressKey(color)
                }
            }
        }
    }
}

/**
 * The strip's key: the note that says what a stripe is, then Calm at the light end of a ramp in the strip's own ink and
 * High at the strong end, so a shade reads without telling colours apart.
 */
@Composable
private fun StressKey(color: Color) {
    Row(Modifier.fillMaxWidth().padding(top = Space.S8), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.glow_detail_stress_calm), color = GlowType.noteColor, style = GlowType.noteSmall, maxLines = 1,
        )
        Box(
            Modifier.weight(1f).padding(horizontal = Space.S8).height(Space.S8).clip(Corner.Pill)
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(color.copy(alpha = 0.25f), color))),
        )
        Text(
            stringResource(R.string.glow_detail_stress_high), color = GlowType.noteColor, style = GlowType.noteSmall, maxLines = 1,
        )
    }
}

/** Stress's line leaves room under it for its strip and the note that says what the strip is. */
private val STRESS_LINE_HEIGHT = 140.dp

/**
 * A week, month or year of daily values (weekly over a year), by the kind of data (rules 2): a Signal (heart rate, blood
 * oxygen, stress) as a low to high capsule per day with the average marked; a count as bars with a dashed [goal]; the
 * rest as columns from your normal, its band behind them. Scrubbing puts the day under the finger in the headline.
 */
@Composable
internal fun HistoryChart(
    metric: Metric, range: Range, stats: List<DayStat>, normal: History.Normal?, start: LocalDate, end: LocalDate, color: Color,
    nightly: Boolean, goal: Int?, onScrub: (DetailHeadline?) -> Unit,
) {
    val (values, labels, dates) = remember(stats, range, start, end) { series(range, stats, start, end) }
    val signal = metric in SIGNALS
    val ranges = remember(stats, range, start, end) { if (signal) rangeStats(range, stats, start, end) else emptyList() }
    fun held(i: Int?) = i?.let { values[it] }?.let { v ->
        val d = dates[i]
        val label = if (range == Range.Year) {
            Strings.app.format(R.string.glow_metrics_week_of, DayWords.dayMonth(d))
        } else {
            DayWords.short(d)
        }
        val unitAndDay = if (metric.unit.isEmpty()) {
            label
        } else {
            Strings.app.format(R.string.glow_metrics_unit_day, metric.unit, label)
        }
        val word = if (signal) null else DetailCopy.statusWord(History.status(v, normal))
        DetailHeadline(metric.format(v, Units.DOT_LOCALE), unitAndDay, word)
    }
    Column(Modifier.padding(top = Space.S8), verticalArrangement = Arrangement.spacedBy(Space.S8)) {
        // A count stands on the axis; the rest run from your normal, its band behind them (rules, Vital and Count).
        val count = metric == Metric.Steps
        val few = values.size <= FEW_DAYS
        val showBandNote = normal != null && !few && !count && !signal
        if (showBandNote) Text(
            stringResource(R.string.glow_detail_band_note), color = GlowType.noteColor, style = GlowType.noteSmall,
            modifier = Modifier.padding(horizontal = Space.S4),
        )
        if (signal) DetailRanges(
            ranges, color, labels, format = { metric.format(it) }, onScrub = { i -> onScrub(held(i)) },
        ) else DetailColumns(
            values, color, labels, alpha = if (count) 0.75f else 0.55f,
            baseline = normal?.mean?.takeIf { !count }, band = normal?.takeIf { !count }?.let { it.low..it.high },
            bandLabel = stringResource(R.string.glow_detail_your_normal),
            goal = goal?.toFloat(),
            format = { metric.format(it) },
            onScrub = { i -> onScrub(held(i)) },
        )
        if (normal == null && !count && !signal) Text(
            DetailCopy.learningNormal(stats.count { it.date in end.minusDays(History.NORMAL_DAYS - 1L)..end }, nightly),
            color = Ink.Secondary, style = GlowType.secondary,
        )
    }
}

/** The metrics that move all day, which a longer range draws as low to high capsules (rules, Signal). */
internal val SIGNALS = setOf(Metric.HeartRate, Metric.Spo2, Metric.Stress)

/** A week's chart has this many days or fewer. */
private const val FEW_DAYS = 7
