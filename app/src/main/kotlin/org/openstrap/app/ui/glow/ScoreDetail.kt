package org.openstrap.app.ui.glow

import org.openstrap.app.ui.dashboard.CaloriesCopy
import org.openstrap.app.presentation.DayClock
import org.openstrap.app.ui.theme.Space
import org.openstrap.app.presentation.RecoveryBands
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import org.openstrap.app.presentation.DayWords
import org.openstrap.app.presentation.Units
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.flowOf
import org.openstrap.app.presentation.chargeShown
import org.openstrap.app.data.DailyMetric
import org.openstrap.app.data.Recovery
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.ui.components.detailNumber
import org.openstrap.app.ui.components.rememberDayHold
import org.openstrap.app.ui.dashboard.ActivityHistory
import org.openstrap.app.ui.dashboard.DailyHistory
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.Detail
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.ui.dashboard.InfoCopy
import org.openstrap.app.presentation.Metric
import org.openstrap.app.ui.dashboard.Narrative
import org.openstrap.app.presentation.Range
import org.openstrap.app.ui.dashboard.RecoveryFailure
import org.openstrap.app.ui.dashboard.Score
import org.openstrap.app.presentation.TabCopy
import org.openstrap.app.presentation.TodayCopy
import org.openstrap.app.ui.theme.MetricColors
import java.time.LocalDate
import java.time.LocalTime

/*
 * Recovery's and Charge's details (spec 6.1) in the same template as a metric's, and the way to the Sleep tab's
 * ([SleepScoreDetail] and its siblings). Neither has a per-day series like a
 * metric: Recovery keeps its last 7 days, Charge only the day shown, so their ranges stop where their history does.
 */

/**
 * The detail of [score] for the day shown. [recovery] is the day's result (another day's is ignored), [strapScore] the
 * strap's own Recovery for the day, for the info sheet. The rest as [GlowMetricDetailScreen].
 */
@Composable
fun GlowScoreDetailScreen(
    score: Score,
    state: DayUiState,
    recovery: RecoveryResult?,
    strapScore: Int?,
    history: DailyHistory,
    onOpen: (Detail) -> Unit,
    onSwitch: (Detail) -> Unit,
    onSelectDay: (LocalDate) -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** For the Activity details: the workouts, each day's Heart points and stored calories, and the way to the profile. */
    workouts: List<org.openstrap.app.data.WorkoutAnalysis> = emptyList(),
    activity: ActivityHistory = ActivityHistory(),
    onEditProfile: () -> Unit = {},
    /** For the Sleep score and Naps details: moving, deleting and restoring a sleep or nap. */
    sleepEditing: SleepEditing = SleepEditing(),
    /** The day's Recovery couldn't be worked out; null when it didn't fail, or failed for another day. */
    recoveryFailure: RecoveryFailure? = null,
) {
    val r = recovery?.takeIf { it.date == state.date }
    // The day shown failed, so its result is never coming: nothing is held for it.
    val failed = recoveryFailure?.date == state.date
    // Recovery, Energy, Load and Active minutes are read from the day's result, which takes a moment to work out on
    // another day. For a moment their page stays on the last day's, dimmed, so a quick day doesn't flash; then the
    // placeholder, never another day's numbers for long ([rememberDayHold]). The strip follows the tap at once. The
    // strap's score is held with its day, as it stands in for Recovery while the score is learning.
    val hold = rememberDayHold(r?.let { HeldDay(state, it, strapScore) }, state.date, failed)
    val held = hold.value
    val heldState = held?.state ?: state
    val heldR = held?.result
    val heldStrapScore = if (held != null) held.strapScore else strapScore
    fun activityOf(s: DayUiState, result: RecoveryResult?) = ActivityDetailContext(
        s, result, workouts, activity, history, onOpen, onSwitch, onSelectDay, onEditProfile, contentPadding, onBack,
        stripDate = state.date,
    )
    // The held day dims the page through the template, as it does for every detail ([LocalDetailDay]).
    val shownDay = LocalDetailDay.current
    val dayPending = shownDay.pending || (hold.pending && score in HELD_SCORES)
    CompositionLocalProvider(LocalDetailDay provides DetailDay(shownDay.picked, dayPending)) {
    Box(modifier) { when (score) {
        Score.Recovery -> RecoveryDetail(
            heldState, heldR, heldStrapScore, history, onOpen, onSwitch, onSelectDay, contentPadding, onBack, state.date,
        )
        Score.Energy -> ChargeDetail(
            held?.state ?: state, heldR, state.date, history, onOpen, onSwitch, onSelectDay, contentPadding, onBack,
        )
        Score.Sleep -> SleepScoreDetail(state, r, history, onOpen, onSwitch, onSelectDay, contentPadding, onBack, sleepEditing)
        Score.Regularity -> RegularityDetail(state, r, history, onOpen, onSwitch, onSelectDay, contentPadding, onBack)
        Score.Naps -> NapsDetail(state, r, onOpen, onSwitch, onSelectDay, contentPadding, onBack, sleepEditing)
        Score.ActiveMinutes, Score.Load -> ActivityScoreDetail(score, activityOf(heldState, heldR))
        Score.HeartPoints, Score.Vo2Max, Score.Recover, Score.Calories, Score.Distance -> ActivityScoreDetail(score, activityOf(state, r))
    } }
    }
}

