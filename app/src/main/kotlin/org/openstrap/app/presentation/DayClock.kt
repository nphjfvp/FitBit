package org.openstrap.app.presentation

/** Seconds in a minute, for turning a span in seconds into minutes. */
const val SECONDS_PER_MINUTE = 60L

/** The hours under a day's chart: midnight, 6, noon, 18 and midnight again. */
object DayClock {
    val HOUR_LABELS: List<String> = listOf("00", "06", "12", "18", "24")
}
