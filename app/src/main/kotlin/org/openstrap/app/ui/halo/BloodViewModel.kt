package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.HaloSettings
import java.time.Clock
import java.time.LocalDate

/** Blood values: photos of a report read by the coach's model, checked, then kept with their history. */
class BloodViewModel(
    private val settings: HaloSettings,
    private val agent: CoachAgent,
    /** What the model is asked about the photos (R.string.halo_blood_prompt). */
    private val prompt: String,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val work: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val values: StateFlow<List<Blood.Value>> = settings.blood.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _review = MutableStateFlow<List<Blood.Value>?>(null)

    /** What was just read, to check before it's kept; null when nothing waits. */
    val review: StateFlow<List<Blood.Value>?> = _review.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)

    /** The provider's own words when reading failed, or [Coach.SETUP]. */
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _problem = MutableStateFlow<Int?>(null)

    /** A string resource saying why nothing was read. */
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    /** Reads the photos, each given as a way to get it as a JPEG (null when it can't be opened). */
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
                val read = m.text?.let { Blood.read(it, today()) }.orEmpty()
                when {
                    m.error != null -> _error.value = m.error
                    read.isEmpty() -> _problem.value = R.string.halo_blood_nothing
                    else -> _review.value = read
                }
            }
            _busy.value = false
        }
    }

    /** Puts every value just read on [date], the day the blood was taken. */
    fun setDate(date: LocalDate) {
        if (!date.isAfter(today())) _review.value = _review.value?.map { it.copy(date = date) }
    }

    fun drop(v: Blood.Value) {
        _review.value = _review.value?.minus(v)?.takeIf { it.isNotEmpty() }
    }

    fun save() {
        val read = _review.value ?: return
        _review.value = null
        viewModelScope.launch { settings.addBlood(read) }
    }

    fun cancel() {
        _review.value = null
    }

    fun remove(v: Blood.Value) {
        viewModelScope.launch { settings.removeBlood(v) }
    }

    fun today(): LocalDate = clock.instant().atZone(clock.zone).toLocalDate()
}