/** The details whose page is held for a moment on a day switch ([rememberDayHold]). */
private val HELD_SCORES = setOf(Score.Recovery, Score.Energy, Score.ActiveMinutes, Score.Load)

/** The days a metric has data for, from the day after [from] to [to]; none when [from] isn't before [to]. */
@Composable
internal fun daysWithData(metric: DailyMetric, from: LocalDate, to: LocalDate, history: DailyHistory): Set<LocalDate> {
    val stats by remember(metric, from, to) { if (from < to) history(metric, from.plusDays(1), to) else flowOf(emptyList()) }
        .collectAsStateWithLifecycle(null)
    // The last strip's days stay marked while the next day's strip loads (P2).
    return rememberHeld(metric, fresh = stats?.map { it.date }?.toSet()).orEmpty()
}

/**
 * The days of [date]'s strip that have [metric], read for the whole strip at once ([DetailCopy.strip]'s window). A tap
 * on another day in the same week asks nothing new, so the dots stay as they were while that day loads, and every day
 * gets its dot from the same place whichever day is shown.
 */
@Composable
internal fun stripDaysWithData(metric: DailyMetric, date: LocalDate, today: LocalDate, history: DailyHistory): Set<LocalDate> {
    val strip = DetailCopy.strip(date, today, emptySet())
    return daysWithData(metric, strip.first().date.minusDays(1), strip.last().date, history)
}

/* ---------------------------------------------- Recovery -------------------------------------------- */

/**
 * The Recovery detail: the score in its arc, every contributor with the reading behind it (the tab shows the top
 * three), and the last 7 days. The method and the strap's own score are in its info sheet.
 */
