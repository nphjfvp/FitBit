package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.size
import java.time.LocalDate
import kotlin.math.abs
import org.openstrap.app.R
import org.openstrap.app.data.DayStat
import org.openstrap.app.data.History
import org.openstrap.app.data.Weeks
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.DayWords
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.Range
import org.openstrap.app.presentation.Ranges
import org.openstrap.app.presentation.SECONDS_PER_MINUTE
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.LatestReading
import org.openstrap.app.ui.dashboard.SleepCopy
import org.openstrap.app.ui.dashboard.avg

/** [date] as a heading: "Today", "Yesterday", the weekday within the week, then the date ([DayWords.relative]). */
internal fun dayName(date: LocalDate): String = DayWords.relative(date, LocalDate.now())

/**
 * A day's value of [metric]: the live or latest heart rate, the resting heart rate, the day's steps, HRV from the night's
 * readings, else the average of the day's readings.
 */
internal fun dayValue(metric: Metric, state: DayUiState, live: Int? = null): Float? = when (metric) {
    Metric.HeartRate -> (live ?: state.latestHeartRate)?.toFloat()
    Metric.RestingHr -> state.restingHeartRate?.toFloat()
    Metric.Steps -> state.steps.toFloat().takeIf { it > 0f }
    // The night's average, the one HRV figure on every screen ([NightMetrics.sleepHrv]).
    Metric.Hrv -> SleepCopy.nightValue(state, Metric.Hrv)
    // The latest reading, as heart rate: blood oxygen's night average is only on the Sleep and Recovery tabs
    // ([SleepCopy.nightValue]); stress is judged by that reading's level ([StressLevel]).
    Metric.Spo2, Metric.Stress -> LatestReading.of(metric, state)?.y
    Metric.SkinTemperature -> state.skinTemperature.takeIf { it.isNotEmpty() }?.map { it.y }?.average()?.toFloat()
    Metric.Breathing -> state.breathRate.takeIf { it.isNotEmpty() }?.map { it.y }?.average()?.toFloat()
}

/** Heart rate under this many beats a minute is Calm in a detail's headline, above it Raised. */
internal const val CALM_BELOW_BPM = 100f

/** Blood oxygen's word for a reading: from 95 % Normal, from 90 % Slightly low, else Low. */
internal fun spo2Word(percent: Float): Int = when {
    percent >= SPO2_NORMAL_FROM -> R.string.glow_detail_spo2_normal
    percent >= SPO2_SLIGHTLY_LOW_FROM -> R.string.glow_detail_spo2_slightly_low
    else -> R.string.glow_detail_spo2_low
}

private const val SPO2_NORMAL_FROM = 95f
private const val SPO2_SLIGHTLY_LOW_FROM = 90f

/**
 * [diff] as "+7 bpm" or "−11 bpm", written by [show] (which gives a size without a sign). A difference that shows as
 * zero has no sign, "0 bpm", not "+0 bpm".
 */
internal fun signedFigure(diff: Float, show: (Float) -> String?): String? {
    val size = show(kotlin.math.abs(diff)) ?: return null
    val zero = size.takeWhile { it.isDigit() || it == '.' || it == ',' }.all { it == '0' || it == '.' || it == ',' }
    return if (zero || diff == 0f) size else (if (diff < 0f) "−" else "+") + size
}

/** How far the shown day's [value] is from [normal]'s mean: last night's against your normal, which the status word agrees with. */
internal fun vsNormal(value: Float?, normal: Float?): Float? = if (value != null && normal != null) value - normal else null

/**
 * A scrubbed point of [metric]'s line in the headline: its value and the time it starts. The line is made of averages
 * over [slot] seconds, so it says so: "bpm, 5 min average from 22:30".
 */
internal fun scrubAt(metric: Metric, v: Float, at: Long, slot: Long, strings: Strings = Strings.app) = DetailHeadline(
    metric.format(v, Units.DOT_LOCALE),
    if (metric.unit.isBlank()) {
        strings.format(R.string.glow_metrics_average_from_time, slot / SECONDS_PER_MINUTE, clock(at))
    } else {
        strings.format(R.string.glow_metrics_unit_average_from_time, metric.unit, slot / SECONDS_PER_MINUTE, clock(at))
    },
    null,
)


/** A held hour's steps in the headline: "steps, 09:00 to 10:00". */
internal fun hourSteps(hour: Int, steps: Float, strings: Strings = Strings.app): DetailHeadline {
    val (from, to) = TimeOfDay.minutes(hour * MINUTES_PER_HOUR) to TimeOfDay.minutes((hour + 1) * MINUTES_PER_HOUR)
    return DetailHeadline(
        Units.count(Math.round(steps), Units.DOT_LOCALE), strings.format(R.string.glow_metrics_steps_hours, Ranges.of(from, to)), null,
    )
}

private const val MINUTES_PER_HOUR = 60

