package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MemoryTest {
    private val start = LocalDate.of(2026, 3, 1)

    /** The answers of [log], each the day after [start] it was given on and whether it was right. */
    private fun after(log: String): Memory = log.split(',').fold(null as Memory?) { m, answer ->
        val day = start.plusDays(answer.dropLast(1).toLong())
        val right = answer.last() == '+'
        m?.answered(right, day) ?: Memory.first(right, day)
    }!!

    @Test fun `it reckons like the original`() {
        // Stability, difficulty and the days from the start until it's due, worked out by py-fsrs 6.3.4 without fuzz or steps.
        val original = mapOf(
            "0+" to listOf(2.306500, 2.118104, 2.0),
            "0-" to listOf(0.212000, 6.413300, 1.0),
            "0-,0+" to listOf(0.246689, 6.402115, 1.0),
            "0+,2+,13+" to listOf(46.280217, 2.104331, 59.0),
            "0+,2+,13-,14+" to listOf(3.553910, 7.380074, 18.0),
            "0+,2-,2-,2+,3+" to listOf(0.998248, 9.101032, 4.0),
            "0+,60+" to listOf(45.342371, 2.111214, 105.0),
            "0-,1-,2-,3-,4+" to listOf(0.202489, 9.836784, 5.0),
            "0+,2+,10+,50+,200+,900+" to listOf(1506.388102, 2.083724, 2406.0),
        )
        for ((log, want) in original) {
            val m = after(log)
            assertEquals("stability of $log", want[0], m.stability, 1e-4)
            assertEquals("difficulty of $log", want[1], m.difficulty, 1e-4)
            assertEquals("due of $log", start.plusDays(want[2].toLong()), m.due)
        }
    }

    @Test fun `it sits once it lasts three weeks`() {
        assertFalse(after("0+,2+").firm)
        assertTrue(after("0+,2+,13+").firm)
        assertFalse("forgotten again", after("0+,2+,13+,72-").firm)
    }

    @Test fun `a clock set back counts as the same day`() {
        assertEquals(after("5+,5+").stability, after("5+,3+").stability, 0.0)
    }
}
