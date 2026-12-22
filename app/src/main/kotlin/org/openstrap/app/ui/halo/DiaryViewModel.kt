package org.openstrap.app.ui.halo

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.halo.Diary
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.Morning
import org.openstrap.app.i18n.Strings
import java.time.Clock
import java.time.LocalDate

/** What the strap and phone recorded, as the diary reads it: nights, steps and their goal, and the days with a workout. */
@Immutable
data class DiaryData(val nights: List<Morning.Night>, val steps: Map<LocalDate, Int>, val goal: Int, val trained: Set<LocalDate>)

/** The diary's findings: with a [clear] difference, with none ([unclear]), and with too [few] days to tell. */
@Immutable
class DiaryFindings(all: List<Diary.Finding>) {
    val few: List<Diary.Finding> = all.filter { it.effects.isEmpty() }
    val clear: List<Diary.Finding> = all.filter { f -> f.effects.any { it.clear } }
    val unclear: List<Diary.Finding> = all - few.toSet() - clear.toSet()
}

/** The diary: today's and yesterday's entry, what Halo knows by itself and what goes with what. */
class DiaryViewModel(
    private val settings: HaloSettings,
    private val load: suspend () -> DiaryData?,
    private val clock: Clock = Clock.systemDefaultZone(),
    /** Where the history is read and compared. */
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val log: StateFlow<List<Diary.Entry>> = settings.diary.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The questions asked each day. */
    val tags: StateFlow<List<String>> = settings.diaryTags.map { it ?: usual() }.stateIn(viewModelScope, SharingStarted.Eagerly, usual())

    private val data = MutableStateFlow<DiaryData?>(null)

    /** What Halo knows of each day; null while it's read. */
    val known: StateFlow<Map<Diary.Known, Map<LocalDate, Boolean>>?> = combine(data, settings.lifts, settings.medLog) { d, lifts, intakes ->
        d?.let { Diary.known(today(), it.trained + lifts.map { w -> w.date }, it.steps, it.goal, intakes, it.nights) }
    }.flowOn(work).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What goes with what, the clearest first; null while the history is read. */
    val findings: StateFlow<DiaryFindings?> = combine(data, known, log) { d, k, entries ->
        if (d == null || k == null) return@combine null
        val own = entries.flatMap { it.answers.keys }.distinct().associateWith { tag ->
            entries.mapNotNull { e -> e.answers[tag]?.let { e.day to it } }.toMap()
        }
        DiaryFindings(Diary.findings(k.mapKeys { Strings.app.get(it.key.label) } + own, Diary.values(entries, d.nights)))
    }.flowOn(work).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun today(): LocalDate = clock.instant().atZone(clock.zone).toLocalDate()

    /** Reads the history anew: the view model outlives the night. */
    fun refresh() {
        viewModelScope.launch(work) { catching { load() }.getOrNull()?.let { data.value = it } }
    }

    fun setMood(day: LocalDate, mood: Int?) = edit { Diary.mood(it, day, mood) }

    fun toggle(day: LocalDate, tag: String) = edit { Diary.toggle(it, day, tags.value, tag) }

    fun nothing(day: LocalDate) = edit { Diary.nothing(it, day, tags.value) }

    fun addTag(name: String) {
        val tag = name.replace('\n', ' ').trim()
        if (tag.isNotEmpty() && tags.value.none { it.equals(tag, ignoreCase = true) }) saveTags(tags.value + tag)
    }

    /** Asks for [tag] no more; the days it was answered on keep it. */
    fun removeTag(tag: String) = saveTags(tags.value - tag)

    private fun saveTags(all: List<String>) {
        viewModelScope.launch { settings.setDiaryTags(all) }
    }

    private fun edit(change: (List<Diary.Entry>) -> List<Diary.Entry>) {
        viewModelScope.launch { settings.editDiary(change) }
    }

    private fun usual() = Strings.app.get(R.string.halo_diary_usual).split(", ")
}

internal val Diary.Known.label: Int
    get() = when (this) {
        Diary.Known.Training -> R.string.halo_diary_training
        Diary.Known.Steps -> R.string.halo_diary_steps
        Diary.Known.LateCoffee -> R.string.halo_diary_coffee
    }
