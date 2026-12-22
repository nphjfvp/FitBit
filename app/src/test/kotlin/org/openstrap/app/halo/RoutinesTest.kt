package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openstrap.app.halo.Lifts.Exercise
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.halo.Lifts.Lift
import org.openstrap.app.halo.Lifts.Plan
import org.openstrap.app.halo.Lifts.Workout
import org.openstrap.app.halo.Routines.Routine
import java.time.LocalDate

class RoutinesTest {
    private val day = LocalDate.of(2026, 3, 18)

    private fun n(kg: Double, reps: Int, at: Long = 0) = Lift(Kind.Normal, kg, reps, at)
    private fun workout(vararg ex: Exercise, end: Long? = 5_000) = Workout(0, day, ex.toList(), end)

    @Test fun `a workout becomes a routine with its sets, reps and usual rest`() {
        val w = workout(
            Exercise("Bank", listOf(Lift(Kind.Warmup, 40.0, 12, 100), n(80.0, 8, 300), n(80.0, 7, 445), n(80.0, 6, 600))),
            Exercise("Seitheben", listOf(n(10.0, 15), n(10.0, 14))),
        )
        assertEquals(
            listOf(Exercise("Bank", emptyList(), Plan(3, 8, 150)), Exercise("Seitheben", emptyList(), Plan(2, 15, 90))),
            Routines.of(w, rest = 90),
        )
    }

    @Test fun `a plan already there is kept, an exercise never done gets three by ten`() {
        val planned = Exercise("Bank", listOf(n(80.0, 6)), Plan(5, 5, 180))
        assertEquals(Plan(5, 5, 180), Routines.plan(planned, 90))
        assertEquals(Plan(3, 10, 90), Routines.plan(null, 90))
        assertEquals("only added, no set", Plan(3, 10, 90), Routines.plan(Exercise("Bank", emptyList()), 90))
    }

    @Test fun `the exercise to do is the last one trained until its sets are done, then the next open one`() {
        val plan = Plan(2, 8, 90)
        val bank = Exercise("Bank", listOf(Lift(Kind.Warmup, 40.0, 12, 50), n(80.0, 8, 100)), plan)
        val rows = Exercise("Rudern", emptyList(), plan)
        val fly = Exercise("Butterfly", emptyList(), plan)
        assertEquals("a warm-up isn't one of the two", "Bank", Routines.current(workout(bank, rows, fly, end = null))?.name)
        val done = bank.copy(lifts = bank.lifts + n(80.0, 8, 200))
        assertEquals("Rudern", Routines.current(workout(done, rows, fly, end = null))?.name)
        assertEquals("one skipped comes at the end", "Bank", Routines.current(workout(bank, rows.copy(lifts = List(2) { n(60.0, 8, 300) }), end = null))?.name)
        assertEquals("first of all", "Bank", Routines.current(workout(bank.copy(lifts = emptyList()), rows, end = null))?.name)
        assertEquals("all done stays", "Bank", Routines.current(workout(done, end = null))?.name)
        assertNull(Routines.current(workout(end = null)))
    }

    @Test fun `without a plan the last one trained stays`() {
        val w = workout(Exercise("Bank", listOf(n(80.0, 8, 200))), Exercise("Dips", listOf(n(0.0, 8, 100))), end = null)
        assertEquals("Bank", Routines.current(w)?.name)
    }

    @Test fun `the rest is the exercise's own, else the usual one`() {
        assertEquals(180, Routines.rest(Exercise("Bank", emptyList(), Plan(5, 5, 180)), 90))
        assertEquals("none wanted", 0, Routines.rest(Exercise("Bank", emptyList(), Plan(5, 5, 0)), 90))
        assertEquals(90, Routines.rest(Exercise("Bank", emptyList()), 90))
        assertEquals(90, Routines.rest(null, 90))
    }

    @Test fun `a rest changed while training is the last trained exercise's, in this workout`() {
        val bank = Exercise("Bank", listOf(n(80.0, 8, 200)), Plan(4, 8, 150))
        val rows = Exercise("Rudern", emptyList(), Plan(3, 10, 90))
        assertEquals(listOf(180, 90), Routines.rested(workout(bank, rows, end = null), 180)?.exercises?.map { it.plan?.rest })
        assertNull("no plan, no rest of its own", Routines.rested(workout(Exercise("Dips", listOf(n(0.0, 8, 100)))), 180))
    }

    @Test fun `routines survive saving, and a damaged one only loses itself`() {
        val all = listOf(
            Routine(1, "Push", listOf(Exercise("Bank", emptyList(), Plan(4, 8, 150)))),
            Routine(2, "Pull", emptyList()),
        )
        assertEquals(all, Routines.parse(Routines.format(all)))
        assertEquals(all, Routines.parse(Routines.format(all).dropLast(1) + ",{\"name\":\"ohne id\"},7]"))
        assertEquals(emptyList<Routine>(), Routines.parse(null))
    }

    @Test fun `an exercise moves up one place`() {
        val r = Routine(1, "Push", listOf("A", "B", "C").map { Exercise(it, emptyList()) })
        assertEquals(listOf("A", "C", "B"), Routines.up(r, "c").exercises.map { it.name })
        assertEquals("already first", r, Routines.up(r, "A"))
    }
}
