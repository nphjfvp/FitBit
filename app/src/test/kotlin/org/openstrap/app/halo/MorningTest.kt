package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Morning.Night
import org.openstrap.app.halo.Morning.Span
import org.openstrap.app.halo.Morning.Tip
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MorningTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 3, 18)

    /** The night that ended on the morning [ago] days back, asleep from [bed] minutes past the evening's 18:00. */
    private fun night(ago: Int, asleep: Int = 480, bed: Int = 300, rhr: Float? = 54f, hrv: Float? = 60f): Night {
        val start = today.minusDays(ago + 1L).atTime(18, 0).atZone(zone).toEpochSecond() + bed * 60L
        return Night(today.minusDays(ago.toLong()), start, start + (asleep + 20) * 60L, asleep, rhr, hrv)
    }

    private fun facts(
        nights: List<Night> = (89 downTo 0).map { night(it) },
        steps: Map<LocalDate, Int> = (90 downTo 1).associate { today.minusDays(it.toLong()) to 9_000 },
        intakes: List<MedPlan.Intake> = emptyList(),
        gym: List<Lifts.Workout> = emptyList(),
    ) = Morning.Facts(today, nights, steps, 8_000, 480, null, intakes, gym, emptyMap(), zone)

    private fun tips(f: Morning.Facts) = Morning.tips(f).associate { it.span to it.tip }

    @Test fun `good days need no advice`() = assertEquals(emptyList<Morning.Hint>(), Morning.tips(facts()))

    @Test fun `no data gives none either`() =
        assertEquals(emptyList<Morning.Hint>(), Morning.tips(facts(nights = emptyList(), steps = emptyMap())))

    @Test fun `a short night asks for an earlier bed`() {
        val hint = Morning.tips(facts((89 downTo 0).map { if (it == 0) night(it, asleep = 380) else night(it) })).single()
        assertEquals(Span.Day to Tip.SleepShort, hint.span to hint.tip)
        // Up at 7:20 as usual, 8 hours asleep and the usual 20 minutes awake before it.
        assertEquals(listOf(380, 480, 23 * 60), hint.args)
    }

    @Test fun `last night only counts when it ended today`() =
        assertEquals(emptyMap<Span, Tip>(), tips(facts((89 downTo 1).map { if (it == 1) night(it, asleep = 300) else night(it) })))

    @Test fun `weeks of short nights are the weeks' advice, a drift in bedtime the months'`() {
        val out = tips(facts((89 downTo 0).map { if (it < 30) night(it, asleep = 440, bed = 360) else night(it) }))
        assertEquals(Tip.SleepShort, out[Span.Weeks])
        assertEquals(Tip.BedLater, out[Span.Months])
    }

    @Test fun `bedtimes all over the place stand out`() {
        val out = Morning.tips(facts((89 downTo 0).map { night(it, bed = if (it % 2 == 0) 220 else 380) })).first { it.span == Span.Weeks }
        assertEquals(Tip.BedVaries, out.tip)
    }

    @Test fun `few steps yesterday, for weeks and for a month`() {
        fun low(days: Int, steps: Int) =
            Morning.tips(facts(steps = (90 downTo 1).associate { today.minusDays(it.toLong()) to if (it <= days) steps else 9_000 })).single()
        assertEquals(Morning.Hint(Span.Day, Tip.StepsLow, listOf(4_000, 8_000, 40)), low(1, 4_000))
        assertEquals(Morning.Hint(Span.Weeks, Tip.StepsLow, listOf(4_000, 8_000, 40)), low(14, 4_000))
        // Still near the goal, but clearly down.
        assertEquals(Morning.Hint(Span.Months, Tip.StepsLess, listOf(7_000, 9_000)), low(29, 7_000))
    }

    @Test fun `late coffee is told with the hours to sleep`() {
        val coffee = today.minusDays(1).atTime(18, 0).atZone(zone).toEpochSecond()
        val hint = Morning.tips(facts(intakes = listOf(MedPlan.Intake(coffee, MedPlan.Kind.Caffeine, 0)))).single()
        assertEquals(Span.Day to Tip.CaffeineLate, hint.span to hint.tip)
        // Asleep at 23:00 as usual, so the last one by 14:12, as the planner has it.
        assertEquals(listOf(18 * 60, 300, 14 * 60 + 12), hint.args)
        val planned = facts(intakes = listOf(MedPlan.Intake(coffee, MedPlan.Kind.Caffeine, 0))).copy(usualBed = LocalTime.of(23, 30))
        assertEquals("the planner's bedtime wins", 14 * 60 + 42, Morning.tips(planned).single().args.last())
    }

    @Test fun `a rising pulse and less training show over months`() {
        val pulse = tips(facts((89 downTo 0).map { night(it, rhr = if (it < 30) 59f else 54f) }))
        assertEquals(mapOf(Span.Months to Tip.PulseUp), pulse)
        fun workout(ago: Int) = Lifts.Workout(
            ago.toLong(), today.minusDays(ago.toLong()),
            listOf(Lifts.Exercise("Beinpresse", List(3) { Lifts.Lift(Lifts.Kind.Normal, 100.0, 10) })),
            end = ago + 1L,
        )
        val gym = tips(facts(gym = (89 downTo 0).filter { if (it < 30) it % 10 == 0 else it % 3 == 0 }.map(::workout)))
        assertEquals(Tip.GymLess, gym[Span.Months])
        assertEquals(Tip.MusclesShort, gym[Span.Weeks])
    }

    @Test fun `each topic is told once`() {
        val out = Morning.tips(facts((89 downTo 0).map { if (it < 30) night(it, asleep = 360) else night(it) }))
        assertEquals(out.size, out.map { it.tip.topic }.distinct().size)
        assertTrue(out.isNotEmpty())
    }
}
