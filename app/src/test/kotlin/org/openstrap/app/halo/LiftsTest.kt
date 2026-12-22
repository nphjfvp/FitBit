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
import org.openstrap.app.halo.Lifts.Plan
import org.openstrap.app.halo.Lifts.Record
import org.openstrap.app.halo.Lifts.Why
import org.openstrap.app.halo.Lifts.Workout
import java.time.LocalDate

class LiftsTest {
    private val day = LocalDate.of(2026, 12, 13)

    private fun workout(daysAgo: Long, vararg ex: Exercise) = Workout(daysAgo * -1000, day.minusDays(daysAgo), ex.toList(), end = daysAgo * -1000)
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

    @Test fun `an exercise just added is kept before its first set`() {
        val w = listOf(Workout(5, day, listOf(ex("Bankdrücken"))))
        assertEquals(w, Lifts.parse(Lifts.format(w)))
    }

    @Test fun `one damaged workout doesn't take the others with it`() {
        val w = listOf(Workout(5, day, listOf(ex("A", n(1.0, 1)))), Workout(9, day, listOf(ex("B", n(2.0, 2)))))
        val raw = Lifts.format(w).replaceFirst(day.toString(), "kaputt")
        assertEquals(listOf(w[1]), Lifts.parse(raw))
    }

    @Test fun `a second import of the same day stands beside the first`() {
        val a = Workout(100, day, listOf(ex("A", n(1.0, 1))), end = 100)
        val b = a.copy(exercises = listOf(ex("B", n(2.0, 2))))
        val both = Lifts.place(Lifts.place(emptyList(), a), b)
        assertEquals(listOf("A", "B"), both.map { it.exercises.single().name })
        assertEquals(listOf(100L, 101L), both.map { it.start })
        assertEquals("its end moves along", listOf(100L, 101L), both.map { it.end })
        assertEquals("the same import again changes nothing", both, Lifts.place(both, b))
    }

    @Test fun `a workout keeps its note`() {
        val w = listOf(Workout(5, day, listOf(ex("A", n(1.0, 1))), end = 6, note = "Schulter zwickt"))
        assertEquals(w, Lifts.parse(Lifts.format(w)))
    }

    @Test fun `the last time is the newest workout before this one with sets of that exercise`() {
        val h = listOf(workout(9, ex("A", n(50.0, 10))), workout(5, ex("a", n(55.0, 8))), workout(2, ex("A")), workout(0, ex("A", n(60.0, 5))))
        assertEquals(listOf(n(55.0, 8)), Lifts.lastTime(h, "A", before = h[3])?.exercises?.single()?.lifts)
        assertNull(Lifts.lastTime(h, "A", before = h[0]))
    }

    @Test fun `to do again are the last different sets of exercises, newest first`() {
        val legs = arrayOf(ex("Beinpresse", n(100.0, 10)), ex("Wadenheben", n(35.0, 15)))
        val push = arrayOf(ex("Bank", n(80.0, 8)))
        val h = listOf(workout(9, *legs), workout(7, *push), workout(2, ex("wadenheben", n(40.0, 15)), ex("Beinpresse", n(105.0, 10))))
            .map { it.copy(end = it.start) }
        assertEquals(listOf(h[2], h[1]), Lifts.again(h))
        assertEquals("one under way is not yet", listOf(h[1]), Lifts.again(listOf(h[1], h[2].copy(end = null))))
    }

    @Test fun `a week counts its workouts, working sets and kg moved`() {
        val h = listOf(
            workout(6, ex("A", n(100.0, 10))),
            workout(0, ex("A", Lift(Kind.Warmup, 20.0, 10), n(50.0, 10), n(50.0, 8))),
            workout(1, ex("A")),
        )
        assertEquals(Lifts.Tally(1, 2, 900.0), Lifts.tally(h, day.minusDays(5)..day))
        assertEquals(Lifts.Tally(2, 3, 1900.0), Lifts.tally(h, day.minusDays(6)..day))
    }

    @Test fun `renaming an exercise joins it with one of the new name`() {
        val h = listOf(workout(7, ex("Bankdruecken", n(60.0, 10))), workout(0, ex("bankdruecken", n(65.0, 8)), ex("Bankdrücken", n(60.0, 9))))
        val r = Lifts.rename(h, "Bankdruecken", " Bankdrücken ")
        assertEquals(listOf("Bankdrücken"), Lifts.names(r))
        assertEquals(listOf(n(65.0, 8), n(60.0, 9)), r[1].exercises.single().lifts)
        assertEquals("an empty name changes nothing", h, Lifts.rename(h, "Bankdruecken", "  "))
    }

