package org.openstrap.app.ui.halo

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
import kotlin.math.roundToInt

/**
 * A round under way: how many of the [new] words were looked at, then the question [at], what was [picked] for it, and how
 * many of the [asked] were right at once. A mistaken question comes back at the end of [questions].
 */
@Immutable
data class QuizState(
    val new: List<Mandarin.Phrase>,
    val questions: List<Mandarin.Question>,
    val asked: Int = questions.size,
    val seen: Int = 0,
    val at: Int = 0,
    val picked: Mandarin.Phrase? = null,
    val right: Int = 0,
) {
    /** The new word to look at, before the questions. */
    val word: Mandarin.Phrase? get() = new.getOrNull(seen)

    /** Null once every question is answered. */
    val question: Mandarin.Question? get() = questions.getOrNull(at)
}

/**
 * Where the word [path] stands: what today's round holds, what is due tomorrow, the words [begun] and [firm] of [all], and
 * how many of 100 words said in films are among those begun, 0 where that isn't counted.
 */
@Immutable
data class WordPlan(
    val path: Mandarin.Path,
    val due: Int,
    val new: Int,
    val tomorrow: Int,
    val begun: Int,
    val firm: Int,
    val all: Int,
    val inFilms: Int,
)

/** The Mandarin page: the word path and its rounds, the learning time, home and the phrases heard so far. */
@Suppress("TooManyFunctions") // One function per thing the page can do.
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

    val newPerDay: StateFlow<Int?> = settings.mandarinNew.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until it's read. Worked out anew whenever the page comes back, as another day may have begun. */
    val plan: StateFlow<WordPlan?> = combine(settings.mandarin, settings.mandarinNew, settings.mandarinPath) { known, perDay, path ->
        val words = coach.words(path)
        val begun = words.filter { known[it.hanzi]?.memory != null }
        val lists = coach.lists(path)
        val all = lists.flatten().distinctBy { it.hanzi }
        WordPlan(
            path, due = Mandarin.due(all, known, day()).size,
            new = Mandarin.round(lists, known, day(), perDay, hears = false).new.size,
            tomorrow = Mandarin.due(all, known, day().plusDays(1)).size,
            begun = begun.size, firm = begun.count { known[it.hanzi]?.memory?.firm == true }, all = words.size,
            inFilms = begun.sumOf { it.share }.roundToInt(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private val _problem = MutableStateFlow<LearningProblem?>(null)

    /** What kept the last start from working, or a round from being heard. */
    val problem: StateFlow<LearningProblem?> = _problem.asStateFlow()

    private val _starting = MutableStateFlow(false)

    /** True while the place and the voice are looked up. */
    val starting: StateFlow<Boolean> = _starting.asStateFlow()

    private val _quiz = MutableStateFlow<QuizState?>(null)
    val quiz: StateFlow<QuizState?> = _quiz.asStateFlow()

    val phrases: List<Mandarin.Phrase> get() = coach.phrases

    fun words(path: Mandarin.Path): List<Mandarin.Phrase> = coach.words(path)

    private fun day() = Mandarin.day(LocalDateTime.now(clock))

    fun learn(minutes: Int) = starting { _problem.value = coach.learn(minutes) }

    /** A learning time over headphones alone, wherever you are. */
    fun listen(minutes: Int) = starting { _problem.value = coach.listen(minutes) }

    /** Runs [block] unless another start is still under way. */
    private fun starting(block: suspend () -> Unit) {
        if (_starting.value) return
        _starting.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                _starting.value = false
            }
        }
    }

    fun forgetProblem() {
        _problem.value = null
    }

    fun setPath(path: Mandarin.Path) {
        viewModelScope.launch { settings.setMandarinPath(path) }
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

    fun setNewPerDay(n: Int) {
        viewModelScope.launch { settings.setMandarinNew(n) }
    }

    /** Starts a round: on the way to talks by ear, or in writing while the phone has no voice for it. */
    fun startQuiz() = starting {
        val path = settings.mandarinPath.first()
        val hears = path == Mandarin.Path.Talk && coach.canSpeak()
        _problem.value = LearningProblem.NoVoice.takeIf { path == Mandarin.Path.Talk && !hears }
        val round = Mandarin.round(coach.lists(path), settings.mandarin.first(), day(), settings.mandarinNew.first(), hears)
        if (round.questions.isNotEmpty()) _quiz.value = QuizState(round.new, round.questions)
        sayNow()
    }

    fun nextWord() {
        val q = _quiz.value ?: return
        _quiz.value = q.copy(seen = q.seen + 1)
        sayNow()
    }

    /** Says the new word shown, or what is asked for by ear; only over headphones, as nobody tapped for it. */
    private fun sayNow() {
        val q = _quiz.value ?: return
        val p = q.word ?: q.question?.takeIf { it.byEar }?.right ?: return
        viewModelScope.launch { coach.say(p, aloud = false) }
    }

    /** The answer to the question shown: a mistake buzzes once on the strap, and the question comes back in this round. */
    fun answer(p: Mandarin.Phrase) {
        val q = _quiz.value ?: return
        val question = q.question
        if (question == null || q.picked != null) return
        val right = p == question.right
        _quiz.value = q.copy(
            picked = p, right = q.right + if (right && q.at < q.asked) 1 else 0,
            questions = if (right) q.questions else q.questions + question.copy(options = question.options.shuffled()),
        )
        viewModelScope.launch {
            settings.answered(question.phrase.hanzi, right, day())
            if (!right) coach.buzz()
            coach.say(question.right, aloud = false)
        }
    }

    fun nextQuestion() {
        val q = _quiz.value ?: return
        _quiz.value = q.copy(at = q.at + 1, picked = null)
        sayNow()
        // Done for today: no reminder this evening.
        if (q.at + 1 == q.questions.size) viewModelScope.launch { coach.quizDone(day()) }
    }

    fun closeQuiz() {
        _quiz.value = null
    }
}
