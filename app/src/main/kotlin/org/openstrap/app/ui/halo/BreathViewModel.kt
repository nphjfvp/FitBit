package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Breathing
import org.openstrap.app.halo.HaloSettings

/** Runs one [Breathing] session at a time, with the strap's [buzz] and live [pulse]. */
class BreathViewModel(
    private val settings: HaloSettings,
    private val buzz: suspend (List<Int>) -> Unit,
    private val pulse: Flow<Int>,
) : ViewModel() {
    private val _state = MutableStateFlow<Breathing.State?>(null)

    /** Where the session is; null before one and once it's stopped. */
    val state: StateFlow<Breathing.State?> = _state.asStateFlow()

    /** Null until it's read. */
    val feel: StateFlow<Breathing.Feel?> = settings.breathFeel.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var session: Job? = null

    /** Has the strap lead with [feel] from now on, and lets it be felt at once. */
    fun setFeel(feel: Breathing.Feel) {
        viewModelScope.launch {
            settings.setBreathFeel(feel)
            // Without the strap there is nothing to feel, and the choice is saved all the same.
            if (feel != Breathing.Feel.Off) catching { buzz(feel.pattern(Breathing.Phase.In)) }
        }
    }

    fun start(minutes: Int) {
        session?.cancel()
        session = viewModelScope.launch {
            Breathing.session(minutes, settings.breathFeel.first(), buzz, pulse).collect { _state.value = it }
        }
    }

    fun stop() {
        session?.cancel()
        _state.value = null
    }
}
