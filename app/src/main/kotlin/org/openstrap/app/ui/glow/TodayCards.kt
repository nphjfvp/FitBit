package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.Space
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import org.openstrap.app.ui.dashboard.DailyHistory
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.TodayCopy
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.glow.pictures.WeekRings

/*
 * The pieces Today is built from (spec 4.2): the hero's parts, strips, edge cards and lists. Each card has one home
 * on the screen and opens its detail. The words come from [TodayCopy].
 */

/**
 * Your week (spec 4.2): Monday to Sunday as a ring a day in Steps' lime ([WeekRings]), full for a day at the goal, a
 * day to come its faint track alone, and "4 of 7 days at goal" as the title row's note. Unlit, with no number: the
 * rings are the card. Today's steps are the live count, the days before come from Steps' daily [history]. It opens the
 * week story.
 */
@Composable
internal fun WeekCard(
    state: DayUiState, history: DailyHistory?, modifier: Modifier = Modifier,
    /** Opens the week story. */
    onClick: (() -> Unit)? = null,
) {
    val goal = org.openstrap.app.ui.dashboard.LocalGoals.current.steps
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    // The phone's own week, as everywhere else and on the page it opens ([TodayCopy.thisWeek]).
    val firstDay = remember { org.openstrap.app.data.Weeks.firstDay() }
    val start = org.openstrap.app.data.Weeks.start(state.date, firstDay)
    val end = start.plusDays(org.openstrap.app.data.Weeks.DAYS - 1L)
    val stored by remember(start, history) {
        history?.invoke(Metric.Steps.daily, start, end) ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    val today = java.time.LocalDate.now()
    val week = remember(stored, state.date, state.steps, goal, today) {
        org.openstrap.app.ui.dashboard.stepsWeek(
            state.date, state.steps, goal, stored.associate { it.date to it.value.roundToInt() }, today, firstDay,
        )
    }
    val shares = week.days.map { (_, steps) -> steps?.let { if (goal > 0) it.toFloat() / goal else 0f } }
    val atGoal = week.days.count { (_, steps) -> steps != null && goal > 0 && steps >= goal }
    HaloCard(modifier, size = HaloCardSize.Wide, onClick = onClick) {
        HaloTitle(
            stringResource(R.string.glow_today_week_title),
            note = pluralStringResource(R.plurals.glow_today_week_at_goal, week.days.size, atGoal, week.days.size),
        )
        Spacer(Modifier.height(Space.S12))
        WeekRings(
            shares, MetricColors.steps, PictureSize.Wide, Modifier.fillMaxWidth().height(WidePictureHeight),
            today = week.days.indexOfFirst { (day, _) -> day == state.date },
        )
        Row(Modifier.fillMaxWidth().padding(top = Space.S8)) {
            week.days.forEach { (day, _) ->
                Text(
                    day.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, locale),
                    Modifier.weight(1f), color = if (day == state.date) Color.White else GlowType.footnoteColor,
                    style = GlowType.caption, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                )
            }
        }
    }
}

/* ---------------------------------------------- Lists ----------------------------------------------- */

/** A row of a body list: a value against your [normal] ([org.openstrap.app.ui.glow.rememberNormal]). */
internal class BodyRow(
    val name: String, val color: Color, val value: Float?, val normal: org.openstrap.app.data.History.Normal?, val unit: String, val metric: Metric,
    /** What the row says while its normal is forming, "Learning, 5 of 7 nights"; null for the plain word. */
    val learning: String? = null,
    /** Where [value] comes from, when it isn't a plain figure read against [normal]. */
    val source: BodyValue = BodyValue.Plain,
)

/** What a [BodyRow]'s value is. */
internal sealed interface BodyValue {
    /** The day's figure, read against your normal. */
    data object Plain : BodyValue

    /** unstrap's own estimate, which the row says. */
    data object Estimated : BodyValue

    /**
     * The day's latest reading: the row says [line] (when it was taken, awake or asleep) instead of a word against your
     * normal, and it has no tag or direction, since a single reading has no baseline of its own.
     */
    data class Latest(val line: String) : BodyValue
}

/**
 * Body values against your normal, each opening its metric, read and rounded as the Recovery tab's body signals are.
 * [waiting] is what an empty row says.
 */
@Composable
internal fun BodyList(
    title: String, rows: List<BodyRow>, waiting: String, onOpenMetric: (Metric) -> Unit, modifier: Modifier = Modifier, upTo: String? = null,
) {
    ListPanel(modifier, title = title, note = stringResource(R.string.glow_today_against_normal), marker = upTo) {
        rows.forEachIndexed { i, r ->
            val source = r.source
            val direction = if (source is BodyValue.Latest) null else org.openstrap.app.data.History.status(r.value, r.normal)
            val tag = org.openstrap.app.ui.dashboard.bodyTag(r.metric, direction)
            MetricRow(
                r.name, r.color, r.value?.let { r.metric.formatWithUnit(it) },
                // The tag already says which way it is off, so the word against your normal gives way to it.
                when {
                    r.value == null -> waiting
                    source is BodyValue.Latest -> source.line
                    r.normal == null && r.learning != null -> r.learning
                    source == BodyValue.Estimated ->
                        if (tag != null) stringResource(R.string.glow_today_estimated)
                        else stringResource(R.string.glow_today_body_estimated, TodayCopy.normalWord(direction))
                    tag != null -> null
                    else -> TodayCopy.normalWord(direction)
                },
                tag = tag, onClick = { onOpenMetric(r.metric) }, divider = i > 0,
                icon = r.metric.rowIcon(),
            )
        }
    }
}
