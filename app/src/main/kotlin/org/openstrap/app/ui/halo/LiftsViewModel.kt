package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Muscles
import org.openstrap.app.halo.Routines
import java.time.Clock
import java.time.LocalDate
import kotlin.math.roundToInt

/** What the advice reads from the strap: hours asleep by the morning's date, and today's readiness. */
data class LiftsData(val slept: Map<LocalDate, Double> = emptyMap(), val readiness: Int? = null)

/** What the gym log asks of the strap. */
class LiftsStrap(
    val data: suspend () -> LiftsData = { LiftsData() },
    /** The heart rates between two epoch seconds. */
    val beats: suspend (Long, Long) -> List<Int> = { _, _ -> emptyList() },
    /** Buzzes in so many seconds, in place of a buzz still to come; 0 for none. */
    val rest: (Int) -> Unit = {},
    /** Records a strength workout begun at an epoch second ([org.openstrap.app.halo.GymRecording]). */
    val record: suspend (Long) -> Unit = {},
    /** Ends that recording: kept, or deleted with the log's workout. */
    val stop: suspend (at: Long, keep: Boolean) -> Unit = { _, _ -> },
)

/** A workout's heart rate in bpm. */
data class Pulse(val mean: Int, val top: Int)

/**
 * The gym log: a workout set by set, the rest between them, the next weight per exercise, imports from screenshots and
 * the history. A workout is named by its start and an exercise by its name, so an action never hits the wrong one when
 * the list changed meanwhile.
 */
