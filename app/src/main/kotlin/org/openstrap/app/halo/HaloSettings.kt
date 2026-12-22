package org.openstrap.app.halo

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.time.LocalDate

private val Context.haloStore by preferencesDataStore(name = "halo")

/** Where the gym or home is. */
data class GymPlace(val latitude: Double, val longitude: Double)

/**
 * Halo's own settings, in their own DataStore beside unstrap's. A new key also goes into [HaloBackup].
 */
// One getter and setter per Halo setting.
@Suppress("TooManyFunctions")
class HaloSettings(context: Context) {
    private val store = context.haloStore

    /** The settings and logs for a backup ([HaloBackup]). */
    suspend fun backup(): JSONObject = HaloBackup.toJson(store.data.first().asMap().mapKeys { it.key.name })

    /** Restores a [backup], without losing anything entered here since. Returns how many settings changed. */
    suspend fun restore(backup: JSONObject): Int {
        var written = 0
        store.edit { p ->
            val changed = HaloBackup.restored(p.asMap().mapKeys { it.key.name }, backup)
            for ((name, v) in changed) when (v) {
                is Int -> p[intPreferencesKey(name)] = v
                is Boolean -> p[booleanPreferencesKey(name)] = v
                is String -> p[stringPreferencesKey(name)] = v
            }
            written = changed.size
        }
        return written
    }

    private fun <T> read(f: (Preferences) -> T): Flow<T> = store.data.map(f).distinctUntilChanged()

    private val smartAlarmKey = stringPreferencesKey("smart_alarm")
    private val timeBuzzKey = stringPreferencesKey("time_buzz")
    private val thresholdKey = intPreferencesKey("workout_threshold")
    private val gymKey = stringPreferencesKey("gym")
    private val homeKey = stringPreferencesKey("home")
    private val mandarinKey = stringPreferencesKey(HaloBackup.MANDARIN)
    private val mandarinQuizKey = intPreferencesKey("mandarin_quiz")
    private val mandarinNewKey = intPreferencesKey("mandarin_new")
    private val mandarinPathKey = stringPreferencesKey("mandarin_path")
    private val breathFeelKey = stringPreferencesKey("breath_feel")
    private val diaryKey = stringPreferencesKey(HaloBackup.DIARY)
    private val diaryTagsKey = stringPreferencesKey("diary_tags")
    private val visitsKey = stringPreferencesKey("gym_visits")
    private val movesKey = booleanPreferencesKey("moves")
    private val backupIndexKey = intPreferencesKey("backup_alarm_index")
    private val moveKey = booleanPreferencesKey("move_reminder")
    private val findPhoneKey = booleanPreferencesKey("find_phone")
    private val morningKey = booleanPreferencesKey("morning_tip")
    private val morningSentKey = intPreferencesKey("morning_sent")
    private val healthMarksKey = stringPreferencesKey("health_marks")
    private val medLogKey = stringPreferencesKey(HaloBackup.MED_LOG)
    private val medDoseKey = intPreferencesKey("med_dose")
    private val medMaxKey = intPreferencesKey("med_max")
    private val coachProviderKey = stringPreferencesKey("coach_provider")
    private val coachModelKey = stringPreferencesKey("coach_model")
    private val coachKeyKey = stringPreferencesKey("coach_key")
    private val coachHistoryKey = stringPreferencesKey("coach_history")
    private val coachNotesKey = stringPreferencesKey("coach_notes")
    private val bloodKey = stringPreferencesKey(HaloBackup.BLOOD)
    private val liftsKey = stringPreferencesKey(HaloBackup.LIFTS)
    private val restKey = intPreferencesKey("lifts_rest")
    private val musclesKey = stringPreferencesKey(HaloBackup.MUSCLES)
    private val routinesKey = stringPreferencesKey(HaloBackup.ROUTINES)

    val coachProvider: Flow<Coach.Provider> =
        read { p -> Coach.Provider.entries.firstOrNull { it.name == p[coachProviderKey] } ?: Coach.Provider.Venice }

    /** The model the coach talks to, or null before one is picked. */
    val coachModel: Flow<String?> = read { it[coachModelKey] }

    /** The API key, opened from the keystore; null when none is set or it can't be opened. */
    val coachKey: Flow<String?> = read { p -> p[coachKeyKey]?.let(SecretBox::open) }

