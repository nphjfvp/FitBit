package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.MedPlan.Intake
import org.openstrap.app.halo.MedPlan.Kind

class MedPlanTest {
    private val h = 3_600L
    private val eight = 8 * h
    private val bed = 23 * h

    @Test fun `one dose peaks about four hours in and is fading by evening`() {
        val d = MedPlan.day(listOf(Intake(eight, Kind.Elvanse, 30)), dose = 30, bedtime = bed)!!
        assertEquals(4.1f, (d.peak - eight) / 3600f, 0.2f)
        assertEquals(1f, d.peakLevel, 0.01f)
        assertEquals(1.0f, (d.onset!! - eight) / 3600f, 0.3f)
        assertEquals(9f, (d.fading - eight) / 3600f, 0.5f)
        assertEquals(d.usualBedLevel, d.bedLevel, 0.001f)
        assertTrue(d.bedLevel in 0.4f..0.6f)
    }

    @Test fun `a top-up in the afternoon leaves more at bedtime than a normal day`() {
        val d = MedPlan.day(listOf(Intake(eight, Kind.Elvanse, 30), Intake(14 * h, Kind.Elvanse, 15)), 30, bed)!!
        assertTrue(d.bedLevel > d.usualBedLevel + 0.3f)
    }

    @Test fun `what is left from yesterday counts in the peak and at bedtime, not in the onset`() {
        val today = listOf(Intake(eight, Kind.Elvanse, 30))
        val before = listOf(Intake(eight - 24 * h, Kind.Elvanse, 30))
        val alone = MedPlan.day(today, 30, bed)!!
        val d = MedPlan.day(today, 30, bed, before)!!
        assertEquals(MedPlan.level(today + before, 30, d.peak), d.peakLevel, 0.001f)
        assertEquals(MedPlan.level(today + before, 30, bed), d.bedLevel, 0.001f)
        assertTrue(d.peakLevel > alone.peakLevel + 0.1f)
        assertEquals(d.usualBedLevel, d.bedLevel, 0.001f)
        assertEquals(alone.onset, d.onset)
    }

    @Test fun `half a dose has no onset, it never gets that high`() {
        assertNull(MedPlan.day(listOf(Intake(eight, Kind.Elvanse, 15)), dose = 30, bedtime = bed)!!.onset)
    }

    @Test fun `no Elvanse today means no curve`() {
        assertNull(MedPlan.day(listOf(Intake(eight, Kind.Caffeine, 0)), 30, bed))
    }

    @Test fun `caffeine should stop nearly nine hours before bed`() {
        val d = MedPlan.day(listOf(Intake(eight, Kind.Elvanse, 30), Intake(15 * h, Kind.Caffeine, 0)), 30, bed)!!
        assertEquals(bed - (8.8 * h).toLong(), d.caffeineStop)
        assertTrue(d.lateCaffeine)
        assertFalse(MedPlan.day(listOf(Intake(eight, Kind.Elvanse, 30), Intake(9 * h, Kind.Caffeine, 0)), 30, bed)!!.lateCaffeine)
    }

    @Test fun `the daily maximum blocks what would go past it`() {
        assertTrue(MedPlan.allowed(taken = 30, add = 15, max = 45))
        assertFalse(MedPlan.allowed(taken = 45, add = 15, max = 45))
        assertTrue(MedPlan.allowed(taken = 90, add = 30, max = null))
    }

    /** [days] mornings with a dose at 8: heart rate 60 before, [rise] more from 2 to 6 h after, sitting still. */
    private fun minutes(days: Int, rise: Int): Pair<List<Long>, List<MedPlan.Beat>> {
        val doses = (0 until days).map { it * 86_400L + eight }
        val beats = doses.flatMap { t0 ->
            (-3 * 60 until 12 * 60).map { m ->
                val after = m / 60.0
                MedPlan.Beat(t0 + m * 60L, hr = 60 + if (after in 2.0..6.0) rise else 0, steps = 0)
            }
        }
        return doses to beats
    }

    @Test fun `the heart rate shows when it works for you`() {
        val (doses, beats) = minutes(6, rise = 8)
        val f = MedPlan.felt(doses, beats, asleep = emptyList())!!
        assertEquals(8f, f.rise, 0.5f)
        assertTrue(f.peakHours in 2f..6f)
        assertEquals(6.5f, f.endHours!!, 0.01f)
        assertEquals(6, f.days)
    }

    @Test fun `too few days or no rise teach nothing`() {
        val (few, fewBeats) = minutes(3, rise = 8)
        assertNull(MedPlan.felt(few, fewBeats, emptyList()))
        val (flat, flatBeats) = minutes(6, rise = 0)
        assertNull(MedPlan.felt(flat, flatBeats, emptyList()))
    }

    @Test fun `walking and sleeping minutes are left out`() {
        val (doses, beats) = minutes(6, rise = 8)
        val walking = beats.map { if ((it.at - eight) % 86_400L in 2 * h..6 * h) it.copy(hr = 120, steps = 100) else it }
        assertNull(MedPlan.felt(doses, walking, emptyList()))
        val sleep = doses.map { (it - 3 * h)..(it - 1) }
        assertNull(MedPlan.felt(doses, beats, sleep))
    }

    @Test fun `the latest top-up that never moved sleep`() {
        val nights = listOf(MedPlan.Night(13 * 60, 5), MedPlan.Night(14 * 60, 10), MedPlan.Night(15 * 60, 60), MedPlan.Night(16 * 60, 0))
        val l = MedPlan.lesson(nights)!!
        assertEquals(14 * 60, l.latestOk)
        assertEquals(4, l.nights)
        assertNull(MedPlan.lesson(nights.take(2)))
        assertNull(MedPlan.lesson(listOf(MedPlan.Night(9 * 60, 90)) + nights)!!.latestOk)
    }

    @Test fun `log entries round-trip and old ones drop`() {
        val log = listOf(Intake(100, Kind.Elvanse, 30), Intake(200, Kind.Tyrosine, 500))
        assertEquals(log, MedPlan.parse(MedPlan.format(log)))
        assertEquals(emptyList<Intake>(), MedPlan.parse("junk;1:Nope:3"))
        assertNotNull(MedPlan.parse(""))
    }

    @Test fun `nights after a top-up or late coffee, against the usual bedtime`() {
        val zone = java.time.ZoneOffset.UTC
        val day = 86_400L
        val log = listOf(
            Intake(eight, Kind.Elvanse, 30), Intake(14 * h, Kind.Elvanse, 15), Intake(15 * h, Kind.Caffeine, 0),
            Intake(day + eight, Kind.Elvanse, 30),
        )
        val starts = mapOf(java.time.LocalDate.ofEpochDay(0) to bed + 45 * 60L, java.time.LocalDate.ofEpochDay(1) to day + bed)
        val usual = java.time.LocalTime.of(23, 0)
        assertEquals(listOf(MedPlan.Night(14 * 60, 45)), MedPlan.nights(log, Kind.Elvanse, starts, usual, zone))
        assertEquals(listOf(MedPlan.Night(15 * 60, 45)), MedPlan.nights(log, Kind.Caffeine, starts, usual, zone))
        assertEquals(listOf(eight, day + eight), MedPlan.firstDoses(log, zone))
        assertEquals(day + bed, MedPlan.bedtime(java.time.LocalDate.ofEpochDay(1), usual, zone))
        assertEquals(2 * day + h, MedPlan.bedtime(java.time.LocalDate.ofEpochDay(1), java.time.LocalTime.of(1, 0), zone))
    }
}
