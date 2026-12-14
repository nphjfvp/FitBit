package org.openstrap.app.halo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.MedPlan.Intake
import org.openstrap.app.halo.MedPlan.Kind
import java.time.LocalDate
import java.time.ZoneOffset

class CurvesTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 13)
    private val midnight = day.atStartOfDay(zone).toEpochSecond()
    private fun at(h: Int, m: Int = 0) = midnight + h * 3_600L + m * 60L

    @Test fun `a coffee peaks within the hour and halves about every five hours`() {
        val coffee = listOf(Intake(at(8), Kind.Caffeine, 100))
        val peak = (0..120).maxBy { MedPlan.caffeine(coffee, at(8, it)) }
        assertTrue(peak in 30..70)
        val sixH = MedPlan.caffeine(coffee, at(14))
        val elevenH = MedPlan.caffeine(coffee, at(19))
        assertEquals(0.5, (elevenH / sixH).toDouble(), 0.03)
        assertEquals(0f, MedPlan.caffeine(coffee, at(7)), 0f)
    }

    @Test fun `a coffee logged without mg counts as one cup`() {
        val logged = MedPlan.caffeine(listOf(Intake(at(8), Kind.Caffeine, 0)), at(10))
        val cup = MedPlan.caffeine(listOf(Intake(at(8), Kind.Caffeine, MedPlan.CUP_MG)), at(10))
        assertEquals(cup, logged, 0f)
    }

    @Test fun `the day is five-minute steps, heart rate averaged and missing where there was none`() {
        val beats = listOf(MedPlan.Beat(at(9, 1), 60, 0), MedPlan.Beat(at(9, 3), 80, 0))
        val intakes = listOf(Intake(at(7), Kind.Elvanse, 30), Intake(at(8), Kind.Caffeine, 80))
        val d = Curves.day(day, zone, beats, intakes, dose = 30)
        assertEquals(288, d.heart.size)
        assertEquals(70f, d.heart[9 * 12]!!, 0f)
        assertNull(d.heart[10 * 12])
        assertTrue(d.elvanse[11 * 12] > 0.9f)
        assertEquals(0f, d.caffeine[7 * 12], 0f)
        assertTrue(d.caffeine[9 * 12] > 50f)
    }

    @Test fun `the coach gets the day by the hour, with what was taken`() {
        val beats = listOf(MedPlan.Beat(at(9, 10), 70, 0))
        val o = JSONObject(Curves.json(Curves.day(day, zone, beats, listOf(Intake(at(8), Kind.Caffeine, 80)), 30), zone))
        assertEquals("2026-12-13", o.getString("date"))
        val nine = o.getJSONArray("hours").getJSONObject(9)
        assertEquals(70, nine.getInt("heart_avg"))
        assertTrue(nine.getInt("caffeine_mg") > 50)
        assertEquals("08:00", o.getJSONArray("taken").getJSONObject(0).getString("time"))
    }
}
