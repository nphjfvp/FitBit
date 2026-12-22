package org.openstrap.app.ui.halo

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.halo.Drills
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.LearningProblem
import org.openstrap.app.halo.Mandarin
import org.openstrap.app.halo.MandarinCoach
import org.openstrap.app.halo.Scenes

/** A drill under way: the task [at] of [tasks], and how many were [right] at the first try. */
@Immutable
data class DrillState(
    val kind: Drills.Kind,
    val tasks: List<Drills.Task>,
    val at: Int = 0,
    /** The places among the words of a sentence to build, as tapped. */
    val built: List<Int> = emptyList(),
    /** The tones picked, or what the phone made out. */
    val given: String? = null,
    /** Whether it was right; null until it's answered. */
    val verdict: Boolean? = null,
    val right: Int = 0,
) {
    /** Null once every task is done. */
    val task: Drills.Task? get() = tasks.getOrNull(at)
}

/** Practice beside the daily round: [Drills] and [Scenes]. [sound] tells how characters are said. */
@Suppress("TooManyFunctions") // One function per thing the drills can do.
class PracticeViewModel(
    private val settings: HaloSettings,
    private val coach: MandarinCoach,
    private val sound: (String) -> String,
) : ViewModel() {
    private val _drill = MutableStateFlow<DrillState?>(null)
    val drill: StateFlow<DrillState?> = _drill.asStateFlow()

    private val _problem = MutableStateFlow<LearningProblem?>(null)

    /** What keeps the drill or the scene from being heard or hearing. */
    val problem: StateFlow<LearningProblem?> = _problem.asStateFlow()

    val known: StateFlow<Map<String, Mandarin.Known>> =
        settings.mandarin.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val scenes: List<Scenes.Scene> get() = coach.scenes

    fun start(kind: Drills.Kind) {
        viewModelScope.launch {
            // Tones can only be told by ear.
            _problem.value = LearningProblem.NoVoice.takeIf { kind == Drills.Kind.Tones && !coach.canSpeak() }
            if (_problem.value != null) return@launch
            val words = coach.words(settings.mandarinPath.first())
            _drill.value = DrillState(kind, Drills.round(kind, words, settings.mandarin.first()))
            sayTones()
        }
    }

    /** Says the tones asked for; only over headphones, as nobody tapped for it. */
    private suspend fun sayTones() {
        (_drill.value?.task as? Drills.Task.Tones)?.let { coach.say(it.phrase, aloud = false) }
    }

    fun say(p: Mandarin.Phrase) {
        viewModelScope.launch { coach.say(p, aloud = true) }
    }

    /** Puts the word at [place] next in the sentence, or takes it out again. */
    fun tap(place: Int) {
        val d = _drill.value?.takeIf { it.verdict == null } ?: return
        _drill.value = d.copy(built = if (place in d.built) d.built - place else d.built + place)
    }

    fun check() {
        val d = _drill.value ?: return
        val task = d.task as? Drills.Task.Build ?: return
        judge(d, task.isRight(d.built.map { task.parts[it] }), given = null)
    }

    fun pick(tones: String) {
        val d = _drill.value ?: return
        judge(d, tones == d.task?.phrase?.pinyin, tones)
    }

    /** What the phone made out, the likeliest of the [results] first; none when it wasn't spoken to. */
    fun heard(results: List<String>) {
        val d = _drill.value ?: return
        val task = d.task ?: return
        if (results.isNotEmpty()) judge(d, Drills.sameSound(task.phrase.hanzi, results, sound), results.first())
    }

    /** The phone has nothing that listens. */
    fun cannotHear() {
        _problem.value = LearningProblem.NoEar
    }

    /** Shows the answer in place of trying. */
    fun giveUp() {
        _drill.value?.let { judge(it, ok = false, given = null) }
    }

    /** A sentence said wrong may be said again, but only the first answer counts. */
    private fun judge(d: DrillState, ok: Boolean, given: String?) {
        val again = d.kind == Drills.Kind.Speak && d.verdict == false
        if (d.verdict != null && !again) return
        _drill.value = d.copy(given = given, verdict = ok, right = d.right + if (ok && !again) 1 else 0)
        val phrase = d.task?.phrase ?: return
        viewModelScope.launch { coach.say(phrase, aloud = false) }
    }

    fun next() {
        val d = _drill.value ?: return
        _drill.value = d.copy(at = d.at + 1, built = emptyList(), given = null, verdict = null)
        viewModelScope.launch { sayTones() }
    }

    fun play(scene: Scenes.Scene) {
        viewModelScope.launch { _problem.value = LearningProblem.NoVoice.takeIf { !coach.play(scene) } }
    }

    /** Leaves the drill or the scene, and what it was saying. */
    fun close() {
        _drill.value = null
        _problem.value = null
        coach.hush()
    }
}
