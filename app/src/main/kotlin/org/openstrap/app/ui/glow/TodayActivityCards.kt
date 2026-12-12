package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.Space
import androidx.compose.runtime.ReadOnlyComposable
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import org.openstrap.app.presentation.Ranges
import org.openstrap.app.presentation.Units
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.openstrap.app.data.Workouts
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.dashboard.GoalFacts
import org.openstrap.app.ui.dashboard.GoalMetric
import org.openstrap.app.ui.dashboard.goalTag
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.glow.pictures.drawHourDots

/*
 * Today's activity cards: steps and the workout just done.
 */

/**
 * Steps on Today (spec 4.2): today's hourly bars in lime, the count in dots with its goal tag after it ([goalTag]:
 * Goal met and up the ladder), and the pace in words under it. A Wide has "Goal 8,000" as the title row's note. No
 * progress bar: the bars and the tag say how far. [facts] are the day's goal facts ([org.openstrap.app.ui.dashboard
 * .ActivityHistory.stepsFacts]). Without them the tag climbs only as far as the goal itself tells.
 */
@Composable
internal fun ActivityCard(
    state: DayUiState, onClick: () -> Unit, modifier: Modifier = Modifier, usual: List<Float>? = null, upTo: String? = null,
    /** The Partial day tag when the strap was worn for part of the day ([TitleTag]). */
    tag: TitleTag? = null,
    size: PictureSize = PictureSize.Wide,
    facts: GoalFacts? = null,
) {
    val goal = org.openstrap.app.ui.dashboard.LocalGoals.current.steps
    val isToday = state.date == java.time.LocalDate.now()
    val now = java.time.LocalTime.now()
    val pace = org.openstrap.app.presentation.ActivityCopy.paceOf(state.steps, usual, isToday, now.hour, now.minute)
    // A Small is half a row: a count in the thousands leaves no room for "steps" beside it, and the unit dropping to a
    // line of its own squeezed the bars to a sliver. The title already says Steps, so a Small has the number alone and
    // only the goal share under it, one line like Heart rate's beside it; the pace waits on the Wide and the page.
    val small = size == PictureSize.Small
    TodayPictureCard(
        stringResource(R.string.glow_today_steps_title), size, Units.count(state.steps, Units.DOT_LOCALE),
        if (small) null else stringResource(R.string.glow_today_steps), goalTag(GoalMetric.Steps, facts ?: GoalFacts(state.steps, goal)),
        if (small) org.openstrap.app.presentation.ActivityCopy.goalShare(state.steps, goal)
        else org.openstrap.app.presentation.ActivityCopy.activityLine(state.steps, goal, pace, isToday),
        modifier, note = stringResource(R.string.glow_today_steps_goal, Units.count(goal)), onClick = onClick, marker = upTo, titleTag = tag,
        picture = if (state.steps <= 0) null else { m -> HourBars(state.hourlySteps, MetricColors.steps, m) },
    )
}

/**
 * The day's steps hour by hour as dots in [ink], a dot per 250 steps (HaloCharts, Steps by hour): the latest hour with
 * steps in full ink and the rest a little dimmer.
 */
@Composable
// The hours arrive whole with each update and never change in place.
private fun HourBars(hourly: List<Float>, ink: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) { drawHourDots(hourly, null, ink) }
}

/** The workout just done, after it: how long it was, the average heart rate and the zone it mostly sat in. Lit from the left, about earlier. */
@Composable
internal fun WorkoutCard(w: org.openstrap.app.data.WorkoutAnalysis, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HaloCard(modifier, size = HaloCardSize.Wide, onClick = onClick) {
        HaloTitle(Workouts.sportName(w.workout.sportType), note = Ranges.times(w.shownStart, w.end))
        val mostly = w.zoneSeconds.withIndex().filter { it.value > 0 }.maxByOrNull { it.value }?.index
        EdgeValue(
            Units.length(w.activeSeconds, Units.DOT_LOCALE), stringResource(R.string.glow_today_workout_long),
            workoutLine(w.workout.averageHeartRate, mostly?.let { it + 1 }),
        )
        // Zone bar (chart kit): how the time was spent.
        ZoneBar(w.zoneSeconds, org.openstrap.app.ui.workout.ZONE_COLORS, Modifier.padding(top = Space.S8))
    }
}

/**
 * What the after-workout hero shows of the run (board HaloTodayAfter): its distance, else its length, as the one dotted
 * number, the length and the average heart rate beside it, and the time in zones as a bar under.
 */
@Composable
internal fun AfterWorkoutBody(w: org.openstrap.app.data.WorkoutAnalysis) = Column {
    val metres = w.distanceMeters?.takeIf { it >= MIN_KM_METRES }
    val mostly = w.zoneSeconds.withIndex().filter { it.value > 0 }.maxByOrNull { it.value }?.index
    val active = w.activeSeconds.coerceAtLeast(0)
    // Each figure says what it is: the big one is the distance, else the active time; the length and the heart rate
    // beside it are named too, so no duration stands alone.
    HeroReading(
        metres?.let { Units.major(it, Units.Precision.Day, Units.DOT_LOCALE) } ?: Units.length(active, Units.DOT_LOCALE),
        listOfNotNull(
            if (metres != null) Units.majorUnit() else stringResource(R.string.glow_today_after_active_time),
            if (metres != null) stringResource(R.string.glow_today_after_active, Units.duration(active)) else null,
            // A side line is one fact of at most 20 characters: the zones are in the bar under it.
            workoutLine(w.workout.averageHeartRate, if (w.workout.averageHeartRate != null) null else mostly?.let { it + 1 }),
        ),
    )
    Spacer(Modifier.height(Space.S12))
    ZoneBar(w.zoneSeconds, org.openstrap.app.ui.workout.ZONE_COLORS, Modifier)
    Text(
        stringResource(R.string.glow_today_after_zones), color = Ink.Secondary, style = GlowType.secondary,
        modifier = Modifier.padding(top = Space.S8), maxLines = 1,
    )
}

private const val MIN_KM_METRES = 1000f

/** The workout card's line: its average heart rate and the zone it mostly sat in, either alone, or null with neither. */
@Composable
@ReadOnlyComposable
private fun workoutLine(average: Int?, zone: Int?): String? = when {
    average != null && zone != null -> stringResource(R.string.glow_today_workout_average_zone, average, zone)
    average != null -> stringResource(R.string.glow_today_workout_average, average)
    zone != null -> stringResource(R.string.glow_today_workout_zone, zone)
    else -> null
}
