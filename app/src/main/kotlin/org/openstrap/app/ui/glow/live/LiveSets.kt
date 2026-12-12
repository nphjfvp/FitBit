package org.openstrap.app.ui.glow.live

import org.openstrap.app.ui.glow.HaloStepper
import org.openstrap.app.ui.glow.HaloBigNumber
import org.openstrap.app.ui.glow.BigNumber
import org.openstrap.app.ui.glow.ButtonSpec
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.theme.Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstrap.app.data.Strength
import org.openstrap.app.data.db.AppWorkoutSet
import org.openstrap.app.data.db.ExerciseRow
import org.openstrap.app.device.ConnectionState
import org.openstrap.app.device.WorkoutState
import org.openstrap.app.ui.components.HapticEvent
import org.openstrap.app.ui.components.pressClickable
import org.openstrap.app.ui.components.rememberHaptics
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.glow.GlowLayout
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.Raised
import org.openstrap.app.ui.glow.activeSecondsState
import org.openstrap.app.ui.glow.workoutClock
import org.openstrap.app.ui.glow.dotClock
import org.openstrap.app.ui.glow.workoutColor
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.presentation.WorkoutCopy
import org.openstrap.app.ui.workout.strengthMoment
import org.openstrap.app.ui.dashboard.LocalHeartZones
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.minimumInteractiveComponentSize
import org.openstrap.app.R


/**
 * Strength (workouts spec 2.4, boards StrengthSet, StrengthLog and StrengthRest), with the total small on top.
 *
 * In a set: set N of M and its exercise (tap to name or change it), the set's clock in dots on a glow in the zone's
 * colour, the sets as dots, the heart rate and zone, the sets done with their reps, weight, time and peak, and one big
 * Set done. Resting: the rest left in dots on a card lit in rest lilac, the heart rate and how far it dropped, its line
 * falling toward the level that ends rest sooner, what's next, +30 s and Start set N. The strap buzzes when rest ends.
 *
 * With logging on ([WorkoutState.Recording.logSets]), the log card follows each set while rest runs underneath: reps
 * and kg filled from the last set of the exercise ([Strength.prefill]), Skip or Save, and Next exercise.
 *
 * [compact] (half a phone stood like a laptop, the heart rate on the other half): each card is one row with its clock,
 * and the sets done and what's next are left out, so the buttons stay on screen.
 */
