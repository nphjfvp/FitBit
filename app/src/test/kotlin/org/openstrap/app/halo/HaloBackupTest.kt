package org.openstrap.app.halo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.time.LocalDate

class HaloBackupTest {
    private val day = LocalDate.of(2026, 3, 18)

    private fun workout(start: Long, kg: Double) =
        Lifts.Workout(start, day, listOf(Lifts.Exercise("Bankdrücken", listOf(Lifts.Lift(Lifts.Kind.Normal, kg, 8)))), start + 100)

    @Test fun `an empty phone gets everything back but the key`() {
        val stored = mapOf(
            "lifts" to Lifts.format(listOf(workout(1_000, 80.0))), "med_dose" to 50, "find_phone" to true, "coach_key" to "sealed",
        )
        val json = HaloBackup.toJson(stored)
        assertFalse(json.has("coach_key"))
        assertEquals(stored - "coach_key", HaloBackup.restored(emptyMap(), JSONObject(json.toString())))
    }

    @Test fun `logs are joined, and restoring twice changes nothing`() {
        val both = MedPlan.Intake(500, MedPlan.Kind.Elvanse, 50)
        val here = mapOf<String, Any>(
            "lifts" to Lifts.format(listOf(workout(5_000, 90.0))),
            "med_log" to MedPlan.format(listOf(both, MedPlan.Intake(900, MedPlan.Kind.Caffeine, 0))),
            "blood" to Blood.format(listOf(Blood.Value(day, "TSH", 2.0, "mU/l"))),
            "med_dose" to 30,
        )
        val backup = HaloBackup.toJson(
            mapOf(
                // The second one was corrected here since the backup.
                "lifts" to Lifts.format(listOf(workout(1_000, 80.0), workout(5_000, 85.0))),
                "med_log" to MedPlan.format(listOf(MedPlan.Intake(100, MedPlan.Kind.Elvanse, 50), both)),
                "blood" to Blood.format(listOf(Blood.Value(day, "tsh", 9.0, "mU/l"), Blood.Value(day, "Ferritin", 40.0, "ng/ml"))),
                "med_dose" to 70,
            ),
        )
        val out = HaloBackup.restored(here, backup)
        assertEquals(listOf(workout(1_000, 80.0), workout(5_000, 90.0)), Lifts.parse(out["lifts"] as String))
        assertEquals(listOf(100L, 500L, 900L), MedPlan.parse(out["med_log"] as String).map { it.at })
        assertEquals(listOf("Ferritin" to 40.0, "TSH" to 2.0), Blood.parse(out["blood"] as String).map { it.name to it.value })
        assertFalse("the dose set here stays", "med_dose" in out)
        assertEquals(emptyMap<String, Any>(), HaloBackup.restored(here + out, backup))
    }

    @Test fun `routines made since the backup stay, those of the backup come beside them`() {
        val r = { id: Long, name: String -> Routines.Routine(id, name, emptyList()) }
        val backup = HaloBackup.toJson(mapOf("routines" to Routines.format(listOf(r(1, "Push"), r(2, "Pull")))))
        val out = HaloBackup.restored(mapOf("routines" to Routines.format(listOf(r(2, "Pull neu")))), backup)
        assertEquals(listOf(r(1, "Push"), r(2, "Pull neu")), Routines.parse(out["routines"] as String))
    }

    @Test fun `diary days of both come together, a day in both stays as it is here`() {
        val e = { back: Long, mood: Int -> Diary.Entry(day.minusDays(back), mood) }
        val backup = HaloBackup.toJson(mapOf("diary" to Diary.format(listOf(e(3, 2), e(1, 2))), "diary_tags" to "Sauna"))
        val out = HaloBackup.restored(mapOf("diary" to Diary.format(listOf(e(1, 5), e(0, 4)))), backup)
        assertEquals(listOf(e(3, 2), e(1, 5), e(0, 4)), Diary.parse(out["diary"] as String))
        assertEquals("Sauna", out["diary_tags"])
    }

    @Test fun `a value of the wrong type is skipped`() =
        assertEquals(emptyMap<String, Any>(), HaloBackup.restored(emptyMap(), JSONObject("""{"med_dose":"viel","lifts":3,"coach_key":"x"}""")))

    /** A new setting must be put in the backup or left out of it on purpose. */
    @Test fun `every key is known to the backup`() {
        val source = File(System.getProperty("openstrap.srcRoot") ?: "src/main", "kotlin/org/openstrap/app/halo/HaloSettings.kt").readText()
        val names = { kind: String -> Regex("""[^.]$kind\((?:"(\w+)"|HaloBackup\.(\w+))\)""").findAll(source).map { m -> m.groupValues[1].ifEmpty { m.groupValues[2].lowercase() } }.toSet() }
        val left = HaloBackup.LEFT_OUT
        assertEquals(HaloBackup.TEXTS, names("stringPreferencesKey") - left)
        assertEquals(HaloBackup.NUMBERS, names("intPreferencesKey") - left)
        assertEquals(HaloBackup.SWITCHES, names("booleanPreferencesKey") - left)
    }
}
