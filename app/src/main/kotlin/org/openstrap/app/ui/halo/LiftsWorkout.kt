@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Routines
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.CardFill
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloConfirmSheet
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloProgress
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloSearchField
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.glow.RowTrail
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/** What is asked over a workout: an exercise to add, a set to change, what to take out, the note, a routine's name. */
private sealed interface Ask {
    data object Add : Ask
    data object Note : Ask
    data object Delete : Ask
    data object Routine : Ask
    data class Set(val exercise: String, val index: Int) : Ask
    data class Remove(val exercise: String) : Ask
}

/** One workout, under way or done: its figures, the rest, and each exercise folding out to its sets. */
@Composable
internal fun LiftsWorkout(
    vm: LiftsViewModel,
    start: Long,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onExercise: (String) -> Unit,
    onRoutine: (Long) -> Unit,
) {
    val log by vm.log.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<Ask?>(null) }
    // The exercise folded out: null until one is picked, then the one to do; empty for none.
    var picked by rememberSaveable(start) { mutableStateOf<String?>(null) }
    val w = log?.firstOrNull { it.start == start }
    if (w == null) {
        HaloPageList(contentPadding, variant = PageVariant.Tab) {
            item { HaloPageHeader(stringResource(R.string.halo_lifts_title), onBack) }
        }
        return
    }
    val running = w.end == null
    val open = picked ?: if (running) Routines.current(w)?.name else null
    ask?.let { a -> AskSheet(vm, w, a, { ask = null }, onAdd = { picked = it }, onDelete = onBack, onRoutine) }
    HaloPageList(contentPadding, variant = PageVariant.Tab) {
        item {
            HaloPageHeader(
                if (running) stringResource(R.string.halo_lifts_running) else dayText(w.date, vm.today()), onBack,
                subtitle = if (running) stringResource(R.string.halo_lifts_since, timeText(w.start)) else null,
            )
        }
        item { FiguresCard(vm, w) }
        if (running) item { RestCard(vm, w) }
        items(w.exercises.size, key = { w.exercises[it].name.lowercase() }) { i ->
            val e = w.exercises[i]
            ExerciseCard(
                vm, w, i, open = e.name.equals(open, ignoreCase = true),
                onToggle = { picked = if (e.name.equals(open, ignoreCase = true)) "" else e.name },
                // Its last planned set done, the next exercise folds out.
                onDone = { picked = null }, onExercise = { onExercise(e.name) }, onAsk = { ask = it },
            )
        }
        item {
            HaloButton(
                stringResource(R.string.halo_lifts_add_exercise), { ask = Ask.Add }, Modifier.fillMaxWidth(),
                if (w.exercises.isEmpty()) HaloButtonVariant.Primary else HaloButtonVariant.Secondary, icon = AppIcons.Plus,
            )
        }
        item {
            HaloCard(fill = CardFill.Rows) {
                NavRow(
                    stringResource(R.string.halo_lifts_note), w.note.ifEmpty { stringResource(R.string.halo_lifts_note_hint) },
                    onClick = { ask = Ask.Note }, below = true, divider = false,
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.S8)) {
                if (running && w.exercises.any { it.lifts.isNotEmpty() }) HaloButton(
                    stringResource(R.string.halo_lifts_finish), { vm.finish(start) }, Modifier.fillMaxWidth(),
                    HaloButtonVariant.Primary, HaloButtonSize.Main,
                )
                if (!running && active == null) HaloButton(
                    stringResource(R.string.halo_lifts_repeat), { vm.start(w.exercises) }, Modifier.fillMaxWidth(),
                    icon = AppIcons.ArrowCounterClockwise,
                )
                if (!running) HaloButton(
                    stringResource(R.string.halo_routine_save), { ask = Ask.Routine }, Modifier.fillMaxWidth(), icon = AppIcons.Notebook,
                )
                HaloButton(
                    stringResource(R.string.halo_lifts_delete_workout), { ask = Ask.Delete }, Modifier.fillMaxWidth(),
                    HaloButtonVariant.Destructive,
                )
            }
        }
    }
}

/** How long, how many sets and how much, and the heart rate once it's done. */
@Composable
private fun FiguresCard(vm: LiftsViewModel, w: Lifts.Workout) {
    val now by vm.now.collectAsStateWithLifecycle()
    val pulse by produceState<Pulse?>(null, w.start, w.end) { value = vm.pulse(w) }
    val seconds = (w.end ?: now) - w.start
    val done = Lifts.tally(listOf(w), w.date..w.date)
    HaloCard {
        HaloFigures(
            listOf(
                // An import only knows its day.
                (if (seconds > 0) (seconds / MINUTE_S).toString() else null) to stringResource(R.string.halo_lifts_fig_minutes),
                done.sets.toString() to stringResource(R.string.halo_lifts_fig_sets),
                grouped(done.kg) to stringResource(R.string.halo_lifts_fig_moved),
            ),
            units = listOf(stringResource(R.string.halo_lifts_minutes), null, null),
        )
        val sets = w.exercises.flatMap(Lifts::working)
        val known = sets.mapNotNull(Lifts::effective)
        if (sets.isNotEmpty()) HaloNote(
            when {
                known.isEmpty() -> stringResource(R.string.halo_lifts_effective_none)
                known.size < sets.size -> stringResource(R.string.halo_lifts_effective_part, known.sum(), known.size, sets.size)
                else -> stringResource(R.string.halo_lifts_effective_all, known.sum())
            },
        )
        pulse?.let { HaloNote(stringResource(R.string.halo_lifts_pulse, it.mean, it.top), icon = AppIcons.Heart) }
    }
}

