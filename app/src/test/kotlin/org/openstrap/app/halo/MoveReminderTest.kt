package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveReminderTest {
    private val hour = 3600L
    private val noon = 12

    @Test fun firstCheckStartsTheClock() {
        val (state, buzz) = MoveReminder.check(null, 1_000L, steps = 500, hour = noon, quiet = false)
        assertEquals(MoveReminder.State(1_000L, 500), state)
        assertFalse(buzz)
    }

    @Test fun anHourWithoutStepsBuzzesAndStartsAgain() {
        val (state, buzz) = MoveReminder.check(MoveReminder.State(0L, 500), hour, steps = 520, hour = noon, quiet = false)
        assertTrue(buzz)
        assertEquals(MoveReminder.State(hour, 520), state)
    }

    @Test fun notYetAnHour() =
        assertFalse(MoveReminder.check(MoveReminder.State(0L, 500), hour - 1, steps = 500, hour = noon, quiet = false).second)

    @Test fun walkingStartsTheClockAgain() {
        val (state, buzz) = MoveReminder.check(MoveReminder.State(0L, 500), hour, steps = 600, hour = noon, quiet = false)
        assertFalse(buzz)
        assertEquals(MoveReminder.State(hour, 600), state)
    }

    @Test fun aNewDaysCountStartsTheClockAgain() =
        assertFalse(MoveReminder.check(MoveReminder.State(0L, 5_000), hour, steps = 10, hour = noon, quiet = false).second)

    @Test fun quietNeverBuzzesAndStartsAgain() {
        val (state, buzz) = MoveReminder.check(MoveReminder.State(0L, 500), hour, steps = 500, hour = noon, quiet = true)
        assertFalse(buzz)
        assertEquals(MoveReminder.State(hour, 500), state)
    }

    @Test fun notAtNight() =
        assertFalse(MoveReminder.check(MoveReminder.State(0L, 500), hour, steps = 500, hour = 22, quiet = false).second)

    @Test fun noCountKeepsWaiting() {
        val start = MoveReminder.State(0L, 500)
        assertEquals(start to false, MoveReminder.check(start, hour, steps = null, hour = noon, quiet = false))
    }
}