/** Each slot's lowest and highest reading, from the stored [points] (time, value), for the bands behind a line. */
internal fun spreadOf(
    points: List<Pair<Long, Int>>, window: LongRange, slot: Long, count: Int,
): List<ClosedFloatingPointRange<Float>?> {
    val lows = FloatArray(count) { Float.MAX_VALUE }
    val highs = FloatArray(count) { -Float.MAX_VALUE }
    points.forEach { (t, v) ->
        val i = ((t - window.first) / slot).toInt()
        if (i in 0 until count) {
            lows[i] = minOf(lows[i], v.toFloat())
            highs[i] = maxOf(highs[i], v.toFloat())
        }
    }
    return List(count) { if (highs[it] < lows[it]) null else lows[it]..highs[it] }
}

/** The ranges' stats aligned with [series]'s dates: each day's low, average and high, or a week's over a year; null for a gap. */
internal fun rangeStats(range: Range, stats: List<DayStat>, start: LocalDate, end: LocalDate): List<DayStat?> {
    val inRange = stats.filter { it.date in start..end }
    return if (range == Range.Year) {
        val firstDay = Weeks.firstDay()
        val weeks = History.weekly(inRange, firstDay).associateBy { it.date }
        generateSequence(Weeks.start(start, firstDay)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(end) }.map { weeks[it] }.toList()
    } else {
        val byDate = inRange.associateBy { it.date }
        generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { byDate[it] }.toList()
    }
}

/** Evenly spaced values for the chart: one a day, or one a week over a year; gaps are null. Also axis labels and each point's date. */
internal fun series(
    range: Range, stats: List<DayStat>, start: LocalDate, end: LocalDate,
): Triple<List<Float?>, List<String>, List<LocalDate>> {
    val inRange = stats.filter { it.date in start..end }
    val dates: List<LocalDate>
    val byDate: Map<LocalDate, Float>
    if (range == Range.Year) {
        // The chart's weeks and History's must start on the same day, or no week finds its average.
        val firstDay = Weeks.firstDay()
        dates = generateSequence(Weeks.start(start, firstDay)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(end) }.toList()
        byDate = History.weekly(inRange, firstDay).associate { it.date to it.value }
    } else {
        dates = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()
        byDate = inRange.associate { it.date to it.value }
    }
    val labels = when (range) {
        Range.Week -> dates.map { DayWords.weekdayShort(it) }
        Range.Month -> listOf(0f, 1 / 3f, 2 / 3f, 1f).map { DayWords.dayMonth(dates[((dates.size - 1) * it).toInt()]) }
        else -> listOf(0f, 1 / 3f, 2 / 3f, 1f).map { DayWords.monthShort(dates[((dates.size - 1) * it).toInt()]) }
    }
    return Triple(dates.map { byDate[it] }, labels, dates)
}

/** A Signal's low, average and high for [detailFigures], from the night, the day's stored readings or a longer range's summary. */
// The night values arrive whole with each update and never change in place.
internal fun signalTrio(
    metric: Metric, night: Boolean, day: Boolean, state: DayUiState, summary: History.Summary?, nightValues: List<Float?>,
): Triple<Float?, Float?, Float?> = when {
    night && day && metric == Metric.HeartRate -> {
        val bpm = state.sleepHeartMinutes.map { it.second.toFloat() }
        Triple(bpm.minOrNull(), SleepCopy.nightValue(state, Metric.HeartRate), bpm.maxOrNull())
    }
    night && day -> SleepCopy.nightSeries(state, metric).map { it.y }.let {
        Triple(it.minOrNull(), it.takeIf { v -> v.isNotEmpty() }?.average()?.toFloat(), it.maxOrNull())
    }
    night -> nightValues.filterNotNull().let {
        Triple(it.minOrNull(), it.takeIf { v -> v.isNotEmpty() }?.average()?.toFloat(), it.maxOrNull())
    }
    day && metric == Metric.HeartRate ->
        Triple(state.heartRateRange?.first?.toFloat(), state.heartRate.avg()?.toFloat(), state.heartRateRange?.second?.toFloat())
    day -> (if (metric == Metric.Spo2) state.spo2 else state.stress).map { it.y }.let {
        Triple(it.minOrNull(), it.takeIf { v -> v.isNotEmpty() }?.average()?.toFloat(), it.maxOrNull())
    }
    else -> Triple(summary?.lowest?.value, summary?.average, summary?.highest?.value)
}

/**
 * The line under [m]'s latest reading of the day in [state] (blood oxygen or stress) at [now]; null without a reading,
 * or for a stress reading whose High [tagged] tag says it already and is fresh.
 */
internal fun latestLine(
    m: Metric, state: DayUiState, now: Long, strings: Strings = Strings.app, tagged: Boolean = false, time: (Long) -> String,
): String? {
    val at = LatestReading.of(m, state) ?: return null
    return if (m == Metric.Spo2) LatestReading.spo2Line(at.x, LatestReading.sleepWindow(state), now, strings, time)
    else LatestReading.stressLine(at.x, at.y, now, tagged, strings, time)
}
