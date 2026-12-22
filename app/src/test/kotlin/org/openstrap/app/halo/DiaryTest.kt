package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Diary.Entry
import org.openstrap.app.halo.Diary.Known
import org.openstrap.app.halo.Diary.Measure
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class DiaryTest {
    private val today = LocalDate.of(2026, 3, 18)
    private val tags = listOf("Alkohol", "Viel Stress")

    private fun day(back: Int) = today.minusDays(back.toLong())

    /** The night after [day], from 23:00. */
    private fun night(day: LocalDate, asleep: Int = 440, rhr: Float? = 55f) = Morning.Night(
        day.plusDays(1), at(day, 23), at(day.plusDays(1), 7), asleep, rhr, hrv = null,
    )

    private fun at(day: LocalDate, hour: Int) = day.atTime(LocalTime.of(hour, 0)).toEpochSecond(ZoneOffset.UTC)

    @Test fun `once something is tapped the rest is a no`() {
        val one = Diary.toggle(emptyList(), today, tags, "Alkohol")
        assertEquals(listOf(Entry(today, null, mapOf("Alkohol" to true, "Viel Stress" to false))), one)
        assertEquals(listOf("Alkohol"), one.single().yes)
        assertEquals(Entry(today, 2, one.single().answers), Diary.mood(one, today, 2).single())
    }

    @Test fun `a mood alone answers no question`() {
        val mood = Diary.mood(emptyList(), today, 5)
        assertEquals(listOf(Entry(today, 5)), mood)
        assertFalse(mood.single().nothing)
        val none = Diary.nothing(mood, today, tags)
        assertTrue(none.single().nothing)
        assertEquals(listOf(false, false), none.single().answers.values.toList())
        assertEquals("tapped again it's taken back", mood, Diary.nothing(none, today, tags))
        assertEquals("a yes after all", listOf("Alkohol"), Diary.toggle(none, today, tags, "Alkohol").single().yes)
    }

    @Test fun `taking everything back leaves no entry`() {
        val one = Diary.toggle(emptyList(), today, tags, "Alkohol")
        assertEquals("a slip isn't a day without", emptyList<Entry>(), Diary.toggle(one, today, tags, "Alkohol"))
        val two = Diary.toggle(Diary.mood(one, today, 2), today, tags, "Alkohol")
        assertEquals(listOf(Entry(today, 2)), two)
        assertEquals(emptyList<Entry>(), Diary.mood(two, today, null))
    }

    @Test fun `yesterday can follow today, and a new question counts from then on`() {
        val log = Diary.nothing(Diary.mood(emptyList(), today, 4), day(1), tags)
        assertEquals(listOf(day(1), today), log.map { it.day })
        val more = Diary.toggle(log, today, tags + "Sauna", "Sauna")
        assertNull("not asked that day", more.first().answers["Sauna"])
        assertEquals(true, more.last().answers["Sauna"])
    }

    @Test fun `the log survives saving, and a broken entry only loses itself`() {
        val log = Diary.toggle(Diary.mood(emptyList(), day(1), 3), today, tags, "Viel Stress")
        assertEquals(log, Diary.parse(Diary.format(log)))
        assertEquals(emptyList<Entry>(), Diary.parse("nonsense"))
        assertEquals(log.takeLast(1), Diary.parse(Diary.format(log).replace(day(1).toString(), "x")))
    }

    @Test fun `it knows trainings, steps and late coffee by itself, but no coffee logged is no answer`() {
        val nights = listOf(night(day(3)), night(day(2)), night(day(1)))
        val coffee = listOf(at(day(3), 9), at(day(3), 19), at(day(2), 9)).map { MedPlan.Intake(it, MedPlan.Kind.Caffeine, 80) }
        val known = Diary.known(today, trained = setOf(day(3), day(1)), mapOf(day(2) to 9_000, day(1) to 4_000, today to 3_000), 8_000, coffee, nights)
        assertEquals("today can still bring one", mapOf(day(3) to true, day(2) to false, day(1) to true), known.getValue(Known.Training))
        assertEquals(mapOf(day(2) to true, day(1) to false), known.getValue(Known.Steps))
        assertEquals(mapOf(day(3) to true, day(2) to false), known.getValue(Known.LateCoffee))
    }

    @Test fun `what is reached today counts at once`() {
        val known = Diary.known(today, setOf(today), mapOf(today to 8_000), 8_000, emptyList(), emptyList())
        assertEquals(mapOf(today to true), known.getValue(Known.Training))
        assertEquals(mapOf(today to true), known.getValue(Known.Steps))
    }

    @Test fun `a day's sleep is the night after it`() {
        val values = Diary.values(listOf(Entry(day(2), 4), Entry(day(1), null)), listOf(night(day(2), 400, 58f), night(day(1), 460, null)))
        assertEquals(mapOf(day(2) to 4.0), values.getValue(Measure.Mood))
        assertEquals(mapOf(day(2) to 400.0, day(1) to 460.0), values.getValue(Measure.Sleep))
        assertEquals(mapOf(day(2) to 58.0), values.getValue(Measure.Pulse))
        assertEquals(emptyMap<LocalDate, Double>(), values.getValue(Measure.Hrv))
    }

    /** Twelve days, the first [with] of them with alcohol, and the minutes slept after each. */
    private fun found(with: Int, slept: (Int) -> Int) = Diary.findings(
        mapOf("Alkohol" to (0 until 12).associate { day(it) to (it < with) }),
        mapOf(Measure.Sleep to (0 until 12).associate { day(it) to slept(it).toDouble() }),
    ).single()

    @Test fun `an effect needs five days with and five without`() {
        val few = found(4) { 400 }
        assertEquals(listOf(4, 8), listOf(few.yes, few.no))
        assertEquals(0, few.effects.size)
        assertEquals(1, found(5) { 400 }.effects.size)
        assertEquals("too few without", 0, found(8) { 400 }.effects.size)
    }

    @Test fun `it is clear only when the days differ by more than they scatter`() {
        val clear = found(6) { (if (it < 6) 380 else 450) + it % 3 * 10 }.effects.single()
        assertEquals(390.0, clear.with, 1e-9)
        assertEquals(460.0, clear.without, 1e-9)
        assertTrue(clear.clear)
        assertFalse("ten minutes among such different nights", found(6) { (if (it < 6) 420 else 430) + it % 3 * 40 }.effects.single().clear)
        assertFalse("all alike", found(6) { 420 }.effects.single().clear)
    }

    @Test fun `the clearest finding comes first`() {
        val all = Diary.findings(
            mapOf(
                "Selten" to mapOf(day(1) to true),
                "Unklar" to (0 until 12).associate { day(it) to (it % 2 == 0) },
                "Alkohol" to (0 until 12).associate { day(it) to (it < 6) },
            ),
            mapOf(Measure.Sleep to (0 until 12).associate { day(it) to (if (it < 6) 380.0 else 450.0) + it % 3 }),
        )
        assertEquals(listOf("Alkohol", "Unklar", "Selten"), all.map { it.tag })
    }
}