@Composable
internal fun LiveStrengthScreen(
    r: WorkoutState.Recording,
    liveHeartRate: Int?,
    history: List<Pair<Long, Int>>,
    connection: ConnectionState,
    contentPadding: PaddingValues,
    controls: LiveControls,
    exercises: List<ExerciseRow>,
    onStartSet: () -> Unit,
    onSetDone: () -> Unit,
    onExtendRest: () -> Unit,
    onExercise: (String?) -> Unit,
    onLog: (index: Int, exercise: String?, reps: Int, kg: Float) -> Unit,
    compact: Boolean = false,
) {
    val heartZones = LocalHeartZones.current
    val now = nowTickingState()
    val connected = connection is ConnectionState.Connected
    val bpm = liveHeartRate.takeIf { connected && !r.paused }
    ZoneTick(bpm, r)
    val color = if (r.resting && !r.paused) RestColor else workoutColor(r, liveHeartRate, connected, heartZones)
    // Read where it shows (the cards' clocks, the paused figures, the log card), so the screen holds still between
    // seconds. The rest of the screen doesn't move with the clock: [steady] is the moment without its seconds, which
    // only the clocks read, so it needs no time at all.
    val momentNow = { strengthMoment(r, now.value, bpm, history) }
    val steady = remember(r, bpm, history) { strengthMoment(r, 0, bpm, history).copy(setSeconds = 0, restLeft = null) }
    val haptics = rememberHaptics()
    var naming by rememberSaveable { mutableStateOf(false) }
    // Sets whose log card was skipped, so it doesn't come back.
    val skipped = rememberSaveable(r.workout.start) { mutableStateListOf<Int>() }
    val unlogged = r.sets.lastOrNull { it.end != null }?.takeIf { r.logSets && it.reps == null && it.index !in skipped && !r.inSet }
    val active = activeSecondsState(r)
    val sport = if (r.resting && !r.paused) RestColor else liveColor(r)
    LiveFrame(
        r, color, connected, contentPadding, controls, time = { active.value },
        battery = (connection as? ConnectionState.Connected)?.batteryPercent, fill = true, pauseWhite = false,
        paused = { LivePaused(r, liveHeartRate.takeIf { connected }, history, listOf(
            r.setsCounted.toString() to stringResource(R.string.workout_live_figure_sets),
            Strength.kgLifted(r.sets)?.let { Strength.kgText(it) } to stringResource(R.string.workout_live_figure_kg_lifted),
            r.workout.maxHeartRate?.toString() to stringResource(R.string.workout_live_figure_peak_bpm),
        )) },
    ) {
        val moment = steady
        // Board HaloLiveStrengthSet and HaloLiveStrengthRest: the lit hero, a solid card, the plain figures, then the
        // screen's own next step as the one white tap, with Pause dark.
        StrengthHero(r, moment, momentNow, sport) { naming = true }
        if (!compact) LiveCard {
            if (r.resting && !r.inSet) {
                HeartLine(
                    bpm, r.maxHeartRate, r.paused,
                    unit = moment.drop?.takeIf { it > 0 && bpm != null }?.let { stringResource(R.string.workout_live_bpm_down_unit, it) },
                )
                val since = r.sets.lastOrNull()?.end
                val rule = Strength.Rest.parse(r.workout.rest) ?: Strength.Rest.DEFAULT
                if (since != null) FallingHeart(remember(history, since) { history.filter { it.first >= since - 10 } }, rule.belowBpm)
                // Two lines, what the line is and then when rest ends, so they never run into one sentence.
                Column(verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                    Text(stringResource(R.string.workout_live_sets_falling_description), color = GlowType.noteColor,
                        style = GlowType.noteSmall)
                    Text(WorkoutCopy.restRule(rule.belowBpm), color = RestColor, style = GlowType.noteSmall)
                }
            } else {
                HeartLine(bpm, r.maxHeartRate, r.paused)
                DoneSets(r.sets, history, logSets = r.logSets, pending = unlogged?.index)
            }
        }
        if (!compact) {
            val kg = Strength.kgLifted(r.sets)?.let { Strength.kgText(it) }
            val avg = history.takeIf { it.isNotEmpty() }?.let { h -> h.sumOf { it.second } / h.size }
            LiveFigures(listOf(
                kg to stringResource(R.string.workout_live_figure_kg_lifted),
                r.setsCounted.toString() to stringResource(R.string.workout_live_figure_sets),
                avg?.toString() to stringResource(R.string.workout_live_figure_avg_bpm),
            ))
        }
        Spacer(Modifier.weight(1f))
        when {
            r.inSet -> HaloButton(
                stringResource(R.string.workout_live_sets_set_done), { haptics.perform(HapticEvent.SetDone); onSetDone() },
                Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Main, icon = AppIcons.Tick02,
            )
            else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonSpec.PairGap)) {
                if (r.resting) HaloButton(
                    stringResource(R.string.workout_live_sets_add_30_s), onExtendRest, Modifier.width(96.dp),
                    HaloButtonVariant.Secondary, HaloButtonSize.Main,
                )
                HaloButton(
                    stringResource(R.string.workout_live_sets_start_set, moment.setNumber), onStartSet, Modifier.weight(1f),
                    HaloButtonVariant.Primary, HaloButtonSize.Main, icon = AppIcons.PlayFill,
                )
            }
        }
        val target = r.workout.setsTarget
        if (!compact && target != null && moment.done >= target && !r.inSet) {
            Text(
                pluralStringResource(R.plurals.workout_live_sets_all_done, target, target), color = GlowType.noteColor,
                style = GlowType.secondary, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
    }
    if (unlogged != null) LogCard(
        unlogged, r.sets, exercises, history, restLeft = { momentNow().restLeft },
        onSave = { exercise, reps, kg -> onLog(unlogged.index, exercise, reps, kg) },
        onSkip = { skipped += unlogged.index },
        onNextExercise = { skipped += unlogged.index; naming = true },
    )
    if (naming) ExerciseSheet(r.exercise, exercises.map { it.name }, onPick = { onExercise(it); naming = false },
        onDismiss = { naming = false })
}