    /** Switches provider; a key and model belong to one provider, so both go. */
    suspend fun setCoachProvider(p: Coach.Provider) {
        store.edit {
            it[coachProviderKey] = p.name
            it.remove(coachModelKey)
            it.remove(coachKeyKey)
        }
    }

    suspend fun setCoachModel(id: String) {
        store.edit { it[coachModelKey] = id }
    }

    suspend fun setCoachKey(key: String?) {
        store.edit { if (key.isNullOrBlank()) it.remove(coachKeyKey) else it[coachKeyKey] = SecretBox.seal(key.trim()) }
    }

    val coachHistory: Flow<List<Coach.Msg>> = read { Coach.historyOf(it[coachHistoryKey]) }

    suspend fun setCoachHistory(h: List<Coach.Msg>) {
        store.edit { it[coachHistoryKey] = Coach.historyJson(h.takeLast(COACH_KEPT)) }
    }

    /** What the coach keeps in mind about the user, a line each. */
    val coachNotes: Flow<String> = read { it[coachNotesKey].orEmpty() }

    suspend fun setCoachNotes(text: String) {
        store.edit { it[coachNotesKey] = text.trim() }
    }

    suspend fun addCoachNote(line: String) {
        store.edit { p ->
            p[coachNotesKey] = (p[coachNotesKey].orEmpty().lines() + line.trim()).filter { it.isNotBlank() }.joinToString("\n")
        }
    }

    /** The gym log ([Lifts.Workout]), oldest first. */
    // shortcut: the whole log is one JSON value rewritten on each set, fine for a few years of workouts; move to Room past that.
    val lifts: Flow<List<Lifts.Workout>> = read { Lifts.parse(it[liftsKey]) }

    /** Begins [w], unless one is under way already. */
    suspend fun startWorkout(w: Lifts.Workout) = editLifts { all -> if (all.any { it.end == null }) all else all + w }

    /** Adds a workout read from another app ([Lifts.place]). */
    suspend fun importWorkout(w: Lifts.Workout) = editLifts { all -> Lifts.place(all, w) }

    /** Changes the workout begun at [start] as it's stored now, so two quick changes never undo each other; null removes it. */
    suspend fun editWorkout(start: Long, change: (Lifts.Workout) -> Lifts.Workout?) =
        editLifts { all -> all.mapNotNull { if (it.start == start) change(it) else it } }

    suspend fun removeWorkout(start: Long) = editWorkout(start) { null }

    suspend fun renameExercise(from: String, to: String) = editLifts { all -> Lifts.rename(all, from, to) }

    /** The routines ([Routines.Routine]), oldest first. */
    val routines: Flow<List<Routines.Routine>> = read { Routines.parse(it[routinesKey]) }

    suspend fun addRoutine(r: Routines.Routine) = editRoutines { it + r }

    /** Changes the routine [id] as it's stored now; null removes it. */
    suspend fun editRoutine(id: Long, change: (Routines.Routine) -> Routines.Routine?) =
        editRoutines { all -> all.mapNotNull { if (it.id == id) change(it) else it } }

    private suspend fun editRoutines(change: (List<Routines.Routine>) -> List<Routines.Routine>) {
        store.edit { p -> p[routinesKey] = Routines.format(change(Routines.parse(p[routinesKey]))) }
    }

    /** Seconds of rest after a set until the strap buzzes, where the exercise has none of its own; 0 for no buzz. */
    val restSeconds: Flow<Int> = read { it[restKey] ?: DEFAULT_REST_S }

    suspend fun setRestSeconds(s: Int) {
        store.edit { it[restKey] = s }
    }

    /** The muscle the user picked for an exercise, by its name in lower case, where [Muscles] reads it wrong or not at all. */
    val muscles: Flow<Map<String, Muscles.Muscle>> = read { Muscles.parse(it[musclesKey]) }

    suspend fun setMuscle(exercise: String, m: Muscles.Muscle) {
        store.edit { p -> p[musclesKey] = Muscles.format(Muscles.parse(p[musclesKey]) + (exercise.trim().lowercase() to m)) }
    }

    private suspend fun editLifts(change: (List<Lifts.Workout>) -> List<Lifts.Workout>) {
        store.edit { p -> p[liftsKey] = Lifts.format(change(Lifts.parse(p[liftsKey]))) }
    }

