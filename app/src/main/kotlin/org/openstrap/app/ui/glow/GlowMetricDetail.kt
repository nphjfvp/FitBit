package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import org.openstrap.app.R
import org.openstrap.app.data.DayStat
import org.openstrap.app.data.History
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.DayWords
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.Range
import org.openstrap.app.presentation.StressLevel
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.dashboard.DailyHistory
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.Detail
import org.openstrap.app.ui.dashboard.InfoCopy
import org.openstrap.app.ui.dashboard.LatestReading
import org.openstrap.app.ui.dashboard.NIGHTLY
import org.openstrap.app.ui.dashboard.RELATED
import org.openstrap.app.ui.dashboard.RELATED_SCORES
import org.openstrap.app.ui.dashboard.SleepCopy
import org.openstrap.app.ui.dashboard.avg
import org.openstrap.app.ui.dashboard.colorOf
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/**
 * A metric's detail (spec 6.1) in the [DetailTemplate]: the day's value and its readings, or a week, month or year of
 * daily values (weekly for a year) against your normal, with related metrics under them. [onSwitch] puts a sibling in
 * this one's place, [onOpen] pushes another detail, [onSelectDay] changes the day shown everywhere.
 *
 * Scoped to the [night], as the Sleep tab's night vitals open it, Day and Week come from the sleep alone ([SleepCopy]):
 * the night's average and readings while asleep, the last 7 nights, against your normal of the nights before, as the
 * Sleep tab reads them. Month and Year come from the per-day series ([SleepCopy.nightDaily]), and their label says
 * whether those are nights or whole days. [recovery] is the day's, for the Recovery row of those that relate to it.
 */