@Suppress("TooManyFunctions") // One page's actions on one log.
class LiftsViewModel(
    private val settings: HaloSettings,
    private val agent: CoachAgent,
    /** What the model is asked about screenshots (R.string.halo_lifts_prompt). */
    private val prompt: String,
    private val strap: LiftsStrap = LiftsStrap(),
    private val clock: Clock = Clock.systemDefaultZone(),
    private val work: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Every workout, oldest first; null until it's read. */
    val log: StateFlow<List<Lifts.Workout>?> = settings.lifts.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The workout under way, if one is. */
    val active: StateFlow<Lifts.Workout?> =
        settings.lifts.map { l -> l.lastOrNull { it.end == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The muscle picked for an exercise, by its name in lower case. */
    val muscles: StateFlow<Map<String, Muscles.Muscle>> =
        settings.muscles.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The routines, oldest first; null until they're read. */
    val routines: StateFlow<List<Routines.Routine>?> = settings.routines.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Makes a routine called [name], with the exercises of [like] planned as they were done there. Returns its id. */
    fun addRoutine(name: String, like: Lifts.Workout? = null): Long {
        val id = seconds()
        viewModelScope.launch {
            val exercises = like?.let { Routines.of(it, settings.restSeconds.first()) }.orEmpty()
            settings.addRoutine(Routines.Routine(id, name, exercises))
        }
        return id
    }

    /** Changes the routine [id]; null removes it. */
    fun editRoutine(id: Long, change: (Routines.Routine) -> Routines.Routine?) {
        viewModelScope.launch { settings.editRoutine(id, change) }
    }

    /** Adds [name] to the routine [id], planned as it was last done. */
    fun planExercise(id: Long, name: String) {
        val w = log.value.orEmpty().filter { it.end != null }.flatMap { it.exercises }
        viewModelScope.launch {
            val plan = Routines.plan(w.lastOrNull { it.name.equals(name.trim(), ignoreCase = true) }, settings.restSeconds.first())
            settings.editRoutine(id) { it.copy(exercises = Lifts.add(it.exercises, Lifts.Exercise(name.trim(), emptyList(), plan))) }
        }
    }

    fun setMuscle(exercise: String, m: Muscles.Muscle) {
        viewModelScope.launch { settings.setMuscle(exercise, m) }
    }

    private val data = MutableStateFlow(LiftsData())

    /** The next weight for each exercise, by its name in lower case. */
    val advice: StateFlow<Map<String, Lifts.Advice>> = combine(settings.lifts, data) { l, d ->
        Lifts.names(l).mapNotNull { n -> Lifts.advice(l, n, d.slept, d.slept[today()], d.readiness)?.let { n.lowercase() to it } }.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The epoch second, each second while shown. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(seconds())
            delay(TICK_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), seconds())

    /** Seconds of rest until the strap buzzes, for exercises without their own ([Routines.rest]); 0 for no buzz. */
    val rest: StateFlow<Int> = settings.restSeconds.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val _review = MutableStateFlow<Lifts.Workout?>(null)

    /** A workout read from screenshots, to check before it's kept. */
    val review: StateFlow<Lifts.Workout?> = _review.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _problem = MutableStateFlow<Int?>(null)
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    /** Reads last night and today's readiness anew: the view model outlives the night. */
    fun refresh() {
        viewModelScope.launch(work) { data.value = catching { strap.data() }.getOrDefault(LiftsData()) }
    }

    /** Begins a workout with the exercises [like], but none of their sets. */
    fun start(like: List<Lifts.Exercise> = emptyList()) {
        if (active.value != null) return
        val w = Lifts.Workout(seconds(), today(), like.map { it.copy(lifts = emptyList()) })
        viewModelScope.launch {
            settings.startWorkout(w)
            strap.record(w.start)
        }
    }

    /** Ends the workout begun at [start]; one without a set is dropped. */
    fun finish(start: Long) {
        strap.rest(0)
        edit(start) { Lifts.finished(it, seconds()) }
        viewModelScope.launch { strap.stop(start, true) }
    }

    fun removeWorkout(start: Long) {
        if (active.value?.start == start) {
            strap.rest(0)
            viewModelScope.launch { strap.stop(start, false) }
        }
        edit(start) { null }
    }

    fun addExercise(start: Long, name: String) {
        if (name.isNotBlank()) edit(start) { it.copy(exercises = Lifts.add(it.exercises, Lifts.Exercise(name.trim(), emptyList()))) }
    }

    fun removeExercise(start: Long, name: String) =
        edit(start) { w -> w.copy(exercises = w.exercises.filterNot { it.name.equals(name, ignoreCase = true) }) }

    /** Adds a set. In the workout under way it's done now and the rest begins; a past one's set has no time. */
    fun addSet(start: Long, exercise: String, set: Lifts.Lift) {
        edit(start) { w ->
            val done = set.copy(at = if (w.end == null) seconds() else 0)
            w.copy(exercises = Lifts.add(w.exercises, Lifts.Exercise(exercise, listOf(done))))
        }
        val w = active.value?.takeIf { it.start == start } ?: return
        val e = w.exercises.firstOrNull { it.name.equals(exercise, ignoreCase = true) }
        viewModelScope.launch { strap.rest(Routines.rest(e, settings.restSeconds.first())) }
    }

    /** Puts [to] in place of the set at [index], or takes it out when null. */
    fun changeSet(start: Long, exercise: String, index: Int, to: Lifts.Lift?) = edit(start) { w ->
        w.copy(
            exercises = w.exercises.map { e ->
                if (!e.name.equals(exercise, ignoreCase = true)) return@map e
                e.copy(lifts = e.lifts.flatMapIndexed { i, l -> if (i == index) listOfNotNull(to) else listOf(l) })
            },
        )
    }

    fun setNote(start: Long, note: String) = edit(start) { it.copy(note = note) }

    /** Calls an exercise something else in every workout. */
    fun rename(from: String, to: String) {
        viewModelScope.launch { settings.renameExercise(from, to) }
    }

    /** Sets how long to rest, for the rest under way too: after the exercise trained last if it's planned, else after any. */
    fun setRest(seconds: Int) {
        val w = active.value
        val last = w?.exercises.orEmpty().flatMap { it.lifts }.maxOfOrNull { it.at } ?: 0
        strap.rest(if (seconds > 0 && last > 0) (last + seconds - seconds()).toInt().coerceAtLeast(0) else 0)
        if (w != null && Routines.rested(w, seconds) != null) edit(w.start) { Routines.rested(it, seconds) }
        else viewModelScope.launch { settings.setRestSeconds(seconds) }
    }

    /** The heart rate during [w]; null when the strap has none, or [w] is an import that only knows its day. */
    suspend fun pulse(w: Lifts.Workout): Pulse? {
        val end = w.end?.takeIf { it > w.start } ?: return null
        val beats = withContext(work) { catching { strap.beats(w.start, end) }.getOrDefault(emptyList()) }
        return if (beats.isEmpty()) null else Pulse(beats.average().roundToInt(), beats.max())
    }

    private fun edit(start: Long, change: (Lifts.Workout) -> Lifts.Workout?) {
        viewModelScope.launch { settings.editWorkout(start, change) }
    }

    /** Reads a workout from screenshots of another app, each given as a way to get it as a JPEG. */
    fun read(photos: List<() -> ByteArray?>) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        _problem.value = null
        viewModelScope.launch(work) {
            val jpegs = photos.mapNotNull { runCatching(it).getOrNull() }
            if (jpegs.isEmpty()) {
                _problem.value = R.string.halo_blood_unreadable
            } else {
                val m = catching { agent.look(prompt, jpegs) }
                    .getOrElse { Coach.Msg("assistant", null, error = it.message ?: it.javaClass.simpleName) }
                val read = m.text?.let { Lifts.read(it, today()) }
                when {
                    m.error != null -> _error.value = m.error
                    read == null -> _problem.value = R.string.halo_lifts_nothing
                    else -> _review.value = read
                }
            }
            _busy.value = false
        }
    }

    fun setReviewDate(date: LocalDate) {
        if (date.isAfter(today())) return
        _review.value = _review.value?.copy(date = date, start = date.toEpochDay() * DAY_S)
    }

    fun saveReview() {
        val w = _review.value ?: return
        _review.value = null
        viewModelScope.launch { settings.importWorkout(w.copy(end = w.start)) }
    }

    fun cancelReview() {
        _review.value = null
    }

    fun today(): LocalDate = clock.instant().atZone(clock.zone).toLocalDate()

    private fun seconds() = clock.instant().epochSecond

    private companion object {
        const val TICK_MS = 1_000L
        const val STOP_MS = 5_000L
        const val DAY_S = 86_400L
    }
}