/** The rest since the last set, counting down to the strap's buzz, what comes after it, and how long it is. */
@Composable
private fun RestCard(vm: LiftsViewModel, w: Lifts.Workout) {
    val now by vm.now.collectAsStateWithLifecycle()
    val usual by vm.rest.collectAsStateWithLifecycle()
    val trained = Routines.last(w)
    val rest = Routines.rest(trained, usual)
    val last = w.exercises.flatMap { it.lifts }.maxOfOrNull { it.at } ?: 0
    val left = last + rest - now
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_lifts_rest_title)) }) {
        when {
            last <= 0 -> HaloNote(stringResource(R.string.halo_lifts_rest_wait))
            rest > 0 && left > 0 -> {
                Text(stopwatch(left), color = Color.White, style = GlowType.figureLarge)
                HaloProgress(left.toFloat() / rest)
            }
            else -> HaloNote(stringResource(R.string.halo_lifts_rest_since, stopwatch(now - last)))
        }
        Routines.current(w)?.let { e ->
            val done = Lifts.working(e).size
            if (e.plan != null) HaloNote(
                if (done < e.plan.sets) stringResource(R.string.halo_routine_next, e.name, done + 1, e.plan.sets)
                else stringResource(R.string.halo_routine_done),
            )
        }
        RestRow(
            stringResource(R.string.halo_lifts_rest_every), rest, vm::setRest,
            line = trained?.takeIf { it.plan != null }?.let { stringResource(R.string.halo_routine_rest_here, it.name) },
        )
    }
}

/** An exercise: its sets on one line, or folded out each set, last time's, today's goal and the next set to log. */
@Composable
private fun ExerciseCard(
    vm: LiftsViewModel,
    w: Lifts.Workout,
    index: Int,
    open: Boolean,
    onToggle: () -> Unit,
    onDone: () -> Unit,
    onExercise: () -> Unit,
    onAsk: (Ask) -> Unit,
) {
    val log by vm.log.collectAsStateWithLifecycle()
    val advice by vm.advice.collectAsStateWithLifecycle()
    val e = w.exercises[index]
    val running = w.end == null
    val next = advice[e.name.lowercase()].takeIf { running }
    val records = remember(log, w) { Lifts.records(log.orEmpty(), w) }
    val best = records.filterKeys { it.first == index }.values.flatten().toSet()
    HaloCard(fill = CardFill.Rows) {
        val plan = e.plan.takeIf { running }
        val sum = when {
            e.lifts.isNotEmpty() -> setsText(e.lifts)
            next != null -> stringResource(R.string.halo_lifts_today, bloodNumber(next.kg), next.reps)
            else -> stringResource(R.string.halo_lifts_no_sets)
        }
        HaloRow(
            e.name, titleLines = 2, trail = { RowTrail.Down() }, onClick = onToggle, divider = false,
            line = {
                Column {
                    if (plan != null) RowLine(planText(plan))
                    if (!open || e.lifts.isEmpty()) RowLine(sum)
                    if (!open && best.isNotEmpty()) RowLine(recordsText(best), MetricColors.calories)
                }
            },
        )
        if (!open) return@HaloCard
        val before = remember(log, w.start, e.name) { Lifts.lastTime(log.orEmpty(), e.name, w) }
        val then = before?.exercises.orEmpty().filter { it.name.equals(e.name, ignoreCase = true) }.flatMap { it.lifts }
        val notes = listOfNotNull(
            before?.let { stringResource(R.string.halo_lifts_last_time, dayText(it.date, vm.today()), setsText(then)) },
            next?.let { stringResource(R.string.halo_lifts_goal_why, bloodNumber(it.kg), it.reps, whyText(it.why)) },
        )
        if (notes.isNotEmpty()) NoteInRows(notes.joinToString("\n"))
        SetRows(e, { records[index to it] }) { onAsk(Ask.Set(e.name, it)) }
        SetEntry(e.lifts.size, running, { SetDraft.next(e.lifts, next, plan) }) {
            vm.addSet(w.start, e.name, it)
            if (plan != null && !Routines.open(e.copy(lifts = e.lifts + it))) onDone()
        }
        ActionRow(stringResource(R.string.halo_lifts_history), onExercise, icon = AppIcons.ChartBar)
        ActionRow(
            stringResource(R.string.halo_lifts_remove_exercise),
            { if (e.lifts.isEmpty()) vm.removeExercise(w.start, e.name) else onAsk(Ask.Remove(e.name)) },
            icon = AppIcons.Trash, destructive = true,
        )
    }
}