@Composable
fun GlowMetricDetailScreen(
    metric: Metric,
    night: Boolean,
    state: DayUiState,
    history: DailyHistory,
    liveHeartRate: Int?,
    canUseLive: Boolean,
    onOpen: (Detail) -> Unit,
    onSwitch: (Detail) -> Unit,
    onSelectDay: (LocalDate) -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    recovery: org.openstrap.app.data.RecoveryResult? = null,
) {
    var rangeIndex by rememberSaveable(metric, night) { mutableIntStateOf(0) }
    val range = Range.entries[rangeIndex]
    val end = state.date
    val today = LocalDate.now()
    val strip0 = DetailCopy.strip(end, today, emptySet())
    val to = maxOf(end, strip0.last().date)
    val from = minOf(end.minusDays(maxOf(range.days, History.NORMAL_DAYS) - 1L), strip0.first().date)
    val daily = if (night) SleepCopy.nightDaily(metric) else metric.daily
    val fresh by remember(daily, from, to, history) { history(daily, from, to) }.collectAsStateWithLifecycle(null)
    // Another day's load keeps the last day's rows, and the day they end on, until it arrives, so the Usual line, the
    // normal band, the status word and the strip's bars never blink off and on (P2). A change of range or metric drops them.
    val loaded = rememberHeld(metric, night, range, fresh = fresh?.let { end to it })
    val stats = loaded?.second
    val dataEnd = loaded?.first ?: end
    // Worked out once per load, not on every pass of the screen (audit K4).
    val normal = remember(stats, dataEnd) { stats?.let { History.normal(it, dataEnd) } }
    val normalDays = remember(stats, dataEnd) { stats?.count { it.date in dataEnd.minusDays(History.NORMAL_DAYS - 1L)..dataEnd } ?: 0 }
    // The night's own: its normal from the nights before, and the last 7 nights. Day and Week read against these.
    val nightNormal = remember(night, state, metric) { if (night) SleepCopy.nightNormal(state, metric) else null }
    val nightDays = remember(night, state, metric) { if (night) SleepCopy.nightNormalNights(state, metric) else 0 }
    val nightWeek = remember(night, state, metric) { if (night) SleepCopy.nightWeek(state, metric) else emptyList() }
    val fromNight = night && (range == Range.Day || range == Range.Week)
    val nightly = if (night) range == Range.Day || range == Range.Week || SleepCopy.dailyIsNightly(metric) else metric in NIGHTLY
    val isToday = end == today
    // Live only on today's heart rate by day, and only with the strap connected.
    val heartToday = !night && metric == Metric.HeartRate && isToday
    val live = liveHeartRate.takeIf { heartToday && canUseLive }
    org.openstrap.app.ui.components.HoldLiveHeartRate(heartToday && canUseLive)
    var scrub by remember(metric, night, range, end) { mutableStateOf<DetailHeadline?>(null) }
    var info by rememberSaveable(metric, night) { mutableStateOf(false) }
    // A count's goal bar shows on the day (board HaloDetailSteps).
    val goalBar = !night && metric == Metric.Steps && range == Range.Day
    val goal = org.openstrap.app.ui.dashboard.LocalGoals.current.steps

    // The range's number and the daily values its chart draws (weekly over a year).
    val dataStart = dataEnd.minusDays(range.days - 1L)
    val summary = remember(stats, range, dataStart, dataEnd) {
        stats?.takeIf { range != Range.Day }?.let { History.summary(it, dataStart, dataEnd) }
    }
    val value = when {
        night && range == Range.Day -> SleepCopy.nightValue(state, metric)
        night && range == Range.Week -> nightWeek.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        range == Range.Day -> dayValue(metric, state, live)
        else -> summary?.average
    }
    // Heart rate's normal is a daily average, not a reading, so the day's reading gets no word against it; nor does a
    // night's, nor a latest reading (blood oxygen, stress), which has no baseline of its own.
    val latestReading = !night && range == Range.Day && metric in LatestReading.METRICS
    val status = when {
        fromNight -> History.status(value, nightNormal)
        range == Range.Year || (range == Range.Day && metric == Metric.HeartRate) || latestReading -> null
        else -> History.status(value, normal)
    }
    val label = if (night) SleepCopy.nightLabel(metric, range) else DetailCopy.valueLabel(
        metric, range, live = live != null, today = isToday, estimated = metric == Metric.RestingHr && state.restingEstimated,
        upTo = if (metric == Metric.HeartRate && isToday) state.heartRate.maxOfOrNull { it.x }?.let { clock(it) } else null,
        latest = LatestReading.of(metric, state)?.let {
            DetailCopy.Latest(
                clock(it.x), asleep = metric == Metric.Spo2 && LatestReading.spo2Asleep(state),
                level = if (metric == Metric.Stress) StressLevel.of(it.y) else null,
            )
        },
    )
    // What the day is read against your usual with: the status of its value, or for stress, whose headline is the latest
    // reading, of the day's average, the figure the sentence under its chart reads.
    val dayStatus = if (latestReading && metric == Metric.Stress) History.status(state.stress.avg()?.toFloat(), normal) else status
    // The normal the value is read against, for skin temperature's change from it, which its label says after what the
    // number is. A day's only: a longer range's value is an average over days, not a level to place against one night.
    val headNormal = (if (fromNight) nightNormal else normal).takeIf { range == Range.Day }
    // Skin temperature takes the reading's colour: grey-white at your normal, cyan cooler, rose warmer.
    val color = if (metric == Metric.SkinTemperature) {
        MetricColors.temperatureFor(value?.let { v -> headNormal?.let { v - it.mean } })
    } else colorOf(metric)
    // The time the day's data ends at, which a headline says so a partial day reads as one: the last heart rate reading.
    val dataAt = state.heartMinutes.lastOrNull()?.first ?: state.heartRate.maxOfOrNull { it.x }
    val learning = (if (fromNight) nightNormal else normal) == null && range != Range.Year && !latestReading && metric != Metric.HeartRate
    val word = when {
        status != null && metric == Metric.SkinTemperature && headNormal != null && value != null ->
            DetailCopy.skinChangeWord(metric, value - headNormal.mean, status)
        status != null -> DetailCopy.statusWord(status)
        // A value on a learning day still says its state, with how far along it is.
        value != null && learning -> DetailCopy.learningNormal(if (fromNight) nightDays else normalDays, nightly)
        else -> null
    }
    // The value of a day's reading, null on a night, a range, or no reading.
    val dayValue = if (!night && range == Range.Day) value else null
    val headline = when {
        // Every Signal, Vital and Count reading says its status word and when it was taken (rules 3).
        dayValue != null && metric == Metric.HeartRate -> DetailHeadline(
            metric.format(dayValue, Units.DOT_LOCALE), "",
            stringResource(if (dayValue < CALM_BELOW_BPM) R.string.glow_detail_hr_calm else R.string.glow_detail_hr_raised),
            metric.unit,
            context = if (live != null) {
                stringResource(R.string.glow_detail_live)
            } else {
                dataAt?.let { stringResource(R.string.core_today_heart_at, clock(it)) }.orEmpty()
            },
        )
        dayValue != null && metric == Metric.Spo2 -> DetailHeadline(
            metric.format(dayValue, Units.DOT_LOCALE), "", stringResource(spo2Word(dayValue)), metric.unit,
            context = LatestReading.of(metric, state)?.let { spo2Context(state, it.x) }.orEmpty(),
        )
        dayValue != null && metric == Metric.Stress -> DetailHeadline(
            metric.format(dayValue, Units.DOT_LOCALE), "", StressLevel.of(dayValue).word(Strings.app), null,
            context = LatestReading.of(metric, state)?.let { stringResource(R.string.core_today_heart_at, clock(it.x)) }.orEmpty(),
        )
        dayValue != null && metric == Metric.RestingHr -> DetailHeadline(
            metric.format(dayValue, Units.DOT_LOCALE), "", word, metric.unit,
            context = stringResource(
                when {
                    state.restingEstimated && isToday -> R.string.glow_detail_last_night_estimated
                    state.restingEstimated -> R.string.glow_detail_that_night_estimated
                    isToday -> R.string.core_detail_none_last_night
                    else -> R.string.core_detail_none_that_night
                },
            ),
        )
        dayValue != null && metric == Metric.Steps -> DetailHeadline(
            metric.format(dayValue, Units.DOT_LOCALE), "",
            stringResource(
                if (dayValue >= goal) R.string.glow_detail_steps_goal_reached else R.string.glow_detail_steps_below_goal,
            ),
            metric.unit,
            context = if (isToday) dataAt?.let { stringResource(R.string.glow_detail_steps_so_far_to, clock(it)) }
                ?: stringResource(R.string.core_detail_none_so_far_today) else stringResource(R.string.core_detail_none_that_day),
        )
        value != null -> DetailHeadline(metric.format(value, Units.DOT_LOCALE), label, word)
        night && range == Range.Day -> SleepCopy.nightNoValue(state.sleep != null, isToday).let { (w, why) -> DetailHeadline.none(w, why) }
        night && range == Range.Week ->
            DetailHeadline.none(stringResource(R.string.glow_no_reading_yet), stringResource(R.string.glow_metrics_last_7_nights))
        range != Range.Day && stats == null ->
            DetailHeadline.none(stringResource(R.string.glow_loading), DetailCopy.noValue(metric, range, isToday))
        else -> DetailHeadline.none(stringResource(R.string.glow_no_reading_yet), DetailCopy.noValue(metric, range, isToday))
    }
    // A count's best day and daily average over the days loaded: the last 30, or the range's own.
    val countDays = remember(stats, range, dataEnd, metric) {
        if (metric != Metric.Steps) emptyList() else {
            val span = if (range == Range.Day) History.NORMAL_DAYS else range.days
            stats.orEmpty().filter { it.date in dataEnd.minusDays(span - 1L)..dataEnd }
        }
    }
    val figures = detailFigures(
        metric, night, range, state, summary, nightWeek.map { it.second }, if (fromNight) nightNormal else normal,
        value, stats?.let { History.summary(it, dataEnd.minusDays(6), dataEnd)?.average }, nightly, goal, countDays,
    )
    val withData = remember(stats, nightWeek) {
        stats.orEmpty().map { it.date }.toSet() + nightWeek.filter { it.second != null }.map { it.first }
    }

    // The picture, which crossfades when the range changes while the header and figures stay put (P6).
    val picture: @Composable (Range) -> Unit = { r ->
        val rStart = dataEnd.minusDays(r.days - 1L)
        if (night && r == Range.Day) {
            NightChart(metric, state, color) { scrub = it }
        } else if (night && r == Range.Week) {
            val values = nightWeek.map { it.second }
            if (values.all { it == null }) {
                DetailEmpty(stringResource(R.string.glow_metrics_none_last_7_nights))
            } else {
                Column(Modifier.padding(top = Space.S8)) {
                    DetailColumns(
                        values, color, nightWeek.map { DayWords.weekdayShort(it.first) },
                        baseline = nightNormal?.mean, band = nightNormal?.let { it.low..it.high },
                        bandLabel = stringResource(R.string.glow_detail_your_normal), format = { metric.format(it) },
                        onScrub = { i ->
                            scrub = i?.let { nightWeek[it] }?.let { (d, v) ->
                                v?.let {
                                    val word = DetailCopy.statusWord(History.status(it, nightNormal))
                                    val unitAndDay = Strings.app.format(R.string.glow_metrics_unit_day, metric.unit, DayWords.short(d))
                                    DetailHeadline(metric.format(it, Units.DOT_LOCALE), unitAndDay, word)
                                }
                            }
                        },
                    )
                }
            }
        } else if (r == Range.Day) {
            DayChart(metric, state, color, value != null, normalOf = { m -> rememberNormal(m, end, history) }) { scrub = it }
        } else {
            val inRange = stats
            when {
                inRange == null -> DetailEmpty(stringResource(R.string.glow_loading))
                inRange.none { it.date in rStart..dataEnd } -> DetailEmpty(stringResource(R.string.glow_metrics_none_in_range))
                else -> {
                    val stepsGoal = goal.takeIf { metric == Metric.Steps }
                    HistoryChart(metric, r, inRange, normal, rStart, dataEnd, color, nightly, stepsGoal) { scrub = it }
                }
            }
        }
    }

    DetailTemplate(
        metric.title, color, siblings(Detail.OfMetric(metric, night), onSwitch), onInfo = { info = true }, onBack = onBack,
        contentPadding = contentPadding, headline = headline,
        strip = DetailCopy.strip(end, today, withData), onDay = onSelectDay,
        ranges = Range.entries, range = range, onRange = { rangeIndex = it.ordinal }, scrubbed = { scrub },
        // A count's goal: a solid bar with its mark, and "of 8,000" (board HaloDetailSteps). Laid out with no steps too.
        heroBelow = if (goalBar) {
            { DetailGoalBar((value ?: 0f) / goal, color, stringResource(R.string.glow_detail_of_goal, Units.count(goal))) }
        } else null,
    ) {
        item { RangeCrossfade(range, picture) }
        if (night && range == Range.Day) {
            val sentence = when {
                value == null -> null
                metric == Metric.HeartRate -> SleepCopy.lowestHeart(state).let { low ->
                    SleepCopy.nightHeart(low?.y?.let(Math::round), low?.x?.let(::clock), Math.round(value), isToday)
                }
                else -> DetailCopy.day(status, org.openstrap.app.presentation.DaySource.Night, isToday, nightDays)
            }
            if (sentence != null) item { DetailSentence(sentence) }
        } else if (night && range == Range.Week) {
            val values = nightWeek.map { it.second }
            val sentence = if (metric == Metric.HeartRate) SleepCopy.heartWeek(values.map { it?.let(Math::round) })
            else DetailCopy.span(Range.Week, DetailCopy.levels(values, nightNormal), nightly = true, normalKnown = nightNormal != null, days = nightDays)
            if (sentence != null) item { DetailSentence(sentence) }
        } else if (range == Range.Day) {
            val sentence = when {
                value == null -> null
                metric == Metric.Spo2 -> state.spo2.map { it.y }.let { v ->
                    if (v.isEmpty()) null else DetailCopy.spo2Day(Math.round(v.min()), Math.round(v.max()), isToday)
                }
                // The day's stored lowest and highest readings, the strap's own maximum when higher, not the chart's averages.
                metric == Metric.HeartRate -> state.heartRateRange?.let { (low, high) -> DetailCopy.heartDay(low, high, isToday) }
                // A count's sentence is about its goal, which the bar shows, not a repeat of the status word.
                metric == Metric.Steps -> Strings.app.format(
                    if (value >= goal) R.string.glow_detail_steps_done else R.string.glow_detail_steps_to_go,
                    Units.count(Math.round(goal - value).coerceAtLeast(0)),
                )
                else -> DetailCopy.day(dayStatus, org.openstrap.app.presentation.daySource(metric), isToday, normalDays)
            }
            if (sentence != null) item { DetailSentence(sentence) }
        } else {
            val inRange = stats
            val sentence = when {
                inRange == null || summary == null -> null
                range == Range.Year ->
                    History.weekly(inRange.filter { it.date in dataStart..dataEnd }).takeIf { it.isNotEmpty() }?.let { w ->
                        DetailCopy.year(metric.format(w.minOf { it.value }), metric.format(w.maxOf { it.value }), metric.unit, w.size)
                    }
                else -> {
                    val days = generateSequence(dataStart) { it.plusDays(1) }.takeWhile { !it.isAfter(dataEnd) }.toList()
                    val byDate = inRange.associate { it.date to it.value }
                    DetailCopy.span(range, DetailCopy.levels(days.map { byDate[it] }, normal), nightly, normal != null, normalDays)
                }
            }
            if (sentence != null) item { DetailSentence(sentence) }
        }
        if (figures != null) item { HaloFigures(figures, Modifier.padding(top = Space.S4)) }
        val related = RELATED[metric].orEmpty()
        val relatedScores = RELATED_SCORES[metric].orEmpty()
        if (related.isNotEmpty() || relatedScores.isNotEmpty() || night) {
            item { RelatedList(related, relatedScores, state, recovery, history, onOpen, night = night) }
        }
    }

    if (info) {
        // Scoped to the night, the sheet reads the night against your earlier nights, as Day and Week do.
        val sheetStatus = when {
            night -> History.status(SleepCopy.nightValue(state, metric), nightNormal)
            range == Range.Year -> null
            latestReading -> dayStatus
            else -> History.status(value, normal)
        }
        InfoSheet(
            if (night) InfoCopy.ofNight(metric) else InfoCopy.of(metric), color, InfoCopy.normalBar(sheetStatus),
            // Heart rate's night has no normal of its own, so there's no line about one.
            if (night && metric == Metric.HeartRate) null
            else if (night) InfoCopy.normalLine(nightNormal, nightDays, metric::format, metric.unit, nightly = true)
            else InfoCopy.normalLine(normal, normalDays, metric::format, metric.unit, nightly),
            onDismiss = { info = false },
        )
    }
}