/**
 * The strength hero (boards HaloLiveStrengthSet and HaloLiveStrengthRest), in orange for a set and lilac for a rest:
 * set N of M and its exercise, a bar of the sets, the set's clock or the rest left as the one dotted number, and what
 * the strap will do or what is next in its line.
 */
@Composable
private fun StrengthHero(
    r: WorkoutState.Recording, moment: org.openstrap.app.ui.workout.StrengthMoment, now: () -> org.openstrap.app.ui.workout.StrengthMoment,
    color: Color, onName: () -> Unit,
) {
    val tint = heroTint(color)
    val resting = r.resting && !r.inSet
    LiveHero(color, liveAngle(r)) {
        when {
            r.inSet -> HeroTitle(WorkoutCopy.setOf(moment.setNumber, r.workout.setsTarget), null, tint) { ExercisePill(r.exercise, onName) }
            resting -> HeroTitle(
                stringResource(R.string.workout_live_sets_rest_title),
                stringResource(R.string.workout_live_sets_after, WorkoutCopy.setOf(moment.done, r.workout.setsTarget)), tint,
            )
            else -> HeroTitle(
                stringResource(if (moment.setNumber == 1) R.string.workout_live_sets_ready_first else R.string.workout_live_sets_rest_over),
                null, tint,
            ) { ExercisePill(r.exercise, onName) }
        }
        SetSegments(r.sets.count { it.end != null }, r.workout.setsTarget)
        when {
            r.inSet -> {
                DotClock({ dotClock(now().setSeconds) }, stringResource(R.string.workout_live_sets_in_this_set), tint)
                val rest = Strength.Rest.parse(r.workout.rest) ?: Strength.Rest.DEFAULT
                HeroLine(stringResource(R.string.workout_live_sets_set_line,
                    org.openstrap.app.ui.workout.StartCopy.restText(rest.seconds)), tint)
            }
            resting -> {
                DotClock({ dotClock((now().restLeft ?: 0).coerceAtLeast(0)) }, stringResource(R.string.workout_live_unit_left), tint)
                val next = r.exercise?.lowercase()?.let { e -> listOfNotNull(e, moment.nextLoad).joinToString(" ") }
                    ?.let { stringResource(R.string.workout_live_sets_next_set_exercise, moment.setNumber, it) }
                    ?: stringResource(R.string.workout_live_sets_next_set, moment.setNumber)
                // Name it stays through the rest, where the next sets are named.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.S12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { HeroLine(stringResource(R.string.workout_live_sets_next_line, next), tint) }
                    ExercisePill(r.exercise, onName)
                }
            }
            else -> HeroLine(stringResource(R.string.workout_live_sets_next_tap_start, WorkoutCopy.setOf(moment.setNumber,
                r.workout.setsTarget)), tint)
        }
    }
}

/** A clock as the hero's one number, its own scope: the second it reads composes only it again, not the card around it. */
@Composable
private fun DotClock(text: () -> String, unit: String, tint: Color) = HaloBigNumber(text(), BigNumber.Live, unit = unit, unitColor = tint)

/**
 * The heart rate since the set ended (board HaloLiveStrengthRest): a white line with a dot at now, the level that ends
 * rest as a dashed lilac rule, and a faint dashed run from the dot toward that level.
 */
