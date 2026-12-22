// The keyed effect opens the workout under way once it's known.
@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding", "UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.ui.components.PushContent
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLead
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.glow.RowTrail
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters

/** Where the gym log is: its overview, a [routine] by its id or a [workout] by its start, or over any an [exercise] by its name. */
private data class Place(val routine: Long?, val workout: Long?, val exercise: String?) {
    val depth get() = listOfNotNull(workout ?: routine, exercise).size
}

/** The gym log: an overview, a routine, a workout set by set and an exercise's progress, one screen each. */
@Composable
internal fun LiftsScreen(vm: LiftsViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    var routine by rememberSaveable { mutableStateOf<Long?>(null) }
    var workout by rememberSaveable { mutableStateOf<Long?>(null) }
    var exercise by rememberSaveable { mutableStateOf<String?>(null) }
    val active by vm.active.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.refresh() }
    // A workout under way is what the page is opened for.
    LaunchedEffect(active?.start) {
        active?.let {
            workout = it.start
            routine = null
        }
    }
    val back = {
        when {
            exercise != null -> exercise = null
            workout != null -> workout = null
            routine != null -> routine = null
            else -> onBack()
        }
    }
    BackHandler(onBack = back)
    val openRoutine = { id: Long ->
        workout = null
        routine = id
    }
    PushContent(Place(routine, workout, exercise), depth = Place::depth) { place ->
        when {
            place.exercise != null -> LiftsExercise(vm, place.exercise, contentPadding, back, onRename = { exercise = it })
            place.workout != null -> LiftsWorkout(vm, place.workout, contentPadding, back, onExercise = { exercise = it }, openRoutine)
            place.routine != null -> LiftsRoutine(vm, place.routine, contentPadding, back)
            else -> Overview(vm, contentPadding, back, onWorkout = { workout = it }, onExercise = { exercise = it }, openRoutine)
        }
    }
}

@Composable
private fun Overview(
    vm: LiftsViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onWorkout: (Long) -> Unit,
    onExercise: (String) -> Unit,
    onRoutine: (Long) -> Unit,
) {
    val log by vm.log.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val all = log
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_lifts_title), onBack) }
        if (error != null || problem != null) item { CoachBanner(error, problem) }
        when {
            all == null -> Unit
            review != null -> item { ReviewGroup(vm) }
            else -> {
                item { StartCard(vm, onWorkout, onRoutine) }
                if (all.any { it.end != null }) {
                    item { WeekCard(vm) }
                    item { MusclesCard(vm) }
                    item { WorkoutsGroup(vm, onWorkout) }
                    item { ExercisesGroup(vm, onExercise) }
                } else {
                    item { HaloCard { HaloNote(stringResource(R.string.halo_lifts_none)) } }
                }
                item { ImportGroup(vm) }
            }
        }
    }
}

/** The workout under way to go on with, or a new one: empty, a routine, or before there are any the exercises of one done. */
@Composable
private fun StartCard(vm: LiftsViewModel, onWorkout: (Long) -> Unit, onRoutine: (Long) -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    val w = active
    Column(verticalArrangement = Arrangement.spacedBy(Space.S24)) {
        if (w != null) RunningCard(w, { onWorkout(w.start) })
        else HaloButton(
            stringResource(R.string.halo_lifts_start), { vm.start() }, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
            HaloButtonSize.Main,
        )
        RoutinesGroup(vm, onRoutine)
        val again = remember(log) { Lifts.again(log.orEmpty()).take(AGAIN_SHOWN) }
        if (w == null && routines?.isEmpty() == true && again.isNotEmpty()) PageGroup(
            heading = stringResource(R.string.halo_lifts_again), footnote = stringResource(R.string.halo_lifts_again_note),
        ) {
            again.forEachIndexed { i, r ->
                HaloRow(
                    namesText(r.exercises), lead = RowLead.tile(AppIcons.ArrowCounterClockwise), titleLines = 2,
                    line = { RowLine(dayText(r.date, vm.today())) },
                    trail = { RowTrail.Chevron() }, onClick = { vm.start(r.exercises) }, divider = i > 0,
                )
            }
        }
    }
}

