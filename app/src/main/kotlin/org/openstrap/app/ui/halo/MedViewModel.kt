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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.data.catching
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.halo.MedPlan.Intake
import org.openstrap.app.halo.MedPlan.Kind
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** What the planner reads from the history: still-minute heart rates, the sleeps, each evening's sleep start, the usual bedtime. */
data class MedData(
    val beats: List<MedPlan.Beat> = emptyList(),
    val asleep: List<LongRange> = emptyList(),
    val sleepStarts: Map<LocalDate, Long> = emptyMap(),
    val usualBed: LocalTime? = null,
)

/** The planner page: [today]'s entries, the settings, the modelled [day], and what is in the body right now. */
data class MedState(
    val today: List<Intake>,
    val dose: Int,
    val max: Int?,
    val day: MedPlan.Day?,
    val bedtime: Long,
    /** The Elvanse level now against one dose's peak. */
    val level: Float,
    /** The caffeine now, in mg. */
    val caffeine: Float,
) {
    val takenMg: Int get() = today.filter { it.kind == Kind.Elvanse }.sumOf { it.mg }
    val caffeineStop: Long get() = day?.caffeineStop ?: (bedtime - MedPlan.CAFFEINE_STOP_S)
}

/** What the heart rate and the nights so far showed. */
data class MedLessons(val felt: MedPlan.Felt?, val topUp: MedPlan.Lesson?, val caffeine: MedPlan.Lesson?)

/** The Elvanse planner: logs what was taken and shows the modelled curve. It never suggests a dose. */
class MedViewModel(
    private val settings: HaloSettings,
    /** The history from the first epoch second to the second. */
    private val load: suspend (Long, Long) -> MedData = { _, _ -> MedData() },
    private val clock: Clock = Clock.systemDefaultZone(),
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val data = MutableStateFlow<MedData?>(null)

    /** Reads the history anew: the view model outlives the night. */
    fun refresh() {
        viewModelScope.launch(work) {
            val now = clock.instant().epochSecond
            val from = (settings.medLog.first().firstOrNull()?.at ?: now) - DAY_S
            data.value = catching { load(from, now) }.getOrNull() ?: data.value ?: MedData()
        }
    }

    private val _blocked = MutableStateFlow<Int?>(null)

    /** The daily maximum an entry would have gone past, or null. */
    val blocked: StateFlow<Int?> = _blocked.asStateFlow()

    /** The epoch second, each minute, so the levels move and a new day starts empty. */
    private val minute = flow {
        while (true) {
            emit(clock.instant().epochSecond)
            delay(MINUTE_MS)
        }
    }

    val state: StateFlow<MedState?> = combine(settings.medLog, settings.medDose, settings.medMax, data, minute, ::stateOf)
        .flowOn(work).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /** Null until the history is read. */
    val lessons: StateFlow<MedLessons?> = combine(settings.medLog, data) { log, d -> d?.let { lessonsOf(log, it) } }
        .flowOn(work).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    private fun stateOf(log: List<Intake>, dose: Int, max: Int?, d: MedData?, now: Long): MedState {
        val zone = clock.zone
        val date = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        val start = date.atStartOfDay(zone).toEpochSecond()
        val today = log.filter { it.at >= start && it.at < start + DAY_S }
        val bedtime = MedPlan.bedtime(date, d?.usualBed ?: FALLBACK_BED, zone)
        val curve = MedPlan.day(today, dose, bedtime, before = log.filter { it.at < start })
        return MedState(today, dose, max, curve, bedtime, MedPlan.level(log, dose, now), MedPlan.caffeine(log, now))
    }

    private fun lessonsOf(log: List<Intake>, d: MedData): MedLessons {
        val zone = clock.zone
        val usual = d.usualBed ?: FALLBACK_BED
        return MedLessons(
            MedPlan.felt(MedPlan.firstDoses(log, zone), d.beats, d.asleep),
            MedPlan.lesson(MedPlan.nights(log, Kind.Elvanse, d.sleepStarts, usual, zone)),
            MedPlan.lesson(MedPlan.nights(log, Kind.Caffeine, d.sleepStarts, usual, zone)),
        )
    }

    /** Logs [kind] now; Elvanse only within the daily maximum. */
    fun take(kind: Kind, mg: Int) {
        viewModelScope.launch { record(kind, mg) }
    }

    private suspend fun record(kind: Kind, mg: Int) {
        val max = settings.medMax.first()
        val start = clock.instant().atZone(clock.zone).toLocalDate().atStartOfDay(clock.zone).toEpochSecond()
        val taken = settings.medLog.first().filter { it.kind == Kind.Elvanse && it.at >= start }.sumOf { it.mg }
        if (kind == Kind.Elvanse && !MedPlan.allowed(taken, mg, max)) {
            _blocked.value = max
        } else {
            _blocked.value = null
            settings.addIntake(Intake(clock.instant().epochSecond, kind, mg))
        }
    }

    fun remove(i: Intake) {
        _blocked.value = null
        viewModelScope.launch { settings.removeIntake(i) }
    }

    fun setDose(mg: Int) {
        viewModelScope.launch { settings.setMedDose(mg) }
    }

    fun setMax(mg: Int?) {
        viewModelScope.launch { settings.setMedMax(mg) }
    }

    private companion object {
        const val DAY_S = 86_400L
        const val MINUTE_MS = 60_000L
        const val STOP_MS = 5_000L
        val FALLBACK_BED: LocalTime = LocalTime.of(23, 0)
    }
}
