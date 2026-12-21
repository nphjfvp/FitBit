package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.HealthCheck.Pattern

class HealthCheckTest {
    private val day = 86_400L

    /** [total] calm nights with a little day-to-day wobble, then [last] in place of the newest ones. */
    private fun nights(last: List<HealthCheck.Night> = emptyList(), total: Int = 40): List<HealthCheck.Night> {
        val calm = (0 until total - last.size).map { i ->
            val w = (i % 3 - 1).toFloat()
            HealthCheck.Night(i * day, rhr = 55f + w, temp = 34f + w * 0.05f, breath = 14f + w * 0.2f, hrvLn = 4f + w * 0.05f, spo2 = 96f)
        }
        return calm + last.mapIndexed { i, n -> n.copy(day = (calm.size + i) * day) }
    }

    private fun calm() = HealthCheck.Night(0, rhr = 55f, temp = 34f, breath = 14f, hrvLn = 4f, spo2 = 96f)
    private val steady = List(30) { 100f }

    @Test fun `calm nights are normal`() {
        val r = HealthCheck.report(nights(), steady)!!
        assertEquals(Pattern.Normal, r.pattern)
        assertEquals(55f, r.signals.first { it.kind == HealthCheck.Kind.RestingHr }.normal, 0.01f)
    }

    @Test fun `warmer nights with a raised heart rate look like an infection`() {
        val sick = calm().copy(rhr = 62f, temp = 34.8f)
        assertEquals(Pattern.Infection, HealthCheck.report(nights(List(5) { calm() } + sick + sick), steady)!!.pattern)
    }

    @Test fun `a week of low HRV after a lot of training looks like overload`() {
        val tired = calm().copy(hrvLn = 3.8f, rhr = 57f)
        val hard = List(23) { 100f } + List(7) { 200f }
        val r = HealthCheck.report(nights(List(7) { tired }), hard)!!
        assertTrue(r.hrvTrendDown)
        assertTrue(r.loadHigh)
        assertEquals(Pattern.Overload, r.pattern)
    }

    @Test fun `low HRV without much training is unclear`() {
        val tired = calm().copy(hrvLn = 3.8f)
        assertEquals(Pattern.Unclear, HealthCheck.report(nights(List(7) { tired }), steady)!!.pattern)
    }

    @Test fun `fever signs on top of overload say it can be both`() {
        val both = calm().copy(hrvLn = 3.8f, temp = 34.8f)
        val hard = List(23) { 100f } + List(7) { 200f }
        assertEquals(Pattern.Both, HealthCheck.report(nights(List(7) { both }), hard)!!.pattern)
    }

    @Test fun `nights marked sick stay out of the normal`() {
        val sickDays = 25..44
        val sick = nights(total = 60).mapIndexed { i, n -> if (i in sickDays) n.copy(rhr = 70f) else n }
        val withSick = HealthCheck.report(sick, steady)!!.signals.first { it.kind == HealthCheck.Kind.RestingHr }.normal
        val marked = HealthCheck.report(sick, steady, skip = sickDays.map { it * day }.toSet())!!
            .signals.first { it.kind == HealthCheck.Kind.RestingHr }.normal
        assertTrue(withSick > 55.5f)
        assertEquals(55f, marked, 0.01f)
    }

    @Test fun `a sick mark keeps that morning's week out`() {
        val all = nights()
        val marked = all[20].day
        val skip = HealthCheck.skipped(all, mapOf(marked to HealthCheck.Mark.Sick, all[30].day to HealthCheck.Mark.Training))
        assertEquals((14..20).map { all[it].day }.toSet(), skip)
    }

    @Test fun `too few nights give no report yet`() {
        assertNull(HealthCheck.report(nights().takeLast(15), steady))
    }

    @Test fun `no training at all is not a lot of training`() {
        val tired = calm().copy(hrvLn = 3.8f)
        val r = HealthCheck.report(nights(List(7) { tired }), List(30) { 0f })!!
        assertFalse(r.loadHigh)
        assertEquals(Pattern.Unclear, r.pattern)
    }
}