    /** Blood values from lab reports ([Blood.Value]), oldest first, all of them. */
    val blood: Flow<List<Blood.Value>> = read { Blood.parse(it[bloodKey]) }

    suspend fun addBlood(values: List<Blood.Value>) {
        store.edit { p -> p[bloodKey] = Blood.format(Blood.merge(Blood.parse(p[bloodKey]), values)) }
    }

    suspend fun removeBlood(v: Blood.Value) {
        store.edit { p -> p[bloodKey] = Blood.format(Blood.parse(p[bloodKey]) - v) }
    }

    /** What was taken ([MedPlan.Intake]), the last [MED_DAYS] days, oldest first. */
    val medLog: Flow<List<MedPlan.Intake>> = read { MedPlan.parse(it[medLogKey]) }

    suspend fun addIntake(i: MedPlan.Intake) = editLog { (it + i).filter { e -> e.at >= i.at - MED_DAYS * DAY_S }.sortedBy { e -> e.at } }

    suspend fun removeIntake(i: MedPlan.Intake) = editLog { it - i }

    private suspend fun editLog(change: (List<MedPlan.Intake>) -> List<MedPlan.Intake>) {
        store.edit { p -> p[medLogKey] = MedPlan.format(change(MedPlan.parse(p[medLogKey]))) }
    }

    /** One full Elvanse dose in mg, as the doctor set it. */
    val medDose: Flow<Int> = read { it[medDoseKey] ?: DEFAULT_DOSE }

    suspend fun setMedDose(mg: Int) {
        store.edit { it[medDoseKey] = mg }
    }

    /** The day's most in mg, as the doctor allows; null for none set. */
    val medMax: Flow<Int?> = read { it[medMaxKey] }

    suspend fun setMedMax(mg: Int?) {
        store.edit { if (mg != null) it[medMaxKey] = mg else it.remove(medMaxKey) }
    }

    /** What each health-check warning turned out to be, by the morning's local midnight ([HealthCheck.Mark]). */
    val healthMarks: Flow<Map<Long, HealthCheck.Mark>> = read { marksOf(it[healthMarksKey]) }

    suspend fun markHealth(day: Long, mark: HealthCheck.Mark) {
        store.edit { p ->
            val marks = marksOf(p[healthMarksKey]) + (day to mark)
            p[healthMarksKey] = JSONObject(marks.entries.associate { it.key.toString() to it.value.name }).toString()
        }
    }

    private fun marksOf(json: String?): Map<Long, HealthCheck.Mark> {
        val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().mapNotNull { k ->
            val mark = HealthCheck.Mark.entries.firstOrNull { it.name == o.optString(k) }
            k.toLongOrNull()?.let { day -> mark?.let { day to it } }
        }.toMap()
    }

    /** The movement reminder ([MoveReminder]). */
    val moveReminder: Flow<Boolean> = read { it[moveKey] ?: false }

    suspend fun setMoveReminder(on: Boolean) {
        store.edit { it[moveKey] = on }
    }

    /** Find my phone by taking the strap off and on twice ([WearGesture]). */
    val findPhone: Flow<Boolean> = read { it[findPhoneKey] ?: false }

    suspend fun setFindPhone(on: Boolean) {
        store.edit { it[findPhoneKey] = on }
    }

    /** The notification with [Morning]'s advice, on unless turned off. */
    val morningTip: Flow<Boolean> = read { it[morningKey] ?: true }

    suspend fun setMorningTip(on: Boolean) {
        store.edit { it[morningKey] = on }
    }

    /** The day the morning's notification last came, as its epoch day. */
    val morningSent: Flow<Int?> = read { it[morningSentKey] }

    suspend fun setMorningSent(day: Int) {
        store.edit { it[morningSentKey] = day }
    }

    val smartAlarm: Flow<SmartAlarmConfig> = read { p -> p[smartAlarmKey]?.let(::smartAlarmOf) ?: SmartAlarmConfig() }

    suspend fun setSmartAlarm(c: SmartAlarmConfig) {
        store.edit { it[smartAlarmKey] = jsonOf(c) }
    }

    val timeBuzz: Flow<TimeBuzzConfig> = read { p -> p[timeBuzzKey]?.let(::timeBuzzOf) ?: TimeBuzzConfig() }

