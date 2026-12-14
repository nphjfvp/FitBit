package org.openstrap.app.ui.halo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Curves
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.MedPlan
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** The curves page: one day's heart rate, Elvanse level and caffeine, a day at a time back from today. */
class CurvesViewModel(
    settings: HaloSettings,
    /** Heart rate minutes from the first epoch second to the second. */
    private val load: suspend (Long, Long) -> List<MedPlan.Beat>,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val zone: ZoneId = ZoneId.systemDefault(),
    work: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _date = MutableStateFlow(today())
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    /** The day shown; null while it loads. */
    val day: StateFlow<Curves.Day?> = combine(_date, settings.medLog, settings.medDose) { d, log, dose -> Triple(d, log, dose) }
        .map { (d, log, dose) ->
            val from = d.atStartOfDay(zone).toEpochSecond()
            val beats = catching { load(from, from + Curves.STEPS * Curves.STEP_S) }.getOrDefault(emptyList())
            Curves.day(d, zone, beats, log, dose)
        }
        .flowOn(work)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    /** Moves [days] days, never past today. */
    fun shift(days: Long) {
        val next = _date.value.plusDays(days)
        if (!next.isAfter(today())) _date.value = next
    }

    fun isToday(d: LocalDate) = d == today()

    private fun today() = clock.instant().atZone(zone).toLocalDate()

    private companion object {
        const val STOP_MS = 5_000L
    }
}
