package org.openstrap.app.ui.halo

import org.openstrap.app.R
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import java.time.LocalTime

/** The Halo page's values as text. */
internal fun clockText(hour: Int, minute: Int) = TimeOfDay.format(LocalTime.of(hour, minute))

internal fun lengthText(minutes: Int) =
    Strings.app.format(R.string.halo_hours_minutes, minutes / MINUTES_AN_HOUR, minutes % MINUTES_AN_HOUR)

internal fun minutesText(minutes: Int) = Strings.app.format(R.string.halo_minutes, minutes)

internal fun thresholdText(bpm: Int) =
    if (bpm == AUTO) Strings.app.get(R.string.halo_threshold_auto) else Strings.app.format(R.string.halo_bpm, bpm)

internal const val MINUTES_AN_HOUR = 60

/** The threshold wheel's "automatic": no manual threshold. */
internal const val AUTO = 0
