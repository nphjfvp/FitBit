package org.openstrap.app.halo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Lifts.Advice
import org.openstrap.app.halo.Lifts.Exercise
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.halo.Lifts.Lift
import org.openstrap.app.halo.Lifts.Move
import org.openstrap.app.halo.Lifts.Record
import org.openstrap.app.halo.Lifts.Why
import org.openstrap.app.halo.Lifts.Workout
import java.time.LocalDate

class LiftsTest {
    private val day = LocalDate.of(2026, 12, 13)

    private fun workout(daysAgo: Long, vararg ex: Exercise) = Workout(daysAgo * -1000, day.minusDays(daysAgo), ex.toList())
    private fun ex(name: String, vararg sets: Lift) = Exercise(name, sets.toList())
    private fun n(kg: Double, reps: Int) = Lift(Kind.Normal, kg, reps)

    @Test fun `estimated one rep max follows Epley, a single is itself`() {
        assertEquals(100.0, Lifts.oneRm(100.0, 1), 0.0)
        assertEquals(130.0, Lifts.oneRm(100.0, 9), 1e-9)
    }

    @Test fun `a set beating every earlier one is marked, warm-ups and first times never`() {
        val before = listOf(workout(7, ex("Beinstrecken", n(55.0, 14), n(55.0, 12))))
        val now = workout(
            0,
            ex("beinstrecken", Lift(Kind.Warmup, 70.0, 20), Lift(Kind.Failure, 60.0, 13), n(60.0, 11)),
            ex("Wadenheben", n(35.0, 19)),
        )
        val prs = Lifts.records(before, now)
        assertEquals(setOf(Record.Weight, Record.Volume, Record.OneRm), prs[0 to 1])
        assertNull(prs[0 to 0])
        assertNull(prs[0 to 2])
        assertNull(prs[1 to 0])
    }

    @Test fun `the top of the reps goes up in weight`() {
        val h = listOf(workout(3, ex("Beinpresse sitzend", Lift(Kind.Warmup, 69.0, 10), n(109.0, 15), n(109.0, 15))))
        assertEquals(Advice(Move.Up, 115.0, 12, Why.TopReps), Lifts.advice(h, "Beinpresse sitzend", emptyMap(), 7.5, 70))
    }

    @Test fun `in the range it's the same weight for one more rep`() {
        val h = listOf(workout(3, ex("Bank", n(80.0, 9), n(80.0, 8))))
        assertEquals(Advice(Move.Reps, 80.0, 10, Why.InRange), Lifts.advice(h, "bank", emptyMap(), null, null))
    }

    @Test fun `too few reps goes down, unless the night before was short`() {
        val h = listOf(workout(3, ex("Kniebeuge", n(100.0, 4))))
        assertEquals(Advice(Move.Down, 90.0, 8, Why.Failed), Lifts.advice(h, "Kniebeuge", emptyMap(), null, null))
        val short = mapOf(day.minusDays(3) to 5.0)
        assertEquals(Advice(Move.Same, 100.0, 6, Why.OffDay), Lifts.advice(h, "Kniebeuge", short, null, null))
    }

    @Test fun `a bad night or a low readiness today holds the weight`() {
        val h = listOf(workout(3, ex("Wadenheben", n(35.0, 19))))
        assertEquals(Advice(Move.Same, 35.0, 19, Why.Tired), Lifts.advice(h, "Wadenheben", emptyMap(), 5.0, 80))
        assertEquals(Move.Same, Lifts.advice(h, "Wadenheben", emptyMap(), 8.0, 20)?.move)
        assertNull(Lifts.advice(h, "Unbekannt", emptyMap(), 8.0, 80))
    }

    @Test fun `progress is each workout's best estimate, top weight and volume`() {
        val h = listOf(workout(7, ex("A", n(50.0, 10))), workout(0, ex("a", Lift(Kind.Warmup, 20.0, 10), n(60.0, 10), n(60.0, 8))))
        val p = Lifts.progress(h, "A")
        assertEquals(listOf(day.minusDays(7), day), p.map { it.date })
        assertEquals(60.0, p[1].topKg, 0.0)
        assertEquals(1080.0, p[1].volume, 0.0)
        assertEquals(80.0, p[1].oneRm, 1e-9)
    }

    @Test fun `screenshots read as a workout, letters for warm-up and failure`() {
        val answer = """```json
            {"date":"2026-12-01","exercises":[
              {"name":"Beinstrecken (Maschine)","sets":[{"type":"F","kg":"60","reps":13},{"type":"2","kg":60,"reps":"11"}]},
              {"name":"Beinpresse","sets":[{"type":"W","kg":"69,5","reps":10},{"kg":null,"reps":3}]},
              {"name":"","sets":[{"kg":1,"reps":1}]}
            ]}```"""
        val w = Lifts.read(answer, day)!!
        assertEquals(LocalDate.of(2026, 12, 1), w.date)
        assertEquals(listOf(Lift(Kind.Failure, 60.0, 13), n(60.0, 11)), w.exercises[0].lifts)
        assertEquals(listOf(Lift(Kind.Warmup, 69.5, 10)), w.exercises[1].lifts)
        assertEquals(2, w.exercises.size)
        assertNull(Lifts.read("nichts", day))
    }

    @Test fun `a log_exercise call is one exercise, bodyweight sets keep zero kg`() {
        val e = Lifts.exerciseOf(JSONObject("""{"name":"Klimmzüge","sets":[{"type":"N","kg":0,"reps":8}]}"""))
        assertEquals(ex("Klimmzüge", n(0.0, 8)), e)
        assertNull(Lifts.exerciseOf(JSONObject("""{"name":"X","sets":[]}""")))
    }

    @Test fun `workouts are kept as they went in`() {
        val w = listOf(Workout(5, day, listOf(ex("A", Lift(Kind.Failure, 12.5, 8, at = 99))), end = 50))
        assertEquals(w, Lifts.parse(Lifts.format(w)))
        assertTrue(Lifts.parse("kaputt").isEmpty())
    }

    @Test fun `names come most recent first, once each`() {
        val h = listOf(workout(7, ex("A"), ex("B")), workout(0, ex("b"), ex("C")))
        assertEquals(listOf("b", "C", "A"), Lifts.names(h))
    }

    @Test fun `an exercise added again joins its sets, a new one goes last`() {
        val a = listOf(ex("A", n(1.0, 1)), ex("B", n(2.0, 2)))
        val joined = Lifts.add(a, ex("a", n(1.0, 5)))
        assertEquals(listOf(ex("A", n(1.0, 1), n(1.0, 5)), ex("B", n(2.0, 2))), joined)
        assertEquals("C", Lifts.add(a, ex("C", n(3.0, 3))).last().name)
    }
}