/** Each set of [e]: its [record]s, how much of it was effective and the rest before it. A tap changes it. */
@Composable
private fun SetRows(e: Lifts.Exercise, record: (Int) -> Set<Lifts.Record>?, onSet: (Int) -> Unit) {
    e.lifts.forEachIndexed { j, l ->
        val rest = e.lifts.getOrNull(j - 1)?.at?.takeIf { it > 0 && l.at > it }?.let { stopwatch(l.at - it) }
        val best = record(j)
        val facts = listOfNotNull(effectiveText(l), rest?.let { stringResource(R.string.halo_lifts_paused, it) })
        HaloRow(
            setText(l), lead = setLead(setMark(e.lifts, j)), trail = { RowTrail.Chevron() },
            line = if (facts.isEmpty() && best == null) null else {
                {
                    Column {
                        if (best != null) RowLine(recordsText(best), MetricColors.calories)
                        if (facts.isNotEmpty()) RowLine(facts.joinToString())
                    }
                }
            },
            onClick = { onSet(j) }, clickLabel = stringResource(R.string.halo_lifts_set_edit),
        )
    }
}

/** The next set, filled in anew after each one. In a workout that's done it's folded away behind a row. */
@Composable
private fun SetEntry(count: Int, running: Boolean, next: () -> SetDraft, onAdd: (Lifts.Lift) -> Unit) {
    var shown by rememberSaveable { mutableStateOf(running) }
    if (!shown) {
        ActionRow(stringResource(R.string.halo_lifts_add_later), { shown = true }, icon = AppIcons.Plus)
        return
    }
    val draft = rememberSaveable(count, saver = SetDraft.Saver) { next() }
    val lift = draft.lift()
    SetFields(draft)
    Column(Modifier.inRows()) {
        HaloButton(
            stringResource(R.string.halo_lifts_add_set), { lift?.let(onAdd) }, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
            enabled = lift != null,
        )
    }
}

@Composable
private fun AskSheet(
    vm: LiftsViewModel,
    w: Lifts.Workout,
    ask: Ask,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onDelete: () -> Unit,
    onRoutine: (Long) -> Unit,
) {
    when (ask) {
        Ask.Add -> ExercisePicker(vm, { n -> w.exercises.any { it.name.equals(n, ignoreCase = true) } }, onDismiss) { name ->
            vm.addExercise(w.start, name)
            onAdd(name)
            onDismiss()
        }
        Ask.Note -> TextSheet(
            stringResource(R.string.halo_lifts_note), w.note, stringResource(R.string.halo_lifts_note_hint), onDismiss,
        ) {
            vm.setNote(w.start, it)
            onDismiss()
        }
        Ask.Routine -> RoutineName(vm, onDismiss) {
            onDismiss()
            onRoutine(vm.addRoutine(it, w))
        }
        Ask.Delete -> HaloConfirmSheet(
            stringResource(R.string.halo_lifts_delete_workout),
            stringResource(R.string.halo_lifts_delete_text, dayText(w.date, vm.today())),
            stringResource(R.string.halo_med_delete),
            onConfirm = {
                vm.removeWorkout(w.start)
                onDismiss()
                onDelete()
            },
            onDismiss, stringResource(R.string.halo_cancel), destructive = true,
        )
        is Ask.Remove -> HaloConfirmSheet(
            stringResource(R.string.halo_lifts_remove_exercise), stringResource(R.string.halo_lifts_remove_text),
            stringResource(R.string.halo_blood_drop),
            onConfirm = {
                vm.removeExercise(w.start, ask.exercise)
                onDismiss()
            },
            onDismiss, stringResource(R.string.halo_cancel), destructive = true,
        )
        is Ask.Set -> w.exercises.firstOrNull { it.name == ask.exercise }?.lifts?.getOrNull(ask.index)?.let { set ->
            SetSheet(set, onDismiss) { to ->
                vm.changeSet(w.start, ask.exercise, ask.index, to)
                onDismiss()
            }
        }
    }
}

/** The exercises done before, then the usual ones, but none that is [here], found by typing; a new one is added by its name. */
@Composable
internal fun ExercisePicker(vm: LiftsViewModel, here: (String) -> Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val usual = stringResource(R.string.halo_exercises).split(", ")
    var query by rememberSaveable { mutableStateOf("") }
    val typed = query.trim()
    val all = (Lifts.names(log.orEmpty()) + usual).distinctBy { it.lowercase() }
    val hits = all.filter { !here(it) && it.contains(typed, ignoreCase = true) }
    HaloSheet(onDismiss, stringResource(R.string.halo_lifts_add_exercise)) {
        HaloSearchField(query, stringResource(R.string.halo_lifts_search), { query = it })
        PageGroup {
            for (name in hits.take(HITS_SHOWN)) ActionRow(name, { onPick(name) }, divider = name != hits.first())
            if (typed.isNotEmpty() && all.none { it.equals(typed, ignoreCase = true) }) ActionRow(
                stringResource(R.string.halo_lifts_create, typed), { onPick(typed) }, icon = AppIcons.Plus, divider = hits.isNotEmpty(),
            )
        }
    }
}

private const val HITS_SHOWN = 12
