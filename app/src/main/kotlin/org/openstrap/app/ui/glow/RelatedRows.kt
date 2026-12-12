package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.data.History
import org.openstrap.app.data.Recovery
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.StressLevel
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.dashboard.DailyHistory
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.Detail
import org.openstrap.app.ui.dashboard.LatestReading
import org.openstrap.app.ui.dashboard.Score
import org.openstrap.app.ui.dashboard.SleepCopy
import org.openstrap.app.ui.dashboard.colorOf
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/**
 * Related metrics as list rows, each with the day's value and its word against your normal, opening its detail. With
 * [sleepRow], as a night-scoped detail has, the night's Sleep score leads.
 */
// The scores come from the metric's fixed definition and never change in place, so a stable list type wouldn't skip more often.
@Composable
internal fun RelatedList(
    related: List<Metric>, scores: List<Score>, state: DayUiState, recovery: org.openstrap.app.data.RecoveryResult?,
    history: DailyHistory, onOpen: (Detail) -> Unit, night: Boolean = false,
) {
    // A night's Sleep score leads, unless the metric lists it among its own related scores, where it takes its place.
    val sleepFirst = night && Score.Sleep !in scores
    RelatedPanel {
        if (sleepFirst) SleepScoreRow(state, divider = false, onOpen)
        related.forEachIndexed { i, m -> RelatedMetricRow(m, state, history, divider = i > 0 || sleepFirst, onOpen, nightScoped = night) }
        scores.forEachIndexed { i, score ->
            val divider = i > 0 || related.isNotEmpty() || sleepFirst
            when (score) {
                Score.Sleep -> SleepScoreRow(state, divider, onOpen)
                Score.Recovery -> RecoveryScoreRow(recovery?.readiness, divider, onOpen)
                else -> ActivityScoreRow(score, state, recovery, divider, onOpen)
            }
        }
    }
}

/** The "Related" list at the foot of a detail: the details next to this one, each a row opening it. */
@Composable
internal fun RelatedPanel(content: @Composable ColumnScope.() -> Unit) =
    DetailPanel(Modifier.padding(top = Space.S8), title = stringResource(R.string.glow_metrics_related), content = content)

/** A score as a related row: its [value] and [word] beside its name and icon, opening its detail. */
@Composable
internal fun ScoreRow(score: Score, color: Color, value: String?, word: String, divider: Boolean, onOpen: (Detail) -> Unit) = MetricRow(
    score.title, color, value, word, onClick = { onOpen(Detail.OfScore(score)) }, divider = divider, icon = score.rowIcon(),
)

/** One of Steps' Activity neighbours as a related row, with the value and line the Activity tab gives it. */
@Composable
private fun ActivityScoreRow(
    score: Score, state: DayUiState, recovery: org.openstrap.app.data.RecoveryResult?, divider: Boolean, onOpen: (Detail) -> Unit,
) {
    val a = recovery?.activity
    when (score) {
        Score.HeartPoints -> {
            val points = state.pai?.total?.let(Math::round)
            ScoreRow(
                score, ActivityLime, points?.toString(),
                points?.let {
                    org.openstrap.app.presentation.TabCopy.heartPoints(it, org.openstrap.app.presentation.ActivityCopy.HEART_POINTS_TARGET)
                } ?: AFTER_NEXT_SYNC,
                divider, onOpen,
            )
        }
        Score.ActiveMinutes -> ScoreRow(
            score, ActivityLime, a?.weekEquivalent?.toString(),
            a?.let {
                org.openstrap.app.presentation.TabCopy.activeMinutes(it.weekEquivalent, org.openstrap.app.data.Activity.MVPA_WEEKLY_TARGET)
            } ?: NO_VALUE,
            divider, onOpen,
        )
        Score.Calories -> {
            val e = recovery?.calories
            val active = e?.activeKcal?.let { kotlin.math.round(it).toInt() }
            ScoreRow(
                score, org.openstrap.app.ui.theme.MetricColors.calories, active?.let { Units.count(it) },
                e?.let {
                    org.openstrap.app.ui.dashboard.CaloriesCopy.rowLine(
                        active ?: 0, org.openstrap.app.ui.dashboard.LocalGoals.current.calories, kotlin.math.round(it.totalKcal).toInt(),
                    )
                } ?: stringResource(R.string.glow_activity_add_profile_to_see),
                divider, onOpen,
            )
        }
        else -> {
            val distance = dayDistance(a?.distanceMeters, state.distanceMeters)
            ScoreRow(
                score, org.openstrap.app.ui.theme.MetricColors.steps, distance?.let { Units.major(it, Units.Precision.Day) },
                if (distance == null) NO_VALUE else org.openstrap.app.presentation.ActivityCopy.distanceSource(a?.distanceMeters != null),
                divider, onOpen,
            )
        }
    }
}

