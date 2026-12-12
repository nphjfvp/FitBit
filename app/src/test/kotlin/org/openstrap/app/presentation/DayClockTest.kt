package org.openstrap.app.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class DayClockTest {
    @Test
    fun hourLabelsRunFromMidnightToMidnight() {
        assertEquals(listOf("00", "06", "12", "18", "24"), DayClock.HOUR_LABELS)
    }

    @Test
    fun aMinuteIsSixtySeconds() {
        assertEquals(60L, SECONDS_PER_MINUTE)
    }
}
