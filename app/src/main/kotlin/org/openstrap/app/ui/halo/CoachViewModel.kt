package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.HaloSettings

/** The coach page: setup, the chat, the notepad and what is sent. */
class CoachViewModel(
    private val settings: HaloSettings,
    private val agent: CoachAgent,
    /** The data the coach is told about, as JSON ([org.openstrap.app.halo.CoachContext]). */
    private val context: suspend () -> String,
    /** The system prompt around that JSON. */
    private val system: (String) -> String,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val history: StateFlow<List<Coach.Msg>> = settings.coachHistory.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val notes: StateFlow<String> = settings.coachNotes.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val provider: StateFlow<Coach.Provider> = settings.coachProvider.stateIn(viewModelScope, SharingStarted.Eagerly, Coach.Provider.Venice)
    val model: StateFlow<String?> = settings.coachModel.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val hasKey: StateFlow<Boolean> = settings.coachKey.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)

    /** The provider's or the network's own words when an answer failed, or [Coach.SETUP] or [Coach.EMPTY]. */
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _models = MutableStateFlow<List<Coach.Model>?>(null)

    /** The models just loaded to pick from; null when none are listed. */
    val models: StateFlow<List<Coach.Model>?> = _models.asStateFlow()

    private val _problem = MutableStateFlow<Int?>(null)

    /** A string resource saying what went wrong in setup. */
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    private val _sent = MutableStateFlow<String?>(null)

    /** The data as it would be sent now, while shown. */
    val sent: StateFlow<String?> = _sent.asStateFlow()

    /** The day's curves the user asked about from the curves page ([org.openstrap.app.halo.Curves.json]), kept for the follow-ups. */
    private var curves: String? = null

    fun send(text: String, curves: String? = null) {
        if (_busy.value || text.isBlank()) return
        if (curves != null) this.curves = curves
        _busy.value = true
        _error.value = null
        _problem.value = null
        viewModelScope.launch(work) {
            val asked = settings.coachHistory.first() + Coach.Msg("user", text.trim())
            settings.setCoachHistory(asked)
            val shown = this@CoachViewModel.curves
            val data = catching { context() }.getOrDefault("{}").let { d ->
                shown?.let { c -> runCatching { JSONObject(d).put("curves_shown", JSONObject(c)).toString(2) }.getOrNull() } ?: d
            }
            // Only the recent turns go out, from a question on, so no tool answer is cut from its call.
            val recent = asked.takeLast(SENT_TURNS).dropWhile { it.role != "user" }
            val added = catching { agent.ask(system(data), recent) }
                .getOrElse { listOf(Coach.Msg("assistant", null, error = it.message ?: it.javaClass.simpleName)) }
            settings.setCoachHistory(asked + added.filter { it.error == null })
            _error.value = Coach.problem(added)
            _busy.value = false
        }
    }

    fun setProvider(p: Coach.Provider) {
        _models.value = null
        viewModelScope.launch { settings.setCoachProvider(p) }
    }

    /** Saves [key] and lists the provider's models with it. */
    fun saveKey(key: String) {
        if (key.isBlank()) return
        _problem.value = null
        viewModelScope.launch(work) {
            settings.setCoachKey(key)
            loadModels()
        }
    }

    fun loadModels() {
        _problem.value = null
        viewModelScope.launch(work) {
            val key = settings.coachKey.first()
            val list = key?.let { k -> catching { agent.models(settings.coachProvider.first(), k) }.getOrNull() }
            _models.value = list?.sortedBy { it.id }
            if (list.isNullOrEmpty()) _problem.value = R.string.halo_coach_error_models
        }
    }

    fun setModel(id: String) {
        if (id.isBlank()) return
        _models.value = null
        viewModelScope.launch { settings.setCoachModel(id) }
    }

    fun addNote(text: String) {
        if (text.isNotBlank()) viewModelScope.launch { settings.addCoachNote(text) }
    }

    fun clearNotes() {
        viewModelScope.launch { settings.setCoachNotes("") }
    }

    fun clearChat() {
        _error.value = null
        viewModelScope.launch { settings.setCoachHistory(emptyList()) }
    }

    /** Shows the data as it would go out now, or hides it again. */
    fun toggleSent() {
        if (_sent.value != null) {
            _sent.value = null
        } else {
            viewModelScope.launch(work) { _sent.value = catching { context() }.getOrDefault("{}") }
        }
    }

    private companion object {
        const val SENT_TURNS = 30
    }
}