@Composable
private fun RecoveryDetail(
    state: DayUiState, r: RecoveryResult?, strapScore: Int?, history: DailyHistory,
    onOpen: (Detail) -> Unit, onSwitch: (Detail) -> Unit, onSelectDay: (LocalDate) -> Unit, contentPadding: PaddingValues, onBack: () -> Unit,
    /** The day picked, which the strip shows at once while [state] and [r] may still be the last day's. */
    stripDate: LocalDate,
) {
    val ready = r?.readiness
    val score = debugRecoveryScore() ?: ready?.score
    // While OpenStrap's own score is withheld, the strap's stands in, as on Today and the Recovery tab.
    val estimate = if (score == null) TodayCopy.recoveryShown(ready, strapScore, "").takeIf { it.estimate }?.value else null
    val alert = ready?.strainAlert == true
    val color = MetricColors.readiness
    // TODO(step 6): Month and Year wait for a stored Recovery history; the app keeps only the last 7 days of it.
    val ranges = listOf(Range.Day, Range.Week)
    var rangeIndex by rememberSaveable { mutableIntStateOf(0) }
    val range = ranges[rangeIndex.coerceIn(ranges.indices)]
    var scrub by remember(range, state.date) { mutableStateOf<DetailHeadline?>(null) }
    var info by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val isToday = state.date == today
    val week = r?.readinessTrend.orEmpty()
    // Resting heart rate and sleep read the day's figures, as Today and their own details do.
    val resting = rememberDriverFigures(state, history)
    // A night's resting heart rate marks every day of the strip, so a day keeps its dot whichever day is shown and while
    // the score is worked out; the trend adds the days it has a score for.
    val nights = stripDaysWithData(DailyMetric.RestingHr, stripDate, today, history)
    val withData = week.filter { it.second != null }.map { it.first }.toSet() + nights

    val known = week.mapNotNull { it.second }
    val headline = when {
        range == Range.Week && known.isNotEmpty() ->
            DetailHeadline(Math.round(known.average()).toString(), stringResource(R.string.glow_recovery_week_average), null)
        range == Range.Week ->
            DetailHeadline.none(stringResource(R.string.glow_recovery_no_scores), stringResource(R.string.glow_recovery_in_last_7_days))
        score != null -> DetailHeadline(
            score.toString(), stringResource(if (isToday) R.string.glow_recovery_this_morning else R.string.glow_recovery_that_morning),
            TodayCopy.recoveryWord(score, alert))
        estimate != null -> DetailHeadline(estimate.toString(), stringResource(R.string.glow_recovery_strap_estimate), null)
        else -> DetailCopy.recoveryState(ready, isToday).let { (word, why) -> DetailHeadline.none(word, why) }
    }

    DetailTemplate(
        Score.Recovery.title, color, siblings(Detail.OfScore(Score.Recovery), onSwitch), onInfo = { info = true }, onBack = onBack,
        contentPadding = contentPadding, headline = headline,
        strip = DetailCopy.strip(stripDate, today, withData), onDay = onSelectDay,
        ranges = ranges, range = range, onRange = { rangeIndex = ranges.indexOf(it) }, scrubbed = { scrub },
        // The figures are the held day's, so they move when it does, not with the strip.
        headlineDay = state.date,
        // The arc gauge (chart kit, spec 2.7) holds the day's score, centred, the number inside the half circle.
        heroValue = (score ?: estimate)?.takeIf { range == Range.Day }?.let { shown ->
            // One key for every day, so the arc sweeps from the score shown to the next day's instead of cutting.
            { DetailGauge(shown / 100f, color, key = Score.Recovery) { DetailScoreNumber(shown, state.date) } }
        },
    ) {
        // The picture crossfades between ranges while the header and the figures stay put, as the metric detail's does.
        val all = ready?.contributors.orEmpty().sortedByDescending { it.factor.weight }
        if (range == Range.Week || all.isNotEmpty()) item {
            RangeCrossfade(range) { shown ->
                if (shown == Range.Day) {
                    val mid = (RecoveryBands.READY_FROM + RecoveryBands.READY_FOR_MORE_FROM) / 2f
                    Column {
                        HaloTitle(
                            stringResource(R.string.glow_recovery_what_drove), variant = TitleVariant.OutOfCard,
                            note = stringResource(R.string.glow_detail_against_normal),
                        )
                        DetailDrivers(
                            all.map { c ->
                                DetailDriver(
                                    TabCopy.factorName(c.factor), null,
                                    DetailCopy.driverReading(c, resting) ?: TabCopy.contributorWord(c.score),
                                    (c.score - mid) / DRIVER_RANGE,
                                )
                            },
                            color, scaleWords(),
                        )
                    }
                } else if (known.isEmpty()) DetailEmpty(stringResource(R.string.glow_recovery_none_week))
                else {
                    val values = week.map { it.second?.toFloat() }
                    DetailColumns(
                        values, color, week.map { DayWords.weekdayShort(it.first) }, valueLabels = true, fixed = 0f..100f,
                        band = r?.readinessUsual?.let { it.low..it.high }, bandLabel = stringResource(R.string.glow_detail_your_normal),
                        onScrub = { i ->
                            scrub = i?.let { week[it] }?.let { (d, v) ->
                                v?.let { DetailHeadline(it.toString(), DayWords.short(d), TodayCopy.recoveryWord(it, false)) }
                            }
                        },
                    )
                }
            }
        }
        if (range == Range.Day) {
            item {
                Column {
                    DetailSentence(
                        when {
                            ready == null -> TabCopy.RECOVERY_WAITING
                            score != null -> TabCopy.recovery(score, alert, ready.contributors)
                            ready.phase == Recovery.Phase.Withheld -> TodayCopy.noScoreLine(TodayCopy.NoScore.Learning(ready.baselineNights, Recovery.SCORED_NIGHTS))
                            ready.withheld -> TodayCopy.noScoreLine(TodayCopy.NoScore.NoHeartData)
                            else -> stringResource(R.string.glow_recovery_scored_each_morning)
                        },
                    )
                    if (score != null && ready != null) TabCopy.learning(ready.phase, ready.baselineNights)?.let {
                        HaloNote(it, variant = NoteVariant.Caveat, dot = color)
                    }
                }
            }
            val avg = known.takeIf { it.isNotEmpty() }?.average()
            val usual = r?.readinessUsual
            // Always three, a dash for one that can't be worked out yet, so the page keeps its shape (P1).
            item {
                HaloFigures(
                    listOf(
                        usual?.let { Math.round((it.low + it.high) / 2f).toString() } to stringResource(R.string.glow_detail_your_normal),
                        avg?.let { Math.round(it).toString() } to stringResource(R.string.glow_detail_seven_day_average),
                        score?.let { now -> week.getOrNull(week.size - 2)?.second?.let { y -> CaloriesCopy.signed(now - y) } } to
                            stringResource(R.string.glow_detail_vs_yesterday),
                    ),
                    missing = null,
                )
            }
        } else {
            DetailCopy.scoreWeek(week.map { it.second })?.let { item { DetailSentence(it) } }
        }
        item { ScoreRelated(Score.Recovery, state, r, history, onOpen) }
    }

    if (info) InfoSheet(
        InfoCopy.of(Score.Recovery), color, score?.let(InfoCopy::recoveryBar), score?.let { InfoCopy.HERE },
        onDismiss = { info = false }, notes = InfoCopy.recoveryNotes(ready, strapScore),
    )
}



