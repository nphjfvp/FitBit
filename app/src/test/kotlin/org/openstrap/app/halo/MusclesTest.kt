package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openstrap.app.halo.Lifts.Exercise
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.halo.Lifts.Lift
import org.openstrap.app.halo.Lifts.Workout
import org.openstrap.app.halo.Muscles.Muscle
import java.io.File
import java.time.LocalDate

class MusclesTest {
    private val day = LocalDate.of(2026, 3, 18)

    @Test fun `names in German and English find their muscle`() {
        val cases = mapOf(
            "Bankdrücken" to Muscle.Chest, "Kurzhantel-Schrägbankdrücken" to Muscle.Chest, "Enges Bankdrücken" to Muscle.Triceps,
            "Butterfly" to Muscle.Chest, "Reverse Butterfly" to Muscle.Shoulders, "Latzug zur Brust" to Muscle.Back,
            "Latzug breiter Griff am Kabelturm" to Muscle.Back, "Aufrechtes Rudern" to Muscle.Shoulders, "Barbell Row" to Muscle.Back,
            "Narrow Grip Bench Press" to Muscle.Chest, "Beinbeuger sitzend" to Muscle.Hamstrings, "Lying Leg Curl" to Muscle.Hamstrings,
            "Hammercurls" to Muscle.Biceps, "Rumänisches Kreuzheben" to Muscle.Hamstrings, "Kreuzheben" to Muscle.Back,
            "Trizepsdrücken über Kopf" to Muscle.Triceps, "Beinheben hängend" to Muscle.Core, "Beinstrecker" to Muscle.Quads,
            "Hip Thrust" to Muscle.Glutes, "Wadenheben stehend" to Muscle.Calves, "Seitheben am Kabel" to Muscle.Shoulders,
        )
        assertEquals(cases, cases.mapValues { Muscles.trained(it.key)?.main })
        assertNull(Muscles.trained("Zirkel"))
    }

    @Test fun `every exercise the app suggests has a muscle`() {
        val strings = File(System.getProperty("openstrap.srcRoot") ?: "src/main", "res/values/strings_halo.xml").readText()
        val names = Regex("name=\"halo_exercises\">([^<]+)<").find(strings)!!.groupValues[1].split(", ")
        assertEquals(emptyList<String>(), names.filter { Muscles.trained(it) == null })
    }

    @Test fun `what the user picked wins`() {
        val own = mapOf("bankdrücken" to Muscle.Triceps)
        assertEquals(Muscle.Triceps, Muscles.trained("Bankdrücken", own)?.main)
        assertEquals(own, Muscles.parse(Muscles.format(own)))
        assertEquals(emptyMap<String, Muscle>(), Muscles.parse("{\"a\":\"Tail\"}"))
        assertEquals(emptyMap<String, Muscle>(), Muscles.parse("broken"))
    }

    @Test fun `working sets count, half for a muscle that helps`() {
        val w = Workout(
            1, day,
            listOf(
                Exercise("Bankdrücken", listOf(Lift(Kind.Warmup, 40.0, 12), Lift(Kind.Normal, 80.0, 8), Lift(Kind.Failure, 80.0, 7))),
                Exercise("Trizepsdrücken", listOf(Lift(Kind.Normal, 30.0, 12))),
                Exercise("Zirkel", listOf(Lift(Kind.Normal, 0.0, 12))),
            ),
            end = 2,
        )
        val sets = Muscles.sets(listOf(w, w.copy(date = day.minusDays(8))), day.minusDays(6)..day)
        assertEquals(Muscle.entries.toSet(), sets.keys)
        assertEquals(2.0, sets.getValue(Muscle.Chest), 0.0)
        assertEquals(2.0, sets.getValue(Muscle.Triceps), 0.0)
        assertEquals(1.0, sets.getValue(Muscle.Shoulders), 0.0)
        assertEquals(0.0, sets.getValue(Muscle.Quads), 0.0)
    }

    @Test fun `the short ones are those with under half the weekly sets`() {
        val w = Workout(3, day.minusDays(6), listOf(Exercise("Beinpresse", List(6) { Lift(Kind.Normal, 100.0, 10) })), end = 4)
        // Six for the quads, three for the glutes that help.
        val none = Muscle.entries - Muscle.Quads - Muscle.Glutes
        assertEquals("fewest first", none + Muscle.Glutes, Muscles.short(Muscles.weekly(listOf(w), day, weeks = 1)))
        assertEquals("half as many over two", none + Muscle.Glutes + Muscle.Quads, Muscles.short(Muscles.weekly(listOf(w), day, weeks = 2)))
    }

    @Test fun `effective reps count for the main muscle and half for a helper, sets without reps left don't`() {
        val sets = listOf(Lifts.Lift(Lifts.Kind.Failure, 80.0, 8), Lifts.Lift(Lifts.Kind.Normal, 80.0, 8, rir = 3), Lifts.Lift(Lifts.Kind.Normal, 80.0, 8))
        val day = java.time.LocalDate.of(2026, 3, 18)
        val w = Lifts.Workout(0, day, listOf(Lifts.Exercise("Bankdrücken", sets)), end = 9)
        val got = Muscles.weekly(listOf(w), day, 1, count = Muscles.EFFECTIVE)
        assertEquals(7.0, got.getValue(Muscles.Muscle.Chest), 0.0)
        assertEquals(3.5, got.getValue(Muscles.Muscle.Triceps), 0.0)
        assertEquals("still sets by default", 3.0, Muscles.weekly(listOf(w), day, 1).getValue(Muscles.Muscle.Chest), 0.0)
    }
}