@Composable
private fun FallingHeart(readings: List<Pair<Long, Int>>, level: Int?) {
    if (readings.size < 2) return
    val lo = minOf(readings.minOf { it.second }, level ?: Int.MAX_VALUE) - 5
    val hi = readings.maxOf { it.second } + 5
    val from = readings.first().first
    val to = maxOf(readings.last().first, from + 60)
    val described = stringResource(R.string.workout_live_sets_falling_description)
    Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = described }) {
        // With a level to reach the line takes the first 63 percent of the width and the rest is the run toward it;
        // without one (rest on the clock) there is no run, so the line spans the band.
        val reach = size.width * if (level != null) FALLING_REACH else 1f
        fun x(t: Long) = (t - from).toFloat() / (to - from) * reach
        fun y(v: Int) = size.height - (v - lo).toFloat() / (hi - lo) * size.height
        if (level != null) dashedLine(RestColor.copy(alpha = 0.8f), Offset(0f, y(level)), Offset(size.width, y(level)),
            1.5.dp.toPx(), 4.dp.toPx(), 4.dp.toPx())
        val path = Path().apply {
            readings.forEachIndexed { i, (t, v) -> if (i == 0) moveTo(x(t), y(v)) else lineTo(x(t), y(v)) }
        }
        drawPath(path, Color.White, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round))
        val now = Offset(x(readings.last().first), y(readings.last().second))
        if (level != null) dashedLine(
            Ink.Disabled, now, Offset(size.width * FALLING_TARGET, y(level)), 2.dp.toPx(), 3.dp.toPx(), 4.dp.toPx(),
        )
        drawCircle(Color.White, 4.5.dp.toPx(), now)
    }
}

/** A line of short strokes [on] long with [off] between, drawn stroke by stroke (the boards' dashed rule). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.dashedLine(color: Color, from: Offset, to: Offset, width: Float,
    on: Float, off: Float) {
    val length = (to - from).getDistance()
    if (length <= 0f) return
    val step = (to - from) / length
    var at = 0f
    while (at < length) {
        drawLine(color, from + step * at, from + step * minOf(at + on, length), width)
        at += on + off
    }
}

/** Segments shown past the sets done when the workout has no set count. */
private const val OPEN_SETS_AHEAD = 3

private const val FALLING_REACH = 0.63f
private const val FALLING_TARGET = 0.85f

/**
 * The sets as a row of solid segments (workout-rules.md, Progress): done at 55 percent, the set under way or next white,
 * the rest 18 percent. Never dots.
 */
@Composable
private fun SetSegments(done: Int, target: Int?) {
    // With no set count, a couple more than done: a lone full-width bar would read as a finished set.
    val total = maxOf(target ?: (done + OPEN_SETS_AHEAD), done + 1)
    val described = target?.let {
        pluralStringResource(R.plurals.workout_live_sets_dots_description_to_go, done, done, (it - done).coerceAtLeast(0))
    }
        ?: pluralStringResource(R.plurals.workout_live_sets_dots_description, done, done)
    org.openstrap.app.ui.glow.HaloProgressSegments(total, done, Modifier.semantics { contentDescription = described })
}

/** The exercise as a dark pill to tap, or "Name it" while the sets are only numbered. */
@Composable
private fun ExercisePill(name: String?, onClick: () -> Unit) {
    val shape = CircleShape
    Text(
        name ?: stringResource(R.string.workout_live_sets_name_it), color = Color.White, style = GlowType.secondary, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.minimumInteractiveComponentSize().clip(shape).background(Ink.Scrim).pressClickable(onClick, shape)
            .padding(horizontal = Space.S12, vertical = Space.S8),
    )
}

