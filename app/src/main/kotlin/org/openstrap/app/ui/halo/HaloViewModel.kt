package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.GymPlace
import org.openstrap.app.halo.GymTracker
import org.openstrap.app.halo.HaloScheduler
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.HealthCheck
import org.openstrap.app.halo.Morning
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.halo.TimeBuzzConfig

/** The health check as the page shows it: the [report] (null with too few nights), the [marks] given, the newest [day]. */
data class HealthState(val report: HealthCheck.Report?, val marks: Map<Long, HealthCheck.Mark>, val day: Long?)

/** Halo's settings page: the smart alarm, the time buzz, the workout threshold and the gym. */
@Suppress("TooManyFunctions") // One setter a setting.
class HaloViewModel(
    private val settings: HaloSettings,
    private val scheduler: HaloScheduler,
    private val gym: GymTracker,
    /** Today's recovery model, for the health check's nights and loads. */
    private val loadRecovery: suspend () -> RecoveryResult? = { null },
    /** The morning's advice from that model ([org.openstrap.app.halo.MorningAdvice.tips]). */
    private val loadTips: suspend (RecoveryResult) -> List<Morning.Hint>? = { null },
    /** Where the recovery model runs: it reads months of rows. */
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val smartAlarm: StateFlow<SmartAlarmConfig> = settings.smartAlarm.stateIn(viewModelScope, SharingStarted.Eagerly, SmartAlarmConfig())
    val timeBuzz: StateFlow<TimeBuzzConfig> = settings.timeBuzz.stateIn(viewModelScope, SharingStarted.Eagerly, TimeBuzzConfig())
    val threshold: StateFlow<Int?> = settings.workoutThreshold.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val gymPlace: StateFlow<GymPlace?> = settings.gym.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val moves: StateFlow<Boolean> = settings.moves.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val moveReminder: StateFlow<Boolean> = settings.moveReminder.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val findPhone: StateFlow<Boolean> = settings.findPhone.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val morningTip: StateFlow<Boolean> = settings.morningTip.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _gesture = MutableStateFlow<GestureTestState?>(null)

    /** The gesture test's phase while it runs, Done after it, null before. */
    val gesture: StateFlow<GestureTestState?> = _gesture.asStateFlow()

    private val recovery = MutableStateFlow<RecoveryResult?>(null)

    private val _tips = MutableStateFlow<List<Morning.Hint>?>(null)

    /** What could go better today, empty when nothing stands out; null while loading or without enough nights. */
    val tips: StateFlow<List<Morning.Hint>?> = _tips.asStateFlow()

    /** Reads the nights for the health check and the advice anew: the view model outlives the night. */
    fun refreshHealth() {
        viewModelScope.launch(work) {
            val r = catching { loadRecovery() }.getOrNull() ?: return@launch
            recovery.value = r
            _tips.value = catching { loadTips(r) }.getOrNull()
        }
    }

    /** The health check over the model's nights, the marks given so far, and the newest night's day; null while loading. */
    val health: StateFlow<HealthState?> = combine(recovery, settings.healthMarks) { r, marks ->
        r?.let {
            val nights = it.nights.map(HealthCheck::of)
            val report = HealthCheck.report(nights, it.dailyLoads.map { l -> l.second }, HealthCheck.skipped(nights, marks))
            HealthState(report, marks, nights.lastOrNull()?.day)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun markHealth(day: Long, mark: HealthCheck.Mark) = launch { settings.markHealth(day, mark) }

    private val _error = MutableStateFlow<Int?>(null)

    /** A string resource saying what just went wrong, or null. */
    val error: StateFlow<Int?> = _error.asStateFlow()

    val hasBackgroundLocation: Boolean get() = gym.hasBackgroundLocation

    fun setSmartAlarm(c: SmartAlarmConfig) = launch { settings.setSmartAlarm(c) }

    fun setTimeBuzz(c: TimeBuzzConfig) = launch { settings.setTimeBuzz(c) }

    fun setThreshold(bpm: Int?) = launch { settings.setWorkoutThreshold(bpm) }

    fun testBuzz() = launch { catching { scheduler.buzzTimeNow() }.onFailure { _error.value = R.string.halo_error_buzz } }

    fun setGymHere() = launch { if (!gym.setGymHere()) _error.value = R.string.halo_error_location }

    fun clearGym() = launch { gym.clearGym() }

    fun setMoves(on: Boolean) = launch { settings.setMoves(on) }

    fun setMoveReminder(on: Boolean) = launch { settings.setMoveReminder(on) }

    fun setMorningTip(on: Boolean) = launch { settings.setMorningTip(on) }

    fun setFindPhone(on: Boolean) = launch { settings.setFindPhone(on) }

    /** Listens on the strap while the page says which gesture to try, [PHASE_S] a phase ([GesturePhase]). */
    fun gestureTest() {
        if (_gesture.value.let { it != null && it.phase != GesturePhase.Done }) return
        _error.value = null
        val phases = GesturePhase.entries - GesturePhase.Done
        viewModelScope.launch {
            val listening = launch {
                catching { scheduler.gestureTest(phases.map { it.name }, PHASE_S) }.onFailure { _error.value = R.string.halo_error_buzz }
            }
            phases@ for (phase in phases) {
                for (left in PHASE_S downTo 1) {
                    if (!listening.isActive) break@phases
                    _gesture.value = GestureTestState(phase, left)
                    delay(SECOND_MS)
                }
            }
            listening.join()
            _gesture.value = if (_error.value == null) GestureTestState(GesturePhase.Done, 0) else null
        }
    }

    private companion object {
        const val PHASE_S = 20
        const val SECOND_MS = 1000L
    }

    private fun launch(work: suspend () -> Unit) {
        _error.value = null
        viewModelScope.launch { work() }
    }
}