    suspend fun setTimeBuzz(c: TimeBuzzConfig) {
        store.edit { it[timeBuzzKey] = jsonOf(c) }
    }

    /** A manual heart rate (bpm) from which a stretch counts as a workout; null keeps the reserve rule. */
    val workoutThreshold: Flow<Int?> = read { it[thresholdKey] }

    suspend fun setWorkoutThreshold(bpm: Int?) {
        store.edit { if (bpm != null) it[thresholdKey] = bpm else it.remove(thresholdKey) }
    }

    val gym: Flow<GymPlace?> = read { placeOf(it[gymKey]) }

    /** Home, the only place a learning time runs at ([MandarinCoach]). */
    val home: Flow<GymPlace?> = read { placeOf(it[homeKey]) }

    suspend fun setHome(h: GymPlace?) {
        store.edit { if (h != null) it[homeKey] = "${h.latitude},${h.longitude}" else it.remove(homeKey) }
    }

    /** What is known of each phrase and word, by its characters. */
    val mandarin: Flow<Map<String, Mandarin.Known>> = read { Mandarin.parse(it[mandarinKey]) }

    suspend fun heard(hanzi: String, day: LocalDate) = editKnown(hanzi) { it.heardOn(day) }

    suspend fun answered(hanzi: String, right: Boolean, day: LocalDate) = editKnown(hanzi) { it.answered(right, day) }

    private suspend fun editKnown(hanzi: String, change: (Mandarin.Known) -> Mandarin.Known) {
        store.edit { p ->
            val known = Mandarin.parse(p[mandarinKey])
            p[mandarinKey] = Mandarin.format(known + (hanzi to change(known[hanzi] ?: Mandarin.Known())))
        }
    }

    /** How many new words a day brings. */
    val mandarinNew: Flow<Int> = read { it[mandarinNewKey] ?: DEFAULT_NEW }

    suspend fun setMandarinNew(n: Int) {
        store.edit { it[mandarinNewKey] = n }
    }

    /** Where new words come from. */
    val mandarinPath: Flow<Mandarin.Path> =
        read { p -> Mandarin.Path.entries.firstOrNull { it.name == p[mandarinPathKey] } ?: Mandarin.Path.Talk }

    suspend fun setMandarinPath(path: Mandarin.Path) {
        store.edit { it[mandarinPathKey] = path.name }
    }

    /** How the strap leads the breathing. */
    val breathFeel: Flow<Breathing.Feel> =
        read { p -> Breathing.Feel.entries.firstOrNull { it.name == p[breathFeelKey] } ?: Breathing.Feel.Soft }

    suspend fun setBreathFeel(feel: Breathing.Feel) {
        store.edit { it[breathFeelKey] = feel.name }
    }

    /** The day whose quiz was last done or told about, as its epoch day. */
    val mandarinQuiz: Flow<Int?> = read { it[mandarinQuizKey] }

    suspend fun setMandarinQuiz(day: LocalDate) {
        store.edit { it[mandarinQuizKey] = day.toEpochDay().toInt() }
    }

    /** The diary ([Diary.Entry]), oldest first. */
    val diary: Flow<List<Diary.Entry>> = read { Diary.parse(it[diaryKey]) }

    suspend fun editDiary(change: (List<Diary.Entry>) -> List<Diary.Entry>) {
        store.edit { p -> p[diaryKey] = Diary.format(change(Diary.parse(p[diaryKey]))) }
    }

    /** What the diary asks each day; null until the user changed it. */
    val diaryTags: Flow<List<String>?> = read { p -> p[diaryTagsKey]?.lines()?.filter { it.isNotEmpty() } }

    suspend fun setDiaryTags(tags: List<String>) {
        store.edit { it[diaryTagsKey] = tags.joinToString("\n") }
    }

    suspend fun setGym(g: GymPlace?) {
        store.edit { if (g != null) it[gymKey] = "${g.latitude},${g.longitude}" else { it.remove(gymKey); it.remove(visitsKey) } }
    }

    /** Whether the phone keeps where it was, to tell everyday sport from a workout ([PhoneMoves]). */
    val moves: Flow<Boolean> = read { it[movesKey] == true }

    suspend fun setMoves(on: Boolean) {
        store.edit { it[movesKey] = on }
    }