/**
 * Under blood oxygen's number: when the latest reading [at] was taken, and which part of the day it and the line beside it
 * are. The line is mostly the night when most of the day's readings fall in the sleep window, and "Daytime, 09:10" over it
 * would say the opposite ([LatestReading.spo2Line] says it by the one reading).
 */
@Composable
@ReadOnlyComposable
private fun spo2Context(state: DayUiState, at: Long): String {
    val window = LatestReading.sleepWindow(state)
    val asleep = state.spo2.count { LatestReading.isAsleep(it.x, window) }
    val mostly = asleep * 2 > state.spo2.size && asleep < state.spo2.size
    return if (mostly) stringResource(R.string.glow_metrics_spo2_mostly_asleep, clock(at))
    else LatestReading.spo2Line(at, window, Long.MAX_VALUE / 2, Strings.app, ::clock)
}

/**
 * The three figures under a metric's chart, always three so the page keeps its shape, a dash for one that can't be
 * worked out yet (boards HaloDetailHeart, HaloDetailHeartWeek, HaloDetailHrv, HaloDetailSteps). A Signal (heart rate,
 * blood oxygen, stress) gives its low, average and high for the range shown. A Count (steps) gives its goal, best day
 * and daily average. A Vital gives your normal, the last 7 nights' (or days') average and how far the shown [value] sits
 * from your normal, the same value the status word and the headline read.
 */