/**
 * The night's Sleep score as a related row, with its word. A night with no score says so, as the Sleep tab does, rather
 * than "Nothing for this night" beside a night that is drawn.
 */
@Composable
internal fun SleepScoreRow(state: DayUiState, divider: Boolean, onOpen: (Detail) -> Unit) {
    val score = state.sleep?.score
    ScoreRow(
        Score.Sleep, org.openstrap.app.ui.theme.MetricColors.sleepDeep, score?.toString(),
        score?.let(org.openstrap.app.presentation.TabCopy::sleepScoreWord)
            ?: if (state.sleep != null) stringResource(R.string.glow_sleep_no_score) else NO_NIGHT_VALUE,
        divider, onOpen,
    )
}

/**
 * The day's Recovery as a related row, with its word: what the Recovery tab shows ([TodayCopy.recoveryShown]), so a day
 * with no score says why, or shows the strap's estimate when [strapScore] is given, rather than "No reading".
 */
@Composable
internal fun RecoveryScoreRow(
    ready: org.openstrap.app.data.Recovery.Readiness?, divider: Boolean, onOpen: (Detail) -> Unit, strapScore: Int? = null,
) {
    val shown = org.openstrap.app.presentation.TodayCopy.recoveryShown(ready, strapScore, NO_VALUE)
    ScoreRow(
        Score.Recovery, org.openstrap.app.ui.theme.MetricColors.readiness, shown.value?.toString(), shown.word ?: shown.line,
        divider, onOpen,
    )
}

/**
 * A body signal as a related row: the day's value and its word against your normal, marked when it's off normal. On a
 * page scoped to the night ([nightScoped]) blood oxygen is the night's average, elsewhere its latest reading, as
 * stress's is; stress's High tag judges that reading's level.
 */
@Composable
internal fun RelatedMetricRow(
    m: Metric, state: DayUiState, history: DailyHistory, divider: Boolean, onOpen: (Detail) -> Unit, nightScoped: Boolean = false,
) {
    // A night signal reads as everywhere else: last night's against the nights before (SleepCopy.NIGHT_SIGNALS).
    val night = m in SleepCopy.NIGHT_SIGNALS || (m == Metric.Spo2 && nightScoped)
    // Blood oxygen and stress on a day-scoped page are their latest reading, which has no normal to be read against.
    val latest = m in LatestReading.METRICS && !night
    val dayNormal = rememberNormal(m, state.date, history)
    val normal = if (night) SleepCopy.nightNormal(state, m) else dayNormal
    val v = if (night) SleepCopy.nightValue(state, m) else dayValue(m, state)
    // The heart rate moves all day, so it has no word against a normal; nor has a latest reading.
    val status = if (m == Metric.HeartRate || latest) null else History.status(v, normal)
    // A percent stays on its number, as on Recovery ("99%"): the line under it is the word, not the unit.
    val tag = relatedTag(m, v, status)
    MetricRow(
        // The unit stays on the number, as the boards write "60 bpm" and "57 ms", so the line under it is only the word.
        m.title, colorOf(m), v?.let { if (m == Metric.Spo2) "${m.format(it)}%" else "${m.format(it)} ${m.unit}".trim() },
        when {
            v == null -> NO_VALUE
            // Blood oxygen on a night page is the night's average.
            night && m == Metric.Spo2 -> stringResource(R.string.glow_today_spo2_night_average)
            // A night signal whose normal is still forming says so, with the count, as on every tab.
            night && normal == null -> SleepCopy.learning(state, m)
            // The time shows once the reading is an hour old or more.
            latest -> latestLine(m, state, java.time.Instant.now().epochSecond, tagged = tag != null, time = ::clock)
            // The tag already says which way it is off.
            tag != null -> null
            else -> DetailCopy.statusWord(status)
        },
        tag = tag, onClick = { onOpen(Detail.OfMetric(m, night)) }, divider = divider,
        icon = m.rowIcon(),
    )
}

/** A related row's tag: stress is judged by the level of its reading [v] (High is tagged), the rest by [status] against their normal. */
private fun relatedTag(m: Metric, v: Float?, status: Int?): org.openstrap.app.ui.dashboard.NewsTag? =
    if (m == Metric.Stress) v?.let { LatestReading.stressTag(StressLevel.of(it)) } else org.openstrap.app.ui.dashboard.bodyTag(m, status)