/** How many score points a driver is from your normal to fill its half of the bar. */
private const val DRIVER_RANGE = 50f

/* ----------------------------------------------- Charge --------------------------------------------- */

/**
 * The Charge detail: the day's curve to scrub, where it started and how high and low it went, what filled and drained
 * it, and the sentence for the time of day.
 */
@Composable
private fun ChargeDetail(
    state: DayUiState, r: RecoveryResult?, stripDate: LocalDate, history: DailyHistory,
    onOpen: (Detail) -> Unit, onSwitch: (Detail) -> Unit, onSelectDay: (LocalDate) -> Unit, contentPadding: PaddingValues, onBack: () -> Unit,
) {
    // [state] and [r] are the day held for a moment by [ScoreDetail] ([rememberDayHold]); the strip follows [stripDate].
    val c = r?.charge
    val now = c?.latest?.let(::chargeShown)
    val atWake = c?.atWake?.toInt()
    val color = MetricColors.charge
    val today = LocalDate.now()
    val isToday = state.date == today
    var scrub by remember(state.date) { mutableStateOf<DetailHeadline?>(null) }
    var info by rememberSaveable { mutableStateOf(false) }
    // Charge runs on heart rate, so the days with heart rate are the days with a Charge.
    val strip = DetailCopy.strip(stripDate, today, emptySet())
    val withData = daysWithData(DailyMetric.HeartRate, strip.first().date.minusDays(1), strip.last().date, history)
    // The latest Charge is where the curve ends, which can be well before now while the strap catches up.
    val lastAt = c?.points?.lastOrNull { it.state != Recovery.State.NoData }?.t
    val stale = isToday && lastAt != null && System.currentTimeMillis() / 1000 - lastAt > 30 * 60
    val headline = when {
        c == null || !c.anchored ->
            DetailHeadline.none(stringResource(R.string.glow_recovery_waiting), stringResource(R.string.glow_recovery_after_first_night))
        now == null ->
            DetailHeadline.none(stringResource(R.string.glow_no_reading_yet), stringResource(R.string.glow_recovery_needs_heart_rate))
        else -> DetailHeadline(
            now.toString(),
            when {
                stale -> stringResource(R.string.glow_recovery_at_time, clock(lastAt))
                isToday -> stringResource(R.string.glow_recovery_now_lower)
                else -> stringResource(R.string.glow_recovery_end_of_day)
            },
            Narrative.chargeHeadline(now),
        )
    }
    val day = state.dayStart..state.dayEnd
    val step = 15 * 60L
    val values = remember(c?.points, day) { c?.points?.let { bucket(it, day, step) }.orEmpty() }
    val resources = LocalResources.current

    // TODO(step 6): Week and longer wait for a stored Charge history; the app works out only the day shown, so there are no pills.
    DetailTemplate(
        Score.Energy.title, color, siblings(Detail.OfScore(Score.Energy), onSwitch), onInfo = { info = true }, onBack = onBack,
        contentPadding = contentPadding, headline = headline,
        strip = DetailCopy.strip(stripDate, today, withData), onDay = onSelectDay,
        ranges = listOf(Range.Day), range = Range.Day, onRange = {}, scrubbed = { scrub },
        // The figures are the held day's, so they move when it does, not with the strip.
        headlineDay = state.date,
        heroValue = now?.let { shown -> { DetailGauge(shown / 100f, color, key = Score.Energy) { DetailScoreNumber(shown, state.date) } } },
    ) {
        // What filled and drained it, each a bar from your normal (board HaloDetailEnergy).
        if (c != null && c.anchored && now != null) item {
            val rows = TabCopy.chargeRows(c.recharged, c.drainedExercise, c.drainedStress, c.drainedLiving)
            val biggest = rows.maxOf { row -> row.amount }.coerceAtLeast(1)
            Column {
                HaloTitle(
                    stringResource(R.string.glow_recovery_what_drove), variant = TitleVariant.OutOfCard,
                    note = stringResource(R.string.glow_detail_since_woke),
                )
                DetailDrivers(
                    rows.map { row ->
                        val n = row.amount
                        val up = row.up
                        DetailDriver(row.name, if (up || n == 0) row.value else "\u2212$n", null, (if (up) n else -n) / biggest.toFloat())
                    },
                    color, scaleWords(),
                )
            }
        }
        item {
            if (c == null || now == null || c.points.size < 2) DetailEmpty(TabCopy.chargeLine(now, atWake, c?.anchored == true))
            else Column(Modifier.padding(top = Space.S8)) {
                // The Charge curve (chart kit): sleep fills it, the day drains it. Scrubbing moves the number.
                // The axis is the whole day, so a curve covering a few hours leaves a gap that reads as time without a Charge.
                HaloTitle(
                    stringResource(R.string.glow_detail_through_day), variant = TitleVariant.OutOfCard,
                    note = atWake?.let { stringResource(R.string.glow_detail_at_waking_note, it) },
                )
                DetailLineChart(
                    values, color, DayClock.HOUR_LABELS, yRange = 0f..100f,
                    onScrub = { i ->
                        scrub = i?.let { values[it] }?.let { v ->
                            val shown = chargeShown(v)
                            val at = resources.getString(R.string.glow_recovery_at_time, clock(day.first + i * step))
                            DetailHeadline(shown.toString(), at, Narrative.chargeHeadline(shown))
                        }
                    },
                )
                // A figure the day doesn't have (no waking without a night's sleep) is left out, the others share the row.
                val figures = listOf(
                    atWake?.toString() to stringResource(
                        if (c.strapOffOvernight) R.string.glow_recovery_at_start else R.string.glow_recovery_at_waking,
                    ),
                    c.highest?.let(::chargeShown)?.toString() to stringResource(R.string.glow_recovery_highest),
                    c.lowest?.let(::chargeShown)?.toString() to stringResource(R.string.glow_recovery_lowest),
                ).filter { it.first != null }
                if (figures.isNotEmpty()) HaloFigures(figures, Modifier.padding(top = Space.S16))
            }
        }
        if (now != null) item {
            Column {
                val drained = TabCopy.drainedAmount(c.drained).toInt()
                DetailSentence(DetailCopy.charge(now, atWake, drained, c.anchored, isToday, LocalTime.now().hour))
                InfoCopy.chargeNotes(c).firstOrNull()?.let { note ->
                    Box(Modifier.clickable { info = true }) { HaloNote(note, variant = NoteVariant.Caveat, dot = color) }
                }
            }
        }
        item { ScoreRelated(Score.Energy, state, r, history, onOpen) }
    }

    if (info) InfoSheet(
        InfoCopy.of(Score.Energy), color, now?.let(InfoCopy::chargeBar), now?.let { InfoCopy.HERE },
        onDismiss = { info = false }, notes = InfoCopy.chargeNotes(c),
    )
}

