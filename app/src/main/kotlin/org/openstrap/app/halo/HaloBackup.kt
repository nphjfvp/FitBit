package org.openstrap.app.halo

import org.json.JSONObject

/**
 * What a backup carries of [HaloSettings], by its keys. Left out: the coach's API key (only this phone's keystore opens
 * it), the places of the gym and home, the visits and whether the phone's own places are kept (they need a permission
 * given on this phone), the strap's alarm slot and what was already told today.
 */
object HaloBackup {
    const val LIFTS = "lifts"
    const val BLOOD = "blood"
    const val MED_LOG = "med_log"
    const val MUSCLES = "muscles"
    const val MANDARIN = "mandarin"
    const val ROUTINES = "routines"
    const val DIARY = "diary"
    val TEXTS = setOf(
        LIFTS, BLOOD, MED_LOG, MUSCLES, MANDARIN, ROUTINES, DIARY, "diary_tags", "smart_alarm", "time_buzz", "health_marks",
        "coach_provider", "coach_model", "coach_history", "coach_notes", "mandarin_path", "breath_feel",
    )
    val NUMBERS = setOf("workout_threshold", "med_dose", "med_max", "lifts_rest", "mandarin_new")
    val SWITCHES = setOf("move_reminder", "find_phone", "morning_tip")
    val LEFT_OUT = setOf("coach_key", "gym", "gym_visits", "moves", "backup_alarm_index", "morning_sent", "home", "mandarin_quiz")

    private fun carries(key: String, value: Any?) = when (value) {
        is String -> key in TEXTS
        is Int -> key in NUMBERS
        is Boolean -> key in SWITCHES
        else -> false
    }

    fun toJson(stored: Map<String, Any>): JSONObject =
        stored.filter { (k, v) -> carries(k, v) }.entries.fold(JSONObject()) { o, (k, v) -> o.put(k, v) }

    /**
     * What restoring [backup] changes: the logs are joined with what is [stored], which wins where both have an entry; of
     * the rest, only what was never set here. A key of the wrong type is skipped.
     */
    fun restored(stored: Map<String, Any>, backup: JSONObject): Map<String, Any> = buildMap {
        for (key in backup.keys()) {
            val saved = backup.get(key)
            if (!carries(key, saved)) continue
            val here = stored[key]
            val value = if (here is String && saved is String) joined(key, here, saved) else saved.takeIf { here == null }
            if (value != null && value != here) put(key, value)
        }
    }

    /** The log [key] as [here] and [saved] have it together, or null when it isn't a log. */
    private fun joined(key: String, here: String, saved: String): String? = when (key) {
        LIFTS -> {
            val old = Lifts.parse(here)
            val starts = old.map { it.start }.toSet()
            Lifts.format(Lifts.parse(saved).filter { it.start !in starts }.fold(old, Lifts::place))
        }
        BLOOD -> Blood.format(Blood.merge(Blood.parse(saved), Blood.parse(here)))
        MED_LOG -> MedPlan.format((MedPlan.parse(here) + MedPlan.parse(saved)).distinct().sortedBy { it.at })
        MUSCLES -> Muscles.format(Muscles.parse(saved) + Muscles.parse(here))
        MANDARIN -> Mandarin.format(Mandarin.join(Mandarin.parse(here), Mandarin.parse(saved)))
        ROUTINES -> Routines.format((Routines.parse(here) + Routines.parse(saved)).distinctBy { it.id }.sortedBy { it.id })
        DIARY -> Diary.format((Diary.parse(here) + Diary.parse(saved)).distinctBy { it.day }.sortedBy { it.day })
        else -> null
    }
}
