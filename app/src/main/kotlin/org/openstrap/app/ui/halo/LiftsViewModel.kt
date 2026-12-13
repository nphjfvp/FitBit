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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.Lifts
import java.time.Clock
import java.time.LocalDate

/** What the advice reads from the strap: hours asleep by the morning's date, and today's readiness. */
data class LiftsData(val slept: Map<LocalDate, Double> = emptyMap(), val readiness: Int? = null)

/** The gym log: a workout under way set by set, the next weight per exercise, imports from screenshots, the history. */
@Suppress("TooManyFunctions") // One page's actions on one log.
class LiftsViewModel(
    private val settings: HaloSettings,
    private val agent: CoachAgent,
    /** What the model is asked about screenshots (R.string.halo_lifts_prompt). */
    private val prompt: String,
    private val load: suspend () -> LiftsData = { LiftsData() },
    private val clock: Clock = Clock.systemDefaultZone(),
    private val work: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val log: StateFlow<List<Lifts.Workout>> = settings.lifts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The workout under way, if one is. */
    val active: StateFlow<Lifts.Workout?> =
        settings.lifts.map { l -> l.lastOrNull { it.end == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val data = MutableStateFlow(LiftsData())

    /** The next weight for each exercise, by its name in lower case. */
    val advice: StateFlow<Map<String, Lifts.Advice>> = combine(settings.lifts, data) { l, d ->
        Lifts.names(l).mapNotNull { n -> Lifts.advice(l, n, d.slept, d.slept[today()], d.readiness)?.let { n.lowercase() to it } }.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The epoch second, each second while shown, for the rest since the last set. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(clock.instant().epochSecond)
            delay(TICK_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), clock.instant().epochSecond)

    private val _review = MutableStateFlow<Lifts.Workout?>(null)

    /** A workout read from screenshots, to check before it's kept. */
    val review: StateFlow<Lifts.Workout?> = _review.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _problem = MutableStateFlow<Int?>(null)
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    init {
        viewModelScope.launch(work) { data.value = catching { load() }.getOrDefault(LiftsData()) }
    }

    fun start() {
        if (active.value != null) return
        val at = clock.instant().epochSecond
        save(Lifts.Workout(at, today(), emptyList()))
    }

    /** Ends the workout under way; one without a set is dropped. */
    fun finish() {
        val w = active.value ?: return
        viewModelScope.launch {
            val kept = w.exercises.filter { it.lifts.isNotEmpty() }
            val end = clock.instant().epochSecond
            if (kept.isEmpty()) settings.removeWorkout(w.start) else settings.saveWorkout(w.copy(exercises = kept, end = end))
        }
    }

    fun addExercise(name: String) = editActive { Lifts.add(it, Lifts.Exercise(name.trim(), emptyList())) }

    fun addSet(exercise: Int, kind: Lifts.Kind, kg: Double, reps: Int) {
        val set = Lifts.Lift(kind, kg, reps, clock.instant().epochSecond)
        editActive { ex -> ex.mapIndexed { i, e -> if (i == exercise) e.copy(lifts = e.lifts + set) else e } }
    }

    fun removeSet(exercise: Int, set: Int) = editActive { ex ->
        ex.mapIndexed { i, e -> if (i == exercise) e.copy(lifts = e.lifts.filterIndexed { j, _ -> j != set }) else e }
    }

    fun removeExercise(exercise: Int) = editActive { ex -> ex.filterIndexed { i, _ -> i != exercise } }

    private fun editActive(change: (List<Lifts.Exercise>) -> List<Lifts.Exercise>) {
        val w = active.value ?: return
        save(w.copy(exercises = change(w.exercises)))
    }

    fun removeWorkout(start: Long) {
        viewModelScope.launch { settings.removeWorkout(start) }
    }

    private fun save(w: Lifts.Workout) {
        viewModelScope.launch { settings.saveWorkout(w) }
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
        _review.value = _review.value?.let { it.copy(date = date, start = date.toEpochDay() * DAY_S, end = date.toEpochDay() * DAY_S) }
    }

    fun saveReview() {
        val w = _review.value ?: return
        _review.value = null
        viewModelScope.launch { settings.saveWorkout(w.copy(end = w.end ?: w.start)) }
    }

    fun cancelReview() {
        _review.value = null
    }

    private fun today() = clock.instant().atZone(clock.zone).toLocalDate()

    private companion object {
        const val TICK_MS = 1_000L
        const val STOP_MS = 5_000L
        const val DAY_S = 86_400L
    }
}