    @Test fun `the workout under way is not the last time`() {
        val h = listOf(workout(3, ex("Bank", n(80.0, 12))), workout(0, ex("Bank", n(85.0, 4))).copy(end = null))
        assertEquals(Why.TopReps, Lifts.advice(h, "Bank", emptyMap(), null, null)?.why)
    }

    @Test fun `an exercise listed twice is one, with all its sets`() {
        val w = Workout(5, day, listOf(ex("A", n(1.0, 1)), ex("B", n(2.0, 2)), ex("a", n(3.0, 3))))
        assertEquals(listOf(ex("A", n(1.0, 1), n(3.0, 3)), ex("B", n(2.0, 2))), Lifts.parse(Lifts.format(listOf(w))).single().exercises)
    }

    @Test fun `finishing drops what has no set and ends a forgotten workout at its last one`() {
        val w = Workout(1_000, day, listOf(ex("A", n(1.0, 1).copy(at = 2_000)), ex("B")))
        assertEquals(w.copy(exercises = w.exercises.take(1), end = 2_600), Lifts.finished(w, now = 2_600))
        assertEquals("hours later", 2_000L, Lifts.finished(w, now = 40_000)?.end)
        assertNull(Lifts.finished(w.copy(exercises = listOf(ex("B"))), now = 2_600))
    }

    @Test fun `the last five reps before failure count as effective`() {
        assertEquals("to failure", 5, Lifts.effective(Lift(Kind.Failure, 60.0, 12)))
        assertEquals("a short set only has its own", 3, Lifts.effective(Lift(Kind.Failure, 120.0, 3)))
        assertEquals(3, Lifts.effective(Lift(Kind.Normal, 80.0, 8, rir = 2)))
        assertEquals(5, Lifts.effective(Lift(Kind.Normal, 80.0, 8, rir = 0)))
        assertEquals("far from failure", 0, Lifts.effective(Lift(Kind.Normal, 80.0, 8, rir = 5)))
        assertEquals("a warm-up never", 0, Lifts.effective(Lift(Kind.Warmup, 40.0, 12, rir = 1)))
        assertNull("not said how many were left", Lifts.effective(n(80.0, 8)))
    }

    @Test fun `the reps left and the plan survive saving, an old log has neither`() {
        val planned = Exercise("Bank", listOf(Lift(Kind.Normal, 80.0, 8, 500, rir = 2)), Plan(4, 8, 150))
        val w = listOf(workout(0, planned, ex("Dips", n(0.0, 12))))
        assertEquals(w, Lifts.parse(Lifts.format(w)))
        val old = """[{"start":5,"date":"2026-03-01","end":9,"exercises":[{"name":"Bank","sets":[{"type":"Normal","kg":80,"reps":8,"at":7}]}]}]"""
        assertEquals(listOf(Exercise("Bank", listOf(n(80.0, 8).copy(at = 7)))), Lifts.parse(old).single().exercises)
    }

    @Test fun `with a plan its reps are the top, so five reps go up instead of down`() {
        val five = { reps: Int -> listOf(workout(3, Exercise("Kniebeuge", listOf(n(100.0, reps)), Plan(5, 5, 180)))) }
        assertEquals(Advice(Move.Up, 105.0, 4, Why.TopReps), Lifts.advice(five(5), "Kniebeuge", emptyMap(), null, null))
        assertEquals(Advice(Move.Reps, 100.0, 5, Why.InRange), Lifts.advice(five(4), "Kniebeuge", emptyMap(), null, null))
        assertEquals(Advice(Move.Down, 90.0, 5, Why.Failed), Lifts.advice(five(2), "Kniebeuge", emptyMap(), null, null))
        assertEquals("never past the plan", 5, Lifts.advice(five(12), "Kniebeuge", emptyMap(), null, null)?.reps)
        val now = Workout(9_000, day, listOf(Exercise("Kniebeuge", emptyList(), Plan(3, 10, 90))))
        assertEquals("today's plan is what counts", Move.Down, Lifts.advice(five(5) + now, "Kniebeuge", emptyMap(), null, null)?.move)
    }
}
