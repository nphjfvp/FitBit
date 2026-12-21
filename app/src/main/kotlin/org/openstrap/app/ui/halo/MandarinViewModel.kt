package org.openstrap.app.ui.halo

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.Learning
import org.openstrap.app.halo.LearningProblem
import org.openstrap.app.halo.Mandarin
import org.openstrap.app.halo.MandarinCoach
import java.time.Clock
import java.time.LocalDateTime

/** A quiz under way: the question [at], what was [picked] for it, and how many were right. */
@Immutable
data class QuizState(val questions: List<Mandarin.Question>, val at: Int = 0, val picked: Mandarin.Phrase? = null, val right: Int = 0) {
    /** Null once every question is answered. */
    val question: Mandarin.Question? get() = questions.getOrNull(at)
}

/** The Mandarin page: the learning time, home, the quiz and the phrases heard so far. */
class MandarinViewModel(
    private val settings: HaloSettings,
    private val coach: MandarinCoach,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    val learning: StateFlow<Learning?> = coach.learning

    /** Null until it's read. */
    val home: StateFlow<Boolean?> = settings.home.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val known: StateFlow<Map<String, Mandarin.Known>> =
        settings.mandarin.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _problem = MutableStateFlow<LearningProblem?>(null)

    /** What kept the last start from working. */
    val problem: StateFlow<LearningProblem?> = _problem.asStateFlow()

    private val _starting = MutableStateFlow(false)

    /** True while the place and the voice are looked up. */
    val starting: StateFlow<Boolean> = _starting.asStateFlow()

    private val _quiz = MutableStateFlow<QuizState?>(null)
    val quiz: StateFlow<QuizState?> = _quiz.asStateFlow()

    val phrases: List<Mandarin.Phrase> get() = coach.phrases

    private fun day() = Mandarin.day(LocalDateTime.now(clock))

    fun learn(minutes: Int) {
        if (_starting.value) return
        _starting.value = true
        viewModelScope.launch {
            try {
                _problem.value = coach.learn(minutes)
            } finally {
                _starting.value = false
            }
        }
    }

    fun stop() = coach.stop()

    fun setHome() {
        viewModelScope.launch { _problem.value = if (coach.setHomeHere()) null else LearningProblem.Unsure }
    }

    fun clearHome() {
        viewModelScope.launch { settings.setHome(null) }
    }

    fun say(p: Mandarin.Phrase) {
        viewModelScope.launch { coach.say(p, aloud = true) }
    }

    fun startQuiz() {
        _quiz.value = Mandarin.quiz(phrases, known.value, day()).takeIf { it.isNotEmpty() }?.let { QuizState(it) }
    }

    /** The answer to the question shown: a mistake buzzes once on the strap, and the phrase comes back sooner. */
    fun answer(p: Mandarin.Phrase) {
        val q = _quiz.value ?: return
        val asked = q.question?.phrase
        if (asked == null || q.picked != null) return
        val right = p == asked
        _quiz.value = q.copy(picked = p, right = q.right + if (right) 1 else 0)
        viewModelScope.launch {
            settings.answered(asked.hanzi, right)
            if (!right) coach.buzz()
            coach.say(asked, aloud = false)
        }
    }

    fun nextQuestion() {
        val q = _quiz.value ?: return
        _quiz.value = q.copy(at = q.at + 1, picked = null)
        // Done for today: no reminder this evening.
        if (q.at + 1 == q.questions.size) viewModelScope.launch { settings.setMandarinQuiz(day()) }
    }

    fun closeQuiz() {
        _quiz.value = null
    }
}
