@file:Suppress("TooManyFunctions") // One small function a kind of value.

package org.openstrap.app.ui.halo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/* The gym log's values as text. */

/** Why the next weight is what it is. */
@Composable
@ReadOnlyComposable
internal fun whyText(why: Lifts.Why): String = stringResource(
    when (why) {
        Lifts.Why.TopReps -> R.string.halo_lifts_up
        Lifts.Why.InRange -> R.string.halo_lifts_reps_more
        Lifts.Why.Tired -> R.string.halo_lifts_tired
        Lifts.Why.OffDay -> R.string.halo_lifts_off_day
        Lifts.Why.Failed -> R.string.halo_lifts_down
    },
)

internal fun nextText(a: Lifts.Advice): String = Strings.app.format(R.string.halo_lifts_next, bloodNumber(a.kg), a.reps)

internal fun kindText(k: Kind): String = Strings.app.get(
    when (k) {
        Kind.Warmup -> R.string.halo_lifts_kind_warmup
        Kind.Normal -> R.string.halo_lifts_kind_normal
        Kind.Failure -> R.string.halo_lifts_kind_failure
    },
)

/** W for a warm-up, F for a set to failure, else the set's number among the working sets, as Heavy shows them. */
internal fun setMark(lifts: List<Lifts.Lift>, j: Int): String =
    mark(lifts[j].kind) ?: lifts.take(j + 1).count { it.kind != Kind.Warmup }.toString()

private fun mark(k: Kind): String? = when (k) {
    Kind.Warmup -> Strings.app.get(R.string.halo_lifts_mark_warmup)
    Kind.Failure -> Strings.app.get(R.string.halo_lifts_mark_failure)
    Kind.Normal -> null
}

internal fun setText(l: Lifts.Lift): String = Strings.app.format(R.string.halo_lifts_set, bloodNumber(l.kg), l.reps)

/** Sets on one line, as W 69×10, 109×15, F 60×13. */
internal fun setsText(lifts: List<Lifts.Lift>): String =
    lifts.joinToString { l -> listOfNotNull(mark(l.kind), "${bloodNumber(l.kg)}×${l.reps}").joinToString(" ") }

internal fun recordsText(records: Set<Lifts.Record>): String = Strings.app.format(
    R.string.halo_lifts_record,
    records.sortedBy { it.ordinal }.joinToString {
        Strings.app.get(
            when (it) {
                Lifts.Record.Volume -> R.string.halo_lifts_record_volume
                Lifts.Record.OneRm -> R.string.halo_lifts_record_one_rm
                Lifts.Record.Weight -> R.string.halo_lifts_record_weight
            },
        )
    },
)

/** The names of [exercises], one after the other. */
internal fun namesText(exercises: List<Lifts.Exercise>): String = exercises.joinToString { it.name }

/** A plan as 4 × 8, Pause 2:30. */
internal fun planText(p: Lifts.Plan): String {
    val rest = if (p.rest > 0) stopwatch(p.rest.toLong()) else Strings.app.get(R.string.halo_lifts_rest_off)
    return Strings.app.format(R.string.halo_routine_plan, p.sets, p.reps, rest)
}

/** How many reps of a set were effective, or null for a warm-up and where the reps left weren't said. */
internal fun effectiveText(l: Lifts.Lift): String? =
    Lifts.effective(l)?.takeIf { l.kind != Kind.Warmup }?.let { Strings.app.format(R.string.halo_lifts_effective, it) }

/** Whole kg, thousands apart. */
internal fun grouped(kg: Double): String = String.format(Locale.GERMAN, "%,d", kg.toLong())

/** An epoch second as a time of day. */
internal fun timeText(at: Long): String = TimeOfDay.format(Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalTime())

/** Seconds as 1:32. */
internal fun stopwatch(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", s / MINUTE_S, s % MINUTE_S)
}

internal const val MINUTE_S = 60
internal const val KG = "kg"
