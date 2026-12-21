@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloIconButton
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.LineDots
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.PlainLine
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors

/** One exercise: its best, how its estimated max went, the next goal and every time it was done. */
@Composable
internal fun LiftsExercise(
    vm: LiftsViewModel,
    name: String,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
) {
    val log by vm.log.collectAsStateWithLifecycle()
    val advice by vm.advice.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf(false) }
    val points = remember(log, name) { Lifts.progress(log.orEmpty(), name) }
    val next = advice[name.lowercase()]
    if (renaming) TextSheet(
        stringResource(R.string.halo_lifts_rename), name, null, { renaming = false }, stringResource(R.string.halo_lifts_rename_note),
    ) { to ->
        renaming = false
        if (to.isNotEmpty() && to != name) {
            vm.rename(name, to)
            onRename(to)
        }
    }
    HaloPageList(contentPadding, variant = PageVariant.Tab) {
        item {
            HaloPageHeader(name, onBack) {
                HaloIconButton(AppIcons.PencilEdit, stringResource(R.string.halo_lifts_rename), { renaming = true })
            }
        }
        if (points.isEmpty()) {
            item { HaloCard { HaloNote(stringResource(R.string.halo_lifts_no_sets)) } }
            return@HaloPageList
        }
        item {
            HaloCard {
                HaloFigures(
                    listOf(
                        bloodNumber(points.maxOf { it.oneRm }.toInt().toDouble()) to stringResource(R.string.halo_lifts_fig_max),
                        bloodNumber(points.maxOf { it.topKg }) to stringResource(R.string.halo_lifts_fig_heaviest),
                        points.size.toString() to stringResource(R.string.halo_lifts_fig_workouts),
                    ),
                    units = listOf(KG, KG, null),
                )
            }
        }
        if (points.size > 1) item {
            HaloCard(title = { HaloTitle(stringResource(R.string.halo_lifts_chart)) }) {
                // shortcut: workouts are spaced evenly, not by date; draw them on a time axis once there are many.
                PlainLine(points.map { it.oneRm.toFloat() }, MetricColors.load, CHART_HEIGHT.dp, dots = LineDots.Ends)
                HaloNote(stringResource(R.string.halo_lifts_chart_note))
            }
        }
        if (next != null) item {
            HaloCard(title = { HaloTitle(stringResource(R.string.halo_lifts_goal)) }) {
                Text(
                    stringResource(R.string.halo_lifts_set, bloodNumber(next.kg), next.reps), color = Color.White, style = GlowType.figure,
                )
                HaloNote(whyText(next.why))
            }
        }
        item { TimesGroup(vm, name) }
    }
}

/** Every workout with this exercise, newest first, with its sets. */
@Composable
private fun TimesGroup(vm: LiftsViewModel, name: String) {
    val log by vm.log.collectAsStateWithLifecycle()
    val times = log.orEmpty().asReversed().mapNotNull { w ->
        w.exercises.firstOrNull { it.name.equals(name, ignoreCase = true) && it.lifts.isNotEmpty() }?.let { w.date to it }
    }
    PageGroup(heading = stringResource(R.string.halo_lifts_history_group)) {
        times.forEachIndexed { i, (date, e) ->
            HaloRow(dayText(date, vm.today()), line = { RowLine(setsText(e.lifts)) }, divider = i > 0)
        }
    }
}

private const val CHART_HEIGHT = 120
