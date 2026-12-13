// One page of small groups and their text, kept together.
@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding", "TooManyFunctions")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.LineDots
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.PlainLine
import org.openstrap.app.ui.theme.Space
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The gym log: a workout under way set by set, imports from screenshots, each exercise's progress and the workouts. */
@Composable
internal fun LiftsScreen(vm: LiftsViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val active by vm.active.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_SHOTS)) { uris ->
        if (uris.isNotEmpty()) vm.read(uris.map { u -> { shrink(resolver, u) } })
    }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_lifts_title), onBack) }
        problem?.let { item { HaloBanner(BannerKind.Warn, stringResource(it)) } }
        error?.let { e ->
            item {
                HaloBanner(
                    BannerKind.Warn,
                    if (e == Coach.SETUP) stringResource(R.string.halo_coach_error_setup) else stringResource(R.string.halo_coach_error, e),
                )
            }
        }
        val w = active
        when {
            review != null -> item { ReviewGroup(vm) }
            w != null -> {
                item { ActiveGroup(vm) }
                items(w.exercises.size) { i -> ExerciseGroup(vm, i) }
                item { AddExerciseGroup(vm) }
            }
            else -> item {
                PageGroup(footnote = stringResource(R.string.halo_lifts_import_note)) {
                    ActionRow(stringResource(R.string.halo_lifts_start), vm::start, divider = false)
                    ActionRow(
                        stringResource(R.string.halo_lifts_import),
                        { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        busy = busy, enabled = !busy,
                    )
                }
            }
        }
        item { ExercisesGroup(vm) }
        item { HistoryGroup(vm) }
    }
}

@Composable
private fun ActiveGroup(vm: LiftsViewModel) {
    val active by vm.active.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val w = active ?: return
    val last = w.exercises.flatMap { it.lifts }.maxOfOrNull { it.at }
    PageGroup {
        NavRow(
            stringResource(R.string.halo_lifts_active, clock(w.start)),
            last?.let { stringResource(R.string.halo_lifts_rest, minutes(now - it)) }, divider = false,
        )
        ActionRow(stringResource(R.string.halo_lifts_finish), vm::finish)
    }
}

@Composable
private fun ExerciseGroup(vm: LiftsViewModel, index: Int) {
    val active by vm.active.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val advice by vm.advice.collectAsStateWithLifecycle()
    val w = active ?: return
    val e = w.exercises.getOrNull(index) ?: return
    val records = remember(log, w) { Lifts.records(log, w) }
    val next = advice[e.name.lowercase()]
    PageGroup(
        Modifier.padding(top = Space.S8), heading = e.name,
        footnote = next?.let { adviceText(it) } ?: stringResource(R.string.halo_lifts_first),
    ) {
        e.lifts.forEachIndexed { j, l ->
            val rest = e.lifts.getOrNull(j - 1)?.at?.takeIf { it > 0 && l.at > 0 }?.let { minutes(l.at - it) }
            ItemRow(
                setLabel(e.lifts, j), setText(l, rest, records[index to j]),
                action = stringResource(R.string.halo_med_delete), onAction = { vm.removeSet(index, j) }, divider = j > 0,
            )
        }
        SetEntry(e.lifts.lastOrNull(), next, e.lifts.size) { kind, kg, reps -> vm.addSet(index, kind, kg, reps) }
        ActionRow(stringResource(R.string.halo_lifts_remove_exercise), { vm.removeExercise(index) }, destructive = true)
    }
}

