package org.openstrap.app.halo

import java.time.LocalTime
import java.time.ZonedDateTime

/** When the strap buzzes the time: on [everyMinutes] slots from [fromHour]:00 to [toHour]:00, both included. */
data class TimeBuzzConfig(
    val enabled: Boolean = false,
    val fromHour: Int = 8,
    val toHour: Int = 22,
    val everyMinutes: Int = 60,
)

/**
 * The time as buzzes on the strap: one long buzz per hour (1 to 12), then after a gap one short buzz per quarter
 * (0 to 3), to the nearest quarter. 14:30 is two long and two short. Pure Kotlin.
 */
object TimeBuzz {
    const val LONG = 600
    const val SHORT = 150
    const val PAUSE = 400
    const val GAP = 1200

    private const val QUARTER = 15
    private const val HALF_QUARTER = 7
    private const val QUARTERS_PER_HOUR = 4
    private const val CLOCK_HOURS = 12
    private const val MINUTES_PER_HOUR = 60

    /** Vibrate and pause milliseconds, alternating and starting with a vibration, as `StrapController.buzz` takes them. */
    fun pattern(time: LocalTime): List<Int> {
        // Minutes since midnight to the nearest quarter: 23:53 becomes 24:00, which is 12 on the clock.
        val quarterSteps = (time.hour * MINUTES_PER_HOUR + time.minute + HALF_QUARTER) / QUARTER
        val hour = (quarterSteps / QUARTERS_PER_HOUR) % CLOCK_HOURS
        val quarters = quarterSteps % QUARTERS_PER_HOUR
        val longs = List(if (hour == 0) CLOCK_HOURS else hour) { LONG }
        val shorts = List(quarters) { SHORT }
        return buildList {
            longs.forEachIndexed { i, b -> if (i > 0) add(PAUSE); add(b) }
            shorts.forEachIndexed { i, b -> add(if (i == 0) GAP else PAUSE); add(b) }
        }
    }

    /** The first slot strictly after [now], today or tomorrow; null when the buzz is off. */
    fun nextAt(now: ZonedDateTime, c: TimeBuzzConfig): ZonedDateTime? {
        if (!c.enabled || c.everyMinutes <= 0 || c.toHour < c.fromHour) return null
        for (dayOffset in 0L..1L) {
            val day = now.toLocalDate().plusDays(dayOffset)
            var slot = ZonedDateTime.of(day, LocalTime.of(c.fromHour, 0), now.zone)
            val last = ZonedDateTime.of(day, LocalTime.of(c.toHour.coerceAtMost(23), 0), now.zone)
            while (!slot.isAfter(last)) {
                if (slot.isAfter(now)) return slot
                slot = slot.plusMinutes(c.everyMinutes.toLong())
            }
        }
        return null
    }
}
