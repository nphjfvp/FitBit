package org.openstrap.app.halo

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Breathing.Feel
import org.openstrap.app.halo.Breathing.Phase
import org.openstrap.app.halo.Breathing.State
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BreathingTest {
    /** When each buzz came, in seconds from the start, and how. */
    private val buzzes = mutableListOf<Pair<Long, List<Int>>>()

    /** A pulse each second: 80 at first, 70 once the breathing is over. */
    private fun TestScope.pulse(): Flow<Int> = flow {
        while (true) {
            delay(1_000)
            emit(if (currentTime < 60_000) 80 else 70)
        }
    }

    private fun TestScope.buzz(pattern: List<Int>) {
        buzzes += currentTime / 1_000 to pattern
    }

    @Test fun `it measures, breathes six times a minute with the strap, and measures again`() = runTest {
        val states = Breathing.session(1, Feel.Strong, { buzz(it) }, pulse()).toList()
        assertEquals("30 s before, a minute, 30 s after", 120_000L, currentTime)
        assertEquals(State.Measure(after = false), states.first())
        val breaths = states.filterIsInstance<State.Breathe>()
        assertEquals(List(6) { listOf(Phase.In, Phase.Out) }.flatten(), breaths.map { it.phase })
        assertEquals(listOf(60, 56, 50), breaths.take(3).map { it.left })
        assertTrue(breaths.all { it.felt })
        assertEquals(State.Done(80, 70, felt = true), states.last())
        assertEquals("in at 30 s, out four seconds later", listOf(30L, 34L, 40L), buzzes.take(3).map { it.first })
        assertEquals("in, out and over feel different", 3, buzzes.map { it.second }.distinct().size)
        assertEquals("told that it's over", 90L, buzzes.last().first)
    }

    @Test fun `without the strap it still breathes and says so`() = runTest {
        val states = Breathing.session(1, Feel.Soft, { throw IOException("not connected") }, flow {}).toList()
        assertEquals(120_000L, currentTime)
        assertEquals(12, states.filterIsInstance<State.Breathe>().map { it.phase to it.left }.distinct().size)
        assertEquals("no pulse is no zero", State.Done(null, null, felt = false), states.last())
    }

    @Test fun `a slow strap doesn't slow the breathing`() = runTest {
        Breathing.session(1, Feel.Soft, { delay(9_000) }, pulse()).toList()
        assertEquals(120_000L, currentTime)
    }

    @Test fun `switched off the strap stays still and nothing is missing`() = runTest {
        val states = Breathing.session(1, Feel.Off, { buzz(it) }, pulse()).toList()
        assertEquals(0, buzzes.size)
        assertEquals(State.Done(80, 70, felt = true), states.last())
    }

    @Test fun `a gentler buzz is a shorter one, and in, out and over still differ`() {
        val on = Feel.entries - Feel.Off
        for (f in on) {
            val patterns = listOf(f.pattern(Phase.In), f.pattern(Phase.Out), f.over)
            assertEquals("$f", 3, patterns.distinct().size)
            assertEquals("$f: once in, twice out", listOf(1, 3), patterns.take(2).map { it.size })
        }
        // Every other number is a pause.
        fun shaking(f: Feel) = Phase.entries.sumOf { p -> f.pattern(p).filterIndexed { i, _ -> i % 2 == 0 }.sum() }
        assertEquals(on, on.sortedBy(::shaking))
        assertTrue("less than half", shaking(Feel.Soft) * 2 < shaking(Feel.Strong))
    }

    @Test fun `stopping stops the buzzing`() = runTest {
        Breathing.session(5, Feel.Soft, { buzz(it) }, pulse()).first { it is State.Breathe && it.phase == Phase.Out }
        delay(60_000)
        assertEquals(2, buzzes.size)
    }
}