/** A day's page as [rememberDayHold] keeps it: the day, its result, and the strap's own score for its night. */
private class HeldDay(val state: DayUiState, val result: RecoveryResult, val strapScore: Int?)

/* ---------------------------------------------- Related --------------------------------------------- */

/**
 * The rows under a score: the other score, last night, and the body signals that move it most, each with the day's
 * value, opening its detail.
 */
@Composable
private fun ScoreRelated(score: Score, state: DayUiState, r: RecoveryResult?, history: DailyHistory, onOpen: (Detail) -> Unit) {
    // Before the first night Charge is only the simulation's starting guess: a dash, as on the Recovery tab's battery.
    val charge = r?.charge?.takeIf { it.anchored }?.latest?.let(::chargeShown)
    val chargeWaiting = if (r?.charge?.anchored == false) org.openstrap.app.presentation.AFTER_FIRST_NIGHT else NO_VALUE
    val asleep = state.asleepSeconds
    val metrics = if (score == Score.Recovery) listOf(Metric.Hrv, Metric.RestingHr) else listOf(Metric.Stress)
    RelatedPanel {
        if (score == Score.Recovery) {
            val word = charge?.let(Narrative::chargeHeadline) ?: chargeWaiting
            ScoreRow(Score.Energy, MetricColors.charge, charge?.toString(), word, divider = false, onOpen)
        } else RecoveryScoreRow(r?.readiness, divider = false, onOpen)
        MetricRow(
            stringResource(R.string.glow_recovery_last_night), MetricColors.sleepDeep, asleep?.let { Units.duration(it) },
            stringResource(if (asleep == null) R.string.glow_recovery_no_sleep else R.string.glow_recovery_asleep),
            onClick = { onOpen(Detail.OfScore(Score.Sleep)) }, icon = Score.Sleep.rowIcon(),
        )
        metrics.forEach { m -> RelatedMetricRow(m, state, history, divider = true, onOpen, nightScoped = true) }
    }
}

/** The score on a detail header: the header's one dotted number. */
@Composable
internal fun DetailScoreNumber(score: Int, day: LocalDate? = null) =
    DayNumber(score.toString(), day, Modifier.detailNumber(score.toString()), BigNumber.Second)
