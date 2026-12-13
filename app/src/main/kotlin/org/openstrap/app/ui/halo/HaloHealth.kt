package org.openstrap.app.ui.halo

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.halo.HealthCheck
import org.openstrap.app.halo.HealthCheck.Kind
import org.openstrap.app.halo.HealthCheck.Mark
import org.openstrap.app.halo.HealthCheck.Pattern
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt

/** The health check as the page shows it: the [report] (null with too few nights), the [marks] given, the newest [day]. */
data class HealthState(val report: HealthCheck.Report?, val marks: Map<Long, Mark>, val day: Long?)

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

@Composable
internal fun HealthGroup(state: HealthState?, onMark: (Long, Mark) -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_health_group), footnote = stringResource(R.string.halo_health_footnote)) {
        val report = state?.report
        if (report == null) {
            HaloNote(stringResource(if (state == null) R.string.halo_health_loading else R.string.halo_health_learning))
            return@PageGroup
        }
        NavRow(stringResource(report.pattern.title), stringResource(report.pattern.note), below = true, divider = false)
        for (s in report.signals) {
            NavRow(
                stringResource(s.kind.label),
                stringResource(R.string.halo_health_value, shown(s.kind, s.last), shown(s.kind, s.normal), shown(s.kind, s.week)),
                below = true,
            )
        }
        val day = state.day
        if (report.pattern != Pattern.Normal && day != null) {
            val given = state.marks[day]
            if (given != null) NavRow(stringResource(R.string.halo_mark_given, stringResource(given.label)))
            else Mark.entries.forEach { m -> ActionRow(stringResource(m.label), { onMark(day, m) }) }
        }
        if (state.marks.isNotEmpty()) {
            val n = state.marks.values.groupingBy { it }.eachCount()
            HaloNote(
                stringResource(
                    R.string.halo_mark_summary, n[Mark.Sick] ?: 0, n[Mark.Training] ?: 0, n[Mark.Other] ?: 0, n[Mark.Nothing] ?: 0,
                ),
            )
        }
    }
}
