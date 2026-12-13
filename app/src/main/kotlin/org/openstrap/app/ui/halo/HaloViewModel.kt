package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.halo.TimeBuzzConfig

/** Halo's settings page: the smart alarm, the time buzz, the workout threshold and the gym. */
class HaloViewModel(
    private val settings: HaloSettings,
    private val scheduler: HaloScheduler,
    private val gym: GymTracker,
) : ViewModel() {
    val smartAlarm: StateFlow<SmartAlarmConfig> = settings.smartAlarm.stateIn(viewModelScope, SharingStarted.Eagerly, SmartAlarmConfig())
    val timeBuzz: StateFlow<TimeBuzzConfig> = settings.timeBuzz.stateIn(viewModelScope, SharingStarted.Eagerly, TimeBuzzConfig())
    val threshold: StateFlow<Int?> = settings.workoutThreshold.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val gymPlace: StateFlow<GymPlace?> = settings.gym.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val moveReminder: StateFlow<Boolean> = settings.moveReminder.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val findPhone: StateFlow<Boolean> = settings.findPhone.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _gesture = MutableStateFlow<GestureTestState?>(null)

    /** The gesture test's phase while it runs, Done after it, null before. */
    val gesture: StateFlow<GestureTestState?> = _gesture.asStateFlow()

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

    fun setMoveReminder(on: Boolean) = launch { settings.setMoveReminder(on) }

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