/** The next set: its kind, weight and reps, filled in from the last set or else the advice. */
@Composable
private fun SetEntry(last: Lifts.Lift?, next: Lifts.Advice?, count: Int, onAdd: (Kind, Double, Int) -> Unit) {
    var kind by rememberSaveable(count) { mutableStateOf(Kind.Normal) }
    var kg by rememberSaveable(count) { mutableStateOf((last?.kg ?: next?.kg)?.let(::bloodNumber).orEmpty()) }
    var reps by rememberSaveable(count) { mutableStateOf((last?.reps ?: next?.reps)?.toString().orEmpty()) }
    val kgValue = kg.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }
    val repsValue = reps.toIntOrNull()?.takeIf { it > 0 }
    Column(Modifier.padding(vertical = Space.S8), verticalArrangement = Arrangement.spacedBy(Space.S8)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (k in Kind.entries) {
                HaloChip(kindText(k), { kind = k }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main, selected = kind == k)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            PageField(
                kg, { kg = it }, stringResource(R.string.halo_lifts_kg), Modifier.weight(1f), unit = KG,
                error = kg.isNotEmpty() && kgValue == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            PageField(
                reps, { reps = it }, stringResource(R.string.halo_lifts_reps), Modifier.weight(1f),
                error = reps.isNotEmpty() && repsValue == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        ActionRow(
            stringResource(R.string.halo_lifts_add_set),
            { if (kgValue != null && repsValue != null) onAdd(kind, kgValue, repsValue) },
            enabled = kgValue != null && repsValue != null,
        )
    }
}

@Composable
private fun AddExerciseGroup(vm: LiftsViewModel) {
    val log by vm.log.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    val done = active?.exercises.orEmpty().map { it.name.lowercase() }.toSet()
    val known = Lifts.names(log).filter { it.lowercase() !in done }.take(KNOWN_SHOWN)
    PageGroup(Modifier.padding(top = Space.S8), heading = stringResource(R.string.halo_lifts_add_exercise)) {
        for (n in known) ActionRow(n, { vm.addExercise(n) }, divider = n != known.first())
        PageField(
            name, { name = it }, label = null, placeholder = stringResource(R.string.halo_lifts_exercise_name),
            modifier = Modifier.padding(vertical = Space.S8),
        )
        ActionRow(
            stringResource(R.string.halo_lifts_add_exercise),
            {
                vm.addExercise(name)
                name = ""
            },
            enabled = name.isNotBlank(),
        )
    }
}

@Composable
private fun ExercisesGroup(vm: LiftsViewModel) {
    val log by vm.log.collectAsStateWithLifecycle()
    val advice by vm.advice.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val names = Lifts.names(log.filter { it.end != null })
    if (names.isEmpty()) return
    PageGroup(
        Modifier.padding(top = Space.S8),
        heading = stringResource(R.string.halo_lifts_exercises_group), footnote = stringResource(R.string.halo_lifts_exercises_note),
    ) {
        names.forEachIndexed { i, name ->
            val key = name.lowercase()
            val next = advice[key]
            NavRow(
                name, next?.let { stringResource(R.string.halo_lifts_set, bloodNumber(it.kg), it.reps) },
                onClick = { open = key.takeIf { it != open } }, divider = i > 0, selected = open == key,
            )
            if (open == key) ExerciseDetail(vm, name, next)
        }
    }
}

@Composable
private fun ExerciseDetail(vm: LiftsViewModel, name: String, next: Lifts.Advice?) {
    val log by vm.log.collectAsStateWithLifecycle()
    val points = remember(log, name) { Lifts.progress(log, name) }
    Column {
        if (points.size > 1) {
            // shortcut: workouts are spaced evenly, not by date; draw them on a time axis once there are many.
            val line = points.map { it.oneRm.toFloat() }
            PlainLine(line, Color.White, CHART_HEIGHT.dp, Modifier.padding(vertical = Space.S8), dots = LineDots.Ends)
        }
        points.maxByOrNull { it.oneRm }?.let { best ->
            HaloNote(stringResource(R.string.halo_lifts_best, bloodNumber(best.oneRm), bloodNumber(points.maxOf { it.topKg })))
        }
        next?.let { HaloNote(adviceText(it)) }
        val recent = log.asReversed().filter { w -> w.exercises.any { it.name.equals(name, ignoreCase = true) } }.take(RECENT_SHOWN)
        for (w in recent) {
            val sets = w.exercises.filter { it.name.equals(name, ignoreCase = true) }.flatMap { it.lifts }
            ItemRow(w.date.format(DAY), setsText(sets))
        }
    }
}

@Composable
private fun HistoryGroup(vm: LiftsViewModel) {
    val log by vm.log.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val done = log.filter { it.end != null }.asReversed().take(HISTORY_SHOWN)
    PageGroup(Modifier.padding(top = Space.S8), heading = stringResource(R.string.halo_lifts_history_group)) {
        if (done.isEmpty()) HaloNote(stringResource(R.string.halo_lifts_none))
        done.forEachIndexed { i, w ->
            val volume = w.exercises.flatMap { it.lifts }.filter { it.kind != Kind.Warmup }.sumOf { it.kg * it.reps }
            val moved = grouped(volume)
            NavRow(
                w.date.format(DAY), stringResource(R.string.halo_lifts_workout, w.exercises.size, moved),
                onClick = { open = w.start.takeIf { it != open } }, divider = i > 0, selected = open == w.start,
            )
            if (open == w.start) {
                for (e in w.exercises) ItemRow(e.name, setsText(e.lifts))
                ActionRow(stringResource(R.string.halo_lifts_delete_workout), { vm.removeWorkout(w.start) }, destructive = true)
            }
        }
    }
}

@Composable
private fun ReviewGroup(vm: LiftsViewModel) {
    val review by vm.review.collectAsStateWithLifecycle()
    val w = review ?: return
    var date by rememberSaveable { mutableStateOf(w.date.format(DAY)) }
    val parsed = runCatching { LocalDate.parse(date.trim(), DAY) }.getOrNull()
    Column {
        PageGroup(
            heading = stringResource(R.string.halo_lifts_review_group), footnote = stringResource(R.string.halo_lifts_review_note),
        ) {
            PageField(
                date, { text ->
                    date = text
                    runCatching { LocalDate.parse(text.trim(), DAY) }.getOrNull()?.let(vm::setReviewDate)
                },
                label = stringResource(R.string.halo_lifts_date), error = parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.padding(vertical = Space.S8),
            )
            for (e in w.exercises) ItemRow(e.name, setsText(e.lifts))
        }
        ButtonPair(
            stringResource(R.string.you_action_cancel), vm::cancelReview, stringResource(R.string.you_action_save), vm::saveReview,
            modifier = Modifier.padding(top = Space.S8),
        )
    }
}

@Composable
@ReadOnlyComposable
private fun adviceText(a: Lifts.Advice): String {
    val res = when (a.why) {
        Lifts.Why.TopReps -> R.string.halo_lifts_up
        Lifts.Why.InRange -> R.string.halo_lifts_reps_more
        Lifts.Why.Tired -> R.string.halo_lifts_tired
        Lifts.Why.OffDay -> R.string.halo_lifts_off_day
        Lifts.Why.Failed -> R.string.halo_lifts_down
    }
    return stringResource(res, bloodNumber(a.kg), a.reps)
}

private fun kindText(k: Kind) = Strings.app.get(
    when (k) {
        Kind.Warmup -> R.string.halo_lifts_kind_warmup
        Kind.Normal -> R.string.halo_lifts_kind_normal
        Kind.Failure -> R.string.halo_lifts_kind_failure
    },
)

/** W for a warm-up, F for a set to failure, else the set's number among the working sets, as Heavy shows them. */
private fun setLabel(lifts: List<Lifts.Lift>, j: Int): String =
    if (lifts[j].kind == Kind.Normal) lifts.take(j + 1).count { it.kind != Kind.Warmup }.toString() else kindText(lifts[j].kind)

private fun setText(l: Lifts.Lift, rest: String?, records: Set<Lifts.Record>?): String {
    val set = if (rest != null) Strings.app.format(R.string.halo_lifts_set_rest, bloodNumber(l.kg), l.reps, rest)
    else Strings.app.format(R.string.halo_lifts_set, bloodNumber(l.kg), l.reps)
    if (records.isNullOrEmpty()) return set
    val names = records.sortedBy { it.ordinal }.map {
        Strings.app.get(
            when (it) {
                Lifts.Record.Volume -> R.string.halo_lifts_record_volume
                Lifts.Record.OneRm -> R.string.halo_lifts_record_one_rm
                Lifts.Record.Weight -> R.string.halo_lifts_record_weight
            },
        )
    }
    return Strings.app.format(R.string.halo_lifts_records, set, names.joinToString())
}

/** Sets on one line, as W 69×10, 109×15, F 60×13. */
private fun setsText(lifts: List<Lifts.Lift>): String = lifts.joinToString { l ->
    val mark = if (l.kind == Kind.Normal) "" else kindText(l.kind) + " "
    "$mark${bloodNumber(l.kg)}×${l.reps}"
}

/** Whole kg with the phone's thousands separator. */
private fun grouped(kg: Double) = String.format(Locale.getDefault(), "%,d", kg.toLong())

private fun clock(at: Long) = TimeOfDay.format(Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalTime())

private fun minutes(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", s / MINUTE_S, s % MINUTE_S)
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M.uuuu")
private const val KG = "kg"
private const val MAX_SHOTS = 8
private const val KNOWN_SHOWN = 6
private const val RECENT_SHOWN = 5
private const val HISTORY_SHOWN = 30
private const val CHART_HEIGHT = 72
private const val MINUTE_S = 60
