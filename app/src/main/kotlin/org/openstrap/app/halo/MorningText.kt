package org.openstrap.app.halo

import org.openstrap.app.R
import org.openstrap.app.halo.Morning.Span
import org.openstrap.app.halo.Morning.Tip
import org.openstrap.app.halo.Muscles.Muscle
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import java.time.LocalTime
import java.util.Locale

/* The morning's advice in words, for its card and its notification. */

fun spanText(s: Span): String = Strings.app.get(
    when (s) {
        Span.Day -> R.string.halo_morning_day
        Span.Weeks -> R.string.halo_morning_weeks
        Span.Months -> R.string.halo_morning_months
    },
)

fun tipText(h: Morning.Hint): String {
    val a = h.args
    val s = Strings.app
    return when (h.tip) {
        Tip.SleepShort -> s.format(
            if (h.span == Span.Day) R.string.halo_tip_sleep_short else R.string.halo_tip_sleep_short_weeks,
            length(a[0]), length(a[1]), time(a[2]),
        )
        Tip.SleepLess -> s.format(R.string.halo_tip_sleep_less, a[0])
        Tip.BedLate -> s.format(R.string.halo_tip_bed_late, length(a[0]), time(a[1]))
        Tip.BedVaries -> s.format(R.string.halo_tip_bed_varies, length(a[0]), time(a[1]))
        Tip.BedLater -> s.format(R.string.halo_tip_bed_later, length(a[0]), time(a[1]))
        Tip.StepsLow -> s.format(
            if (h.span == Span.Day) R.string.halo_tip_steps_low else R.string.halo_tip_steps_low_weeks, count(a[0]), count(a[1]), a[2],
        )
        Tip.StepsLess -> s.format(R.string.halo_tip_steps_less, count(a[0]), count(a[1]))
        Tip.CaffeineLate -> s.format(R.string.halo_tip_caffeine_late, time(a[0]), length(a[1]), time(a[2]))
        Tip.CaffeineOften -> s.format(R.string.halo_tip_caffeine_often, a[0], a[1], time(a[2]))
        Tip.MusclesShort -> s.format(R.string.halo_tip_muscles, a.joinToString { s.get(Muscle.entries[it].label) })
        Tip.GymLess -> s.format(R.string.halo_tip_gym_less, a[0], a[1])
        Tip.PulseUp -> s.format(R.string.halo_tip_pulse_up, a[1], a[0])
        Tip.HrvDown -> s.format(R.string.halo_tip_hrv_down, a[0], a[1])
    }
}

/** The muscle's name, as a string resource. */
val Muscle.label: Int get() = when (this) {
    Muscle.Chest -> R.string.halo_muscle_chest
    Muscle.Back -> R.string.halo_muscle_back
    Muscle.Shoulders -> R.string.halo_muscle_shoulders
    Muscle.Biceps -> R.string.halo_muscle_biceps
    Muscle.Triceps -> R.string.halo_muscle_triceps
    Muscle.Quads -> R.string.halo_muscle_quads
    Muscle.Hamstrings -> R.string.halo_muscle_hamstrings
    Muscle.Glutes -> R.string.halo_muscle_glutes
    Muscle.Calves -> R.string.halo_muscle_calves
    Muscle.Core -> R.string.halo_muscle_core
}

private const val HOUR_MIN = 60

/** Minutes as "7 h 20 min", or without the part that is none. */
internal fun length(minutes: Int): String = when {
    minutes < HOUR_MIN -> Strings.app.format(R.string.halo_length_min, minutes)
    minutes % HOUR_MIN == 0 -> Strings.app.format(R.string.halo_length_h, minutes / HOUR_MIN)
    else -> Strings.app.format(R.string.halo_length, minutes / HOUR_MIN, minutes % HOUR_MIN)
}

/** Halo's texts are in German, so its thousands are too. */
private fun count(n: Int): String = String.format(Locale.GERMAN, "%,d", n)

private fun time(minutes: Int): String = TimeOfDay.format(LocalTime.of(minutes / HOUR_MIN, minutes % HOUR_MIN))