/** The workout under way, to go on with. */
@Composable
internal fun RunningCard(w: Lifts.Workout, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    HaloCard(modifier, onClick = onOpen, title = { HaloTitle(stringResource(R.string.halo_lifts_running)) }) {
        val sets = w.exercises.sumOf { it.lifts.size }
        val done = pluralStringResource(R.plurals.halo_lifts_sets, sets, sets)
        HaloNote(listOf(stringResource(R.string.halo_lifts_since, timeText(w.start)), done).joinToString())
        HaloButton(
            stringResource(R.string.halo_lifts_go_on), onOpen, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}

/** This week's workouts, sets and kg, and last week's to compare. */
@Composable
private fun WeekCard(vm: LiftsViewModel) {
    val log by vm.log.collectAsStateWithLifecycle()
    val today = vm.today()
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = Lifts.tally(log.orEmpty(), monday..today)
    val last = Lifts.tally(log.orEmpty(), monday.minusWeeks(1)..monday.minusDays(1))
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_lifts_week)) }) {
        HaloFigures(
            listOf(
                week.workouts.toString() to stringResource(R.string.halo_lifts_fig_workouts),
                week.sets.toString() to stringResource(R.string.halo_lifts_fig_sets),
                grouped(week.kg) to stringResource(R.string.halo_lifts_fig_moved),
            ),
        )
        if (last.workouts > 0) HaloNote(
            stringResource(
                R.string.halo_lifts_last_week, pluralStringResource(R.plurals.halo_lifts_workouts, last.workouts, last.workouts),
                pluralStringResource(R.plurals.halo_lifts_sets, last.sets, last.sets), grouped(last.kg),
            ),
        )
    }
}

@Composable
private fun WorkoutsGroup(vm: LiftsViewModel, onWorkout: (Long) -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    var all by rememberSaveable { mutableStateOf(false) }
    val done = log.orEmpty().filter { it.end != null }.asReversed()
    PageGroup(heading = stringResource(R.string.halo_lifts_history_group)) {
        (if (all) done else done.take(SHOWN)).forEachIndexed { i, w ->
            HaloRow(
                dayText(w.date, vm.today()), lead = RowLead.tile(AppIcons.Barbell, MetricColors.load),
                line = { RowLine(namesText(w.exercises)) }, trail = { RowTrail.Chevron() }, onClick = { onWorkout(w.start) },
                divider = i > 0,
            )
        }
        MoreRow(done.size, all) { all = !all }
    }
}

@Composable
private fun ExercisesGroup(vm: LiftsViewModel, onExercise: (String) -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val advice by vm.advice.collectAsStateWithLifecycle()
    var all by rememberSaveable { mutableStateOf(false) }
    val names = remember(log) { Lifts.names(log.orEmpty().filter { it.end != null }) }
    PageGroup(
        heading = stringResource(R.string.halo_lifts_exercises_group), footnote = stringResource(R.string.halo_lifts_exercises_note),
    ) {
        (if (all) names else names.take(SHOWN)).forEachIndexed { i, name ->
            val next = advice[name.lowercase()]
            HaloRow(
                name, line = next?.let { { RowLine(nextText(it)) } }, trail = { RowTrail.Chevron() }, onClick = { onExercise(name) },
                divider = i > 0,
            )
        }
        MoreRow(names.size, all) { all = !all }
    }
}

/** Opens a list past its first [SHOWN], or closes it again. */
@Composable
private fun MoreRow(count: Int, open: Boolean, onToggle: () -> Unit) {
    if (count > SHOWN) ActionRow(
        if (open) stringResource(R.string.halo_lifts_fewer) else stringResource(R.string.halo_lifts_all, count), onToggle,
    )
}

@Composable
private fun ImportGroup(vm: LiftsViewModel) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_SHOTS)) { uris ->
        if (uris.isNotEmpty()) vm.read(uris.map { u -> { shrink(resolver, u) } })
    }
    PageGroup(
        heading = stringResource(R.string.halo_lifts_import_group), footnote = stringResource(R.string.halo_lifts_import_note),
    ) {
        ActionRow(
            stringResource(R.string.halo_lifts_import),
            { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            icon = AppIcons.Image, busy = busy, enabled = !busy, divider = false,
        )
    }
}

/** What was read from screenshots, to check before it's kept. */
@Composable
private fun ReviewGroup(vm: LiftsViewModel) {
    val review by vm.review.collectAsStateWithLifecycle()
    val w = review ?: return
    Column {
        PageGroup(
            heading = stringResource(R.string.halo_lifts_review_group), footnote = stringResource(R.string.halo_lifts_review_note),
        ) {
            DayField(w.date, vm.today(), stringResource(R.string.halo_lifts_date), vm::setReviewDate)
            for (e in w.exercises) ItemRow(e.name, setsText(e.lifts))
        }
        Column(Modifier.padding(top = Space.S16)) { SaveButtons(vm::cancelReview, onSave = vm::saveReview) }
    }
}

private const val MAX_SHOTS = 8
private const val AGAIN_SHOWN = 3
private const val SHOWN = 5
