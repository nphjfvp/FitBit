@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Routines
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.CardFill
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloConfirmSheet
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloStepper
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLead
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.glow.RowTrail
import org.openstrap.app.ui.glow.StepperNumber
import org.openstrap.app.ui.glow.StepperSize
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors

/** The routines, each to open, and a new one to make. */
@Composable
internal fun RoutinesGroup(vm: LiftsViewModel, onRoutine: (Long) -> Unit) {
    val routines by vm.routines.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    if (naming) RoutineName(vm, { naming = false }) {
        naming = false
        onRoutine(vm.addRoutine(it))
    }
    PageGroup(heading = stringResource(R.string.halo_routine_group), footnote = stringResource(R.string.halo_routine_group_note)) {
        for (r in routines.orEmpty()) HaloRow(
            r.name, lead = RowLead.tile(AppIcons.Notebook, MetricColors.load), trail = { RowTrail.Chevron() },
            onClick = { onRoutine(r.id) },
            line = { RowLine(namesText(r.exercises).ifEmpty { stringResource(R.string.halo_routine_empty) }) },
            divider = r != routines?.first(),
        )
        ActionRow(
            stringResource(R.string.halo_routine_new), { naming = true }, icon = AppIcons.Plus, divider = !routines.isNullOrEmpty(),
        )
    }
}

/** What a routine is to be called; left empty it's numbered. */
@Composable
internal fun RoutineName(vm: LiftsViewModel, onDismiss: () -> Unit, onName: (String) -> Unit) {
    val routines by vm.routines.collectAsStateWithLifecycle()
    val numbered = stringResource(R.string.halo_routine_numbered, routines.orEmpty().size + 1)
    TextSheet(stringResource(R.string.halo_routine_new), "", stringResource(R.string.halo_routine_name_hint), onDismiss) {
        onName(it.ifEmpty { numbered })
    }
}

/** One routine: start it, and each exercise folding out to its sets, reps and rest. */
@Composable
internal fun LiftsRoutine(vm: LiftsViewModel, id: Long, contentPadding: PaddingValues, onBack: () -> Unit) {
    val routines by vm.routines.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var open by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val r = routines?.firstOrNull { it.id == id }
    HaloPageList(contentPadding, variant = PageVariant.Tab) {
        item { HaloPageHeader(r?.name ?: stringResource(R.string.halo_routine_group), onBack) }
        if (r == null) return@HaloPageList
        if (r.exercises.isEmpty()) item { HaloCard { HaloNote(stringResource(R.string.halo_routine_empty_note)) } }
        else item {
            HaloButton(
                stringResource(R.string.halo_routine_start), { vm.start(r.exercises) }, Modifier.fillMaxWidth(),
                HaloButtonVariant.Primary, HaloButtonSize.Main, enabled = active == null,
            )
        }
        items(r.exercises.size, key = { r.exercises[it].name.lowercase() }) { i ->
            val e = r.exercises[i]
            PlanCard(vm, r, i, open == e.name) { open = if (open == e.name) null else e.name }
        }
        item {
            HaloButton(
                stringResource(R.string.halo_lifts_add_exercise), { adding = true }, Modifier.fillMaxWidth(),
                if (r.exercises.isEmpty()) HaloButtonVariant.Primary else HaloButtonVariant.Secondary, icon = AppIcons.Plus,
            )
        }
        item {
            PageGroup(footnote = stringResource(R.string.halo_routine_note)) {
                ActionRow(stringResource(R.string.halo_routine_rename), { renaming = true }, icon = AppIcons.PencilEdit, divider = false)
                ActionRow(stringResource(R.string.halo_routine_delete), { deleting = true }, icon = AppIcons.Trash, destructive = true)
            }
        }
    }
    if (r == null) return
    if (adding) ExercisePicker(vm, { n -> r.exercises.any { it.name.equals(n, ignoreCase = true) } }, { adding = false }) {
        vm.planExercise(id, it)
        open = it
        adding = false
    }
    if (renaming) TextSheet(
        stringResource(R.string.halo_routine_rename), r.name, stringResource(R.string.halo_routine_name_hint), { renaming = false },
    ) { name ->
        if (name.isNotEmpty()) vm.editRoutine(id) { it.copy(name = name) }
        renaming = false
    }
    if (deleting) HaloConfirmSheet(
        stringResource(R.string.halo_routine_delete), stringResource(R.string.halo_routine_delete_text),
        stringResource(R.string.halo_med_delete),
        onConfirm = {
            deleting = false
            vm.editRoutine(id) { null }
            onBack()
        },
        { deleting = false }, stringResource(R.string.halo_cancel), destructive = true,
    )
}

