// The keyed effect reads the nights anew each time the page opens.
@file:Suppress("UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.HealthCheck
import org.openstrap.app.halo.HealthCheck.Kind
import org.openstrap.app.halo.HealthCheck.Mark
import org.openstrap.app.halo.HealthCheck.Pattern
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLine
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt

private val Pattern.title get() = when (this) {
    Pattern.Normal -> R.string.halo_health_normal
    Pattern.Infection -> R.string.halo_health_infection
    Pattern.Overload -> R.string.halo_health_overload
    Pattern.Both -> R.string.halo_health_both
    Pattern.Unclear -> R.string.halo_health_unclear
}

private val Pattern.note get() = when (this) {
    Pattern.Normal -> R.string.halo_health_normal_note
    Pattern.Infection -> R.string.halo_health_infection_note
    Pattern.Overload -> R.string.halo_health_overload_note
    Pattern.Both -> R.string.halo_health_both_note
    Pattern.Unclear -> R.string.halo_health_unclear_note
}

private val Mark.label get() = when (this) {
    Mark.Sick -> R.string.halo_mark_sick
    Mark.Training -> R.string.halo_mark_training
    Mark.Other -> R.string.halo_mark_other
    Mark.Nothing -> R.string.halo_mark_nothing
}

private val Kind.label get() = when (this) {
    Kind.RestingHr -> R.string.halo_health_rhr
    Kind.Temperature -> R.string.halo_health_temp
    Kind.Breathing -> R.string.halo_health_breath
    Kind.Hrv -> R.string.halo_health_hrv
    Kind.Spo2 -> R.string.halo_health_spo2
}

/** A value of [kind] in its unit: HRV back from ln(RMSSD) to ms. */
@Composable
@ReadOnlyComposable
private fun shown(kind: Kind, v: Float?): String {
    if (v == null) return stringResource(R.string.halo_health_none)
    return when (kind) {
        Kind.RestingHr -> stringResource(R.string.halo_unit_bpm, v.roundToInt())
        Kind.Temperature -> stringResource(R.string.halo_unit_c, String.format(Locale.GERMANY, "%.1f", v))
        Kind.Breathing -> stringResource(R.string.halo_unit_breath, String.format(Locale.GERMANY, "%.1f", v))
        Kind.Hrv -> stringResource(R.string.halo_unit_ms, exp(v).roundToInt())
        Kind.Spo2 -> stringResource(R.string.halo_unit_pct, v.roundToInt())
    }
}

/** The health check: what the nights look like against your own normal, value by value, and what it turned out to be. */
@Composable
internal fun HealthScreen(vm: HaloViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    LaunchedEffect(vm) { vm.refreshHealth() }
    val state by vm.health.collectAsStateWithLifecycle()
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_health_group), onBack) }
        item {
            HaloCard(title = { HaloTitle(healthTitle(state)) }) {
                if (state != null) HaloNote(stringResource(state?.report?.pattern?.note ?: R.string.halo_health_learning_note))
            }
        }
        val s = state
        val report = s?.report ?: return@HaloPageList
        item { SignalsGroup(report) }
        if (report.pattern != Pattern.Normal || s.marks.isNotEmpty()) item { MarksGroup(s, report, vm::markHealth) }
    }
}

/** The check's outcome in a line, for its page and its row in the journal. */
@Composable
@ReadOnlyComposable
internal fun healthTitle(state: HealthState?): String = stringResource(
    when {
        state == null -> R.string.halo_health_loading
        state.report == null -> R.string.halo_health_learning
        else -> state.report.pattern.title
    },
)

@Composable
private fun SignalsGroup(report: HealthCheck.Report) {
    PageGroup(heading = stringResource(R.string.halo_health_signals), footnote = stringResource(R.string.halo_health_footnote)) {
        report.signals.forEachIndexed { i, s ->
            HaloRow(
                stringResource(s.kind.label), value = shown(s.kind, s.last),
                line = { RowLine(stringResource(R.string.halo_health_value, shown(s.kind, s.normal), shown(s.kind, s.week))) },
                divider = i > 0,
            )
        }
    }
}

/** What it was: asked for as long as the newest night stands out, with the tally of the answers so far. */
@Composable
private fun MarksGroup(state: HealthState, report: HealthCheck.Report, onMark: (Long, Mark) -> Unit) {
    val n = state.marks.values.groupingBy { it }.eachCount()
    PageGroup(
        heading = stringResource(R.string.halo_health_marks),
        footnote = if (state.marks.isEmpty()) null else stringResource(
            R.string.halo_mark_summary, n[Mark.Sick] ?: 0, n[Mark.Training] ?: 0, n[Mark.Other] ?: 0, n[Mark.Nothing] ?: 0,
        ),
    ) {
        val day = state.day
        val given = state.marks[day]
        when {
            given != null -> NoteInRows(stringResource(R.string.halo_mark_given, stringResource(given.label)))
            report.pattern != Pattern.Normal && day != null ->
                Mark.entries.forEachIndexed { i, m -> ActionRow(stringResource(m.label), { onMark(day, m) }, divider = i > 0) }
            else -> NoteInRows(stringResource(R.string.halo_mark_none))
        }
    }
}