// The night values arrive whole with each update and never change in place.
@Composable
@ReadOnlyComposable
private fun detailFigures(
    metric: Metric, night: Boolean, range: Range, state: DayUiState, summary: History.Summary?, nightValues: List<Float?>,
    normal: History.Normal?, value: Float?, weekAverage: Float?, nightly: Boolean, goal: Int, countDays: List<DayStat>,
): List<Pair<String?, String>>? {
    // Figures are text, not dots: a count keeps the language's grouping, as the rows and "of 8,000" beside it do.
    val locale = if (metric == Metric.Steps) androidx.compose.ui.platform.LocalConfiguration.current.locales[0] else Units.DOT_LOCALE
    fun show(v: Float?) = v?.let { "${metric.format(it, locale)} ${metric.unit}".trim() }
    return when {
        metric in SIGNALS -> {
            val (low, avg, high) = signalTrio(metric, night, range == Range.Day, state, summary, nightValues)
            listOf(
                show(low) to stringResource(R.string.glow_detail_low),
                show(avg) to stringResource(R.string.glow_detail_average),
                show(high) to stringResource(R.string.glow_detail_high),
            )
        }
        metric == Metric.Steps -> listOf(
            show(goal.toFloat()) to stringResource(R.string.glow_detail_goal),
            show(countDays.maxOfOrNull { it.value }) to stringResource(R.string.glow_detail_best_day),
            show(countDays.takeIf { it.isNotEmpty() }?.map { it.value }?.average()?.toFloat()) to
                stringResource(R.string.glow_detail_daily_average),
        )
        else -> {
            val last7 = if (night) nightValues.filterNotNull().takeIf { it.isNotEmpty() }?.average()?.toFloat() else weekAverage
            val vs = vsNormal(value, normal?.mean)
            listOf(
                show(normal?.mean) to stringResource(R.string.glow_detail_your_normal),
                show(last7) to
                    stringResource(if (nightly) R.string.glow_detail_seven_night_average else R.string.glow_detail_seven_day_average),
                vs?.let { signedFigure(it, ::show) } to stringResource(R.string.glow_detail_vs_normal),
            )
        }
    }
}
