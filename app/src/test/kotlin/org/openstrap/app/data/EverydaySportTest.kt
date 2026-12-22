package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EverydaySportTest {
    private val t0 = 1_800_000_000L / 60 * 60

    /** Steps by minute from [t0], as (steps, minutes) runs. */
    private fun steps(vararg runs: Pair<Int, Int>): Map<Long, Int> =
        runs.flatMap { (n, minutes) -> List(minutes) { n } }.withIndex().associate { (i, n) -> t0 + i * 60L to n }

    private fun walked(steps: Map<Long, Int>) = EverydaySport.walked(t0, t0 + steps.size * 60L, steps)

    @Test fun `walking home is everyday sport`() = assertTrue(walked(steps(105 to 14)))

    @Test fun `waiting at traffic lights still is`() = assertTrue(walked(steps(110 to 5, 20 to 2, 100 to 4, 0 to 2, 105 to 5)))

    @Test fun `a run is not`() = assertFalse(walked(steps(165 to 20)))

    @Test fun `weights with a few steps between sets are not`() =
        assertFalse(walked(steps(*Array(15) { if (it % 3 == 0) 45 to 1 else 8 to 3 })))

    @Test fun `a long training with a walk at its end is not`() = assertFalse(walked(steps(10 to 45, 110 to 12)))

    @Test fun `a few hundred metres are not`() {
        // Six minutes' walk in ten: about 380 steps.
        assertFalse(walked(steps(63 to 6, 0 to 4)))
    }

    @Test fun `minutes without steps on record count as none`() =
        assertFalse(EverydaySport.walked(t0, t0 + 30 * 60, steps(105 to 10)))

    @Test fun `a stretch that starts between two minutes is judged from its first`() =
        assertTrue(EverydaySport.walked(t0 + 25, t0 + 14 * 60 + 10, steps(105 to 15)))

    @Test fun `the week counts the last seven days and the seven before`() {
        val day = 86_400L
        val until = t0 + 20 * day
        val done = listOf(
            until - 1 to 600L, until - 6 * day to 1_200L, until - 7 * day to 900L,
            until - 8 * day to 1_500L, until - 14 * day - 1 to 6_000L, until + 60 to 6_000L,
        )
        assertEquals(EverydaySport.Week(times = 3, minutes = 45, before = 25), EverydaySport.week(done, until))
    }
}