    /** Visits to the gym (epoch seconds), the last [VISIT_DAYS] days; an open visit ends at Long.MAX_VALUE. */
    val gymVisits: Flow<List<LongRange>> = read { p -> visitsOf(p[visitsKey]) }

    suspend fun gymEntered(at: Long) = editVisits(at) { visits ->
        if (visits.lastOrNull()?.last == Long.MAX_VALUE) visits else visits + listOf(at..Long.MAX_VALUE)
    }

    suspend fun gymLeft(at: Long) = editVisits(at) { visits ->
        val open = visits.lastOrNull()?.takeIf { it.last == Long.MAX_VALUE } ?: return@editVisits visits
        visits.dropLast(1) + listOf(open.first..at)
    }

    private suspend fun editVisits(now: Long, change: (List<LongRange>) -> List<LongRange>) {
        store.edit { p ->
            val kept = change(visitsOf(p[visitsKey])).filter { it.last >= now - VISIT_DAYS * DAY_S }
            p[visitsKey] = kept.joinToString(";") { "${it.first}-${if (it.last == Long.MAX_VALUE) "" else it.last}" }
        }
    }

    /** The strap alarm slot Halo wrote as the smart alarm's backup, so it can take it away again. */
    val backupAlarmIndex: Flow<Int?> = read { it[backupIndexKey] }

    suspend fun setBackupAlarmIndex(i: Int?) {
        store.edit { if (i != null) it[backupIndexKey] = i else it.remove(backupIndexKey) }
    }

    private companion object {
        const val VISIT_DAYS = 14
        const val MED_DAYS = 120
        const val COACH_KEPT = 60
        const val DEFAULT_DOSE = 30
        const val DEFAULT_NEW = 5
        const val DEFAULT_REST_S = 90
        const val DAY_S = 86_400L

        fun placeOf(raw: String?): GymPlace? =
            raw?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { GymPlace(it[0], it[1]) }

        fun visitsOf(raw: String?): List<LongRange> = raw.orEmpty().split(';').mapNotNull { v ->
            val parts = v.split('-')
            val start = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            start..(parts.getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE)
        }

        fun jsonOf(c: SmartAlarmConfig): String = JSONObject()
            .put("enabled", c.enabled).put("mode", c.mode.name).put("hour", c.hour).put("minute", c.minute)
            .put("sleepMinutes", c.sleepMinutes).put("windowMinutes", c.windowMinutes).put("days", c.days)
            .put("latestOn", c.latestOn).put("latestHour", c.latestHour).put("latestMinute", c.latestMinute)
            .toString()

        fun smartAlarmOf(raw: String): SmartAlarmConfig = SmartAlarmConfig().let { d ->
            val j = runCatching { JSONObject(raw) }.getOrNull() ?: return@let d
            SmartAlarmConfig(
                enabled = j.optBoolean("enabled", d.enabled),
                mode = runCatching { SmartAlarmConfig.Mode.valueOf(j.optString("mode")) }.getOrDefault(d.mode),
                hour = j.optInt("hour", d.hour), minute = j.optInt("minute", d.minute),
                sleepMinutes = j.optInt("sleepMinutes", d.sleepMinutes), windowMinutes = j.optInt("windowMinutes", d.windowMinutes),
                days = j.optInt("days", d.days), latestOn = j.optBoolean("latestOn", d.latestOn),
                latestHour = j.optInt("latestHour", d.latestHour), latestMinute = j.optInt("latestMinute", d.latestMinute),
            )
        }

        fun jsonOf(c: TimeBuzzConfig): String = JSONObject()
            .put("enabled", c.enabled).put("fromHour", c.fromHour).put("toHour", c.toHour).put("everyMinutes", c.everyMinutes)
            .toString()

        fun timeBuzzOf(raw: String): TimeBuzzConfig = TimeBuzzConfig().let { d ->
            val j = runCatching { JSONObject(raw) }.getOrNull() ?: return@let d
            TimeBuzzConfig(
                enabled = j.optBoolean("enabled", d.enabled), fromHour = j.optInt("fromHour", d.fromHour),
                toHour = j.optInt("toHour", d.toHour), everyMinutes = j.optInt("everyMinutes", d.everyMinutes),
            )
        }
    }
}
