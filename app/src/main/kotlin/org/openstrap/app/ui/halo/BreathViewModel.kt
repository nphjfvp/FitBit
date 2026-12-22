package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.openstrap.app.halo.Breathing

/** Runs one [Breathing] session at a time, with the strap's [buzz] and live [pulse]. */
class BreathViewModel(private val buzz: suspend (List<Int>) -> Unit, private val pulse: Flow<Int>) : ViewModel() {
    private val _state = MutableStateFlow<Breathing.State?>(null)

    /** Where the session is; null before one and once it's stopped. */
    val state: StateFlow<Breathing.State?> = _state.asStateFlow()

    private var session: Job? = null

    fun start(minutes: Int) {
        session?.cancel()
        session = viewModelScope.launch { Breathing.session(minutes, buzz, pulse).collect { _state.value = it } }
    }

    fun stop() {
        session?.cancel()
        _state.value = null
    }
}