/** The sets done, newest first: "Set 2" in grey and "10 × 60 kg, 0:51, peak 148" (board HaloLiveStrengthSet). */
@Composable
private fun DoneSets(sets: List<AppWorkoutSet>, history: List<Pair<Long, Int>>, logSets: Boolean, pending: Int?) {
    val done = sets.filter { it.end != null }.asReversed()
    if (done.isEmpty()) return
    // The peaks scan the readings, so they're worked out when a set or the readings change, not on every pass.
    val lines = remember(done, history) { done.take(4).map { s -> WorkoutCopy.setLine(s, Strength.peak(history, s.start, s.end!!)) } }
    // A set whose log card was skipped has no reps: say so rather than show only its time.
    val skippedWord = stringResource(R.string.workout_live_sets_skipped)

    Column(Modifier.fillMaxWidth()) {
        done.take(4).forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().padding(vertical = Space.S8), horizontalArrangement = Arrangement.spacedBy(Space.S12)) {
                Text(stringResource(R.string.workout_live_sets_row, s.index + 1), color = GlowType.noteColor,
                    style = GlowType.secondary)
                val skipped = logSets && s.reps == null && s.index != pending
                val text = when {
                    !skipped -> lines[i]
                    lines[i].isEmpty() -> skippedWord
                    else -> stringResource(R.string.workout_live_sets_skipped_line, lines[i])
                }
                Text(text, color = Color.White, style = GlowType.secondary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The log card after a set (board StrengthLog): the set done with its time and peak, its exercise, reps and kg
 * steppers filled from the last set of that exercise, Skip or Save, and Next exercise. Rest runs underneath.
 */
@Composable
private fun LogCard(
    set: AppWorkoutSet, sets: List<AppWorkoutSet>, exercises: List<ExerciseRow>, history: List<Pair<Long, Int>>, restLeft: () -> Long?,
    onSave: (exercise: String?, reps: Int, kg: Float) -> Unit, onSkip: () -> Unit, onNextExercise: () -> Unit,
) {
    val row = exercises.firstOrNull { it.name.equals(set.exercise, ignoreCase = true) }
    val (fillReps, fillKg) = remember(set.index) { Strength.prefill(set.exercise, sets, row?.lastReps, row?.lastKg) }
    // "Filled from your last set" only when there was one to fill from.
    val hadLast = sets.any { it.reps != null && it.exercise.equals(set.exercise, ignoreCase = true) } || row?.lastReps != null
    var reps by rememberSaveable(set.index) { mutableStateOf(fillReps) }
    var kg by rememberSaveable(set.index) { mutableStateOf(fillKg) }
    val peak = Strength.peak(history, set.start, set.end ?: set.start)
    val time = workoutClock((set.end ?: set.start) - set.start)
    val left = restLeft()?.let { workoutClock(it.coerceAtLeast(0)) }
    val note = when {
        peak != null && left != null -> stringResource(R.string.workout_live_log_note_peak_rest, time, peak, left)
        peak != null -> stringResource(R.string.workout_live_log_note_peak, time, peak)
        left != null -> stringResource(R.string.workout_live_log_note_rest, time, left)
        else -> stringResource(R.string.workout_live_log_note, time)
    }
    HaloSheet(onSkip, stringResource(R.string.workout_live_log_title, set.index + 1), note = note) {
        Text(set.exercise ?: stringResource(R.string.workout_live_log_numbered_set), color = Color.White, style = GlowType.body)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            LogCard(
                stringResource(R.string.workout_live_log_reps), reps.toString(), stringResource(R.string.workout_live_log_fewer_reps),
                stringResource(R.string.workout_live_log_more_reps), Modifier.weight(1f),
                { reps = Strength.stepReps(reps, -1) }, { reps = Strength.stepReps(reps, 1) },
            )
            LogCard(
                stringResource(R.string.workout_live_log_kg), Strength.kgText(kg), stringResource(R.string.workout_live_log_less_weight),
                stringResource(R.string.workout_live_log_more_weight), Modifier.weight(1f),
                { kg = Strength.stepKg(kg, -1) }, { kg = Strength.stepKg(kg, 1) },
            )
        }
        Text(
            stringResource(if (hadLast) R.string.workout_live_log_filled else R.string.workout_live_log_unfilled), color = Ink.Secondary,
            style = GlowType.secondary,
        )
        ButtonPair(
            stringResource(R.string.workout_live_log_skip),
            onSkip,
            stringResource(R.string.workout_live_log_save),
            { onSave(set.exercise, reps, kg) },
            leftIcon = AppIcons.X,
            rightIcon = AppIcons.Tick02,
        )
        HaloButton(stringResource(R.string.workout_live_log_next_exercise), onNextExercise, Modifier.fillMaxWidth(), icon = AppIcons.Plus)
    }
}

/** A log card: its label over a [HaloStepper] with the value in a row's size, two abreast on the sheet. */
@Composable
private fun LogCard(
    label: String,
    value: String,
    less: String,
    more: String,
    modifier: Modifier,
    onLess: () -> Unit,
    onMore: () -> Unit,
) {
    // Half a sheet wide, two steppers abreast: the card rule's inset would leave the 44 buttons no room, so it keeps 12.
    org.openstrap.app.ui.glow.HaloCard(modifier, fill = org.openstrap.app.ui.glow.CardFill.None) {
        Column(Modifier.padding(Space.S12), verticalArrangement = Arrangement.spacedBy(Space.S8)) {
            Text(label, color = Ink.Secondary, style = GlowType.secondary)
            org.openstrap.app.ui.glow.HaloStepper(less, more, onLess, onMore, Modifier.fillMaxWidth()) {
                org.openstrap.app.ui.glow.StepperNumber(value, null, size = org.openstrap.app.ui.glow.StepperSize.Row)
            }
        }
    }
}

/**
 * Naming the exercise: a field to type one, then yours (last used first) and the common lifts; or no name, so the sets
 * are just numbered.
 */
@Composable
private fun ExerciseSheet(current: String?, used: List<String>, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    HaloSheet(onDismiss, stringResource(R.string.workout_live_exercise_title), note = stringResource(R.string.workout_live_exercise_note)) {
        BasicTextField(
            typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = GlowType.body.copy(color = Color.White), cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (typed.isNotBlank()) onPick(typed) }),
            decorationBox = { field ->
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(GlowLayout.TileShape).background(Raised).padding(horizontal = Space.S16),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (typed.isEmpty()) Text(
                            stringResource(R.string.workout_live_exercise_type), color = Ink.Secondary,
                            style = GlowType.body,
                        )
                        field()
                    }
                    if (typed.isNotBlank()) Icon(
                        AppIcons.Tick02, stringResource(R.string.workout_live_exercise_use), tint = Color.White,
                        // 48 dp to tap, the mark drawn 20 dp as before, and moved out so it stays where it was.
                        modifier = Modifier.offset(x = 10.dp).size(48.dp).clip(CircleShape)
                            .pressClickable({ onPick(typed) }, CircleShape).padding(Space.S12),
                    )
                }
            },
        )
        val names = Strength.exerciseList(used).filter { typed.isBlank() || it.contains(typed.trim(), ignoreCase = true) }
        val nowLabel = stringResource(R.string.workout_live_exercise_now)
        Column {
            names.forEachIndexed { i, name ->
                val picked = name.equals(current, ignoreCase = true)
                // A pick, not a way on: no chevron, and a tick marks the one in use.
                NavRow(name, divider = i > 0, onClick = { onPick(name) }, trailing = {
                    if (picked) Icon(AppIcons.Tick02, nowLabel, tint = Color.White, modifier = Modifier.size(20.dp))
                })
            }
        }
        if (current != null) HaloButton(
            stringResource(R.string.workout_live_exercise_no_name), { onPick(null) }, Modifier.fillMaxWidth(), icon = AppIcons.X,
        )
    }
}