/** An exercise of a routine: its plan on one line, or folded out to change it, move it up or take it out. */
@Composable
private fun PlanCard(vm: LiftsViewModel, r: Routines.Routine, index: Int, open: Boolean, onToggle: () -> Unit) {
    val usual by vm.rest.collectAsStateWithLifecycle()
    val e = r.exercises[index]
    val plan = Routines.plan(e, usual)
    val edit = { to: Lifts.Plan ->
        vm.editRoutine(r.id) { it.copy(exercises = it.exercises.map { x -> if (x.name == e.name) x.copy(plan = to) else x }) }
    }
    HaloCard(fill = CardFill.Rows) {
        HaloRow(
            e.name, titleLines = 2, line = { RowLine(planText(plan)) }, trail = { RowTrail.Down() }, onClick = onToggle, divider = false,
        )
        if (!open) return@HaloCard
        CountRow(stringResource(R.string.halo_lifts_fig_sets), plan.sets, SETS_MAX) { edit(plan.copy(sets = it)) }
        CountRow(stringResource(R.string.halo_lifts_reps), plan.reps, REPS_MAX) { edit(plan.copy(reps = it)) }
        RestRow(stringResource(R.string.halo_lifts_rest_title), plan.rest, { edit(plan.copy(rest = it)) })
        if (index > 0) ActionRow(
            stringResource(R.string.halo_routine_up), { vm.editRoutine(r.id) { Routines.up(it, e.name) } }, icon = AppIcons.ArrowUp,
        )
        ActionRow(
            stringResource(R.string.halo_lifts_remove_exercise),
            { vm.editRoutine(r.id) { it.copy(exercises = it.exercises.filterNot { x -> x.name == e.name }) } },
            icon = AppIcons.Trash, destructive = true,
        )
    }
}

/** A number from one to [most], a step at a time. */
@Composable
private fun CountRow(title: String, value: Int, most: Int, onChange: (Int) -> Unit) = HaloRow(
    title, divider = false,
    trail = {
        HaloStepper(
            stringResource(R.string.halo_lifts_less, title), stringResource(R.string.halo_lifts_more, title),
            { onChange(value - 1) }, { onChange(value + 1) }, size = StepperSize.Row, lessEnabled = value > 1, moreEnabled = value < most,
        ) { StepperNumber(value.toString(), null, size = StepperSize.Row) }
    },
)

/** A rest between minus and plus, [REST_STEP] seconds at a time, off below that. */
@Composable
internal fun RestRow(title: String, rest: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, line: String? = null) = HaloRow(
    title, modifier, line = line?.let { { RowLine(it) } }, divider = false,
    trail = {
        val name = stringResource(R.string.halo_lifts_rest_title)
        HaloStepper(
            stringResource(R.string.halo_lifts_less, name), stringResource(R.string.halo_lifts_more, name),
            { onChange((rest - REST_STEP).coerceAtLeast(0)) }, { onChange(rest + REST_STEP) },
            size = StepperSize.Row, lessEnabled = rest > 0, moreEnabled = rest < REST_MAX,
        ) {
            StepperNumber(
                if (rest == 0) stringResource(R.string.halo_lifts_rest_off) else stopwatch(rest.toLong()), null, size = StepperSize.Row,
            )
        }
    },
)

private const val REST_STEP = 15
private const val REST_MAX = 600
private const val SETS_MAX = 12
private const val REPS_MAX = 50
