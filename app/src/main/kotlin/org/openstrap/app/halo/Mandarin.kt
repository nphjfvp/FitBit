package org.openstrap.app.halo

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random

/**
 * Learning Mandarin by moving: while a learning time runs at home, a short phrase says what you are doing right now, and
 * a quiz before bed asks about the day's phrases. This is what to say when, what to ask, and what is known by now.
 */
object Mandarin {
    /** What the phone in the pocket and the strap can tell apart ([Motion]). */
    enum class Move(val key: String, val moment: Boolean = false) {
        Still("still"), Walk("walk"), Jog("jog"), Run("run"),

        /** A [moment] is over as soon as it's noticed, so each one is new. */
        StandUp("stand", true), Jump("jump", true),
    }

    data class Phrase(val move: Move, val hanzi: String, val pinyin: String, val german: String)

    /** How often a phrase was heard, the last day it was, and its wrong answers not yet made good. */
    data class Known(val heard: Int = 0, val day: LocalDate? = null, val misses: Int = 0) {
        fun heardOn(date: LocalDate) = copy(heard = heard + 1, day = date)

        fun answered(right: Boolean) = copy(misses = (misses + if (right) -1 else 1).coerceAtLeast(0))
    }

    /** "What does it mean?" when [toGerman], else "how do you say it?". */
    data class Question(val phrase: Phrase, val options: List<Phrase>, val toGerman: Boolean)

    /** The phrases of res/raw/mandarin.txt: a line each, its move, characters, pinyin and meaning. */
    fun phrases(text: String): List<Phrase> = text.lines().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size != PHRASE_PARTS) return@mapNotNull null
        val (key, hanzi, pinyin) = parts
        Move.entries.firstOrNull { it.key == key }?.let { Phrase(it, hanzi, pinyin, german = parts.last()) }
    }

    /** The phrase to say for [move]: one three times before the next is new, and a mistaken one sooner again. */
    fun pick(phrases: List<Phrase>, move: Move, known: Map<String, Known>): Phrase? =
        phrases.filter { it.move == move }.minByOrNull { p ->
            val k = known[p.hanzi] ?: Known()
            (k.heard - k.misses * TIMES).floorDiv(TIMES)
        }

    /** Whether to say something for [move] at [now] (seconds), after [last] was said at [lastAt]. */
    fun speaks(now: Long, move: Move, last: Move?, lastAt: Long): Boolean = when {
        last == null -> true
        move == last && !move.moment -> now - lastAt >= SAME_S
        else -> now - lastAt >= PAUSE_S
    }

    /** Five to ten questions: mistakes first, then today's phrases, then others heard before; none before any was heard. */
    fun quiz(phrases: List<Phrase>, known: Map<String, Known>, today: LocalDate, random: Random = Random): List<Question> {
        val heard = phrases.filter { (known[it.hanzi]?.heard ?: 0) > 0 }.shuffled(random)
            .sortedByDescending { known.getValue(it.hanzi).misses }
        val (due, rest) = heard.partition { p -> known.getValue(p.hanzi).let { it.misses > 0 || it.day == today } }
        val asked = (due + rest.take((MIN_QUESTIONS - due.size).coerceAtLeast(0))).take(MAX_QUESTIONS)
        return asked.mapIndexed { i, p ->
            Question(p, ((phrases - p).shuffled(random).take(OPTIONS - 1) + p).shuffled(random), toGerman = i % 2 == 0)
        }
    }

    /** The day [now] counts as: until four in the morning still the one before, so a late quiz is about it. */
    fun day(now: LocalDateTime): LocalDate = now.minusHours(NIGHT_H).toLocalDate()

    /** When the quiz of [day] comes: half an hour before the usual bedtime, which may be after midnight. */
    fun quizAt(day: LocalDate, bed: LocalTime?): LocalDateTime {
        val time = bed ?: USUAL_BED
        return (if (time < LocalTime.NOON) day.plusDays(1) else day).atTime(time).minusMinutes(BEFORE_BED_MIN)
    }

    /**
     * How often in a row the place couldn't be told, after a fix [metres] from home (null for none); null once the
     * learning time has to end, as the phone is away or its place stays unknown.
     */
    fun away(misses: Int, metres: Float?, accuracy: Float?): Int? = when {
        metres == null -> (misses + 1).takeIf { it < MAX_UNSURE }
        metres <= HOME_M + (accuracy ?: 0f).coerceAtMost(HOME_M) -> 0
        else -> null
    }

    fun format(known: Map<String, Known>): String =
        known.entries.joinToString("\n") { (hanzi, k) -> listOf(hanzi, k.heard, k.day?.toEpochDay() ?: "", k.misses).joinToString("|") }

    fun parse(text: String?): Map<String, Known> = text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split('|')
        val numbers = parts.drop(1).map { it.toLongOrNull() }
        val heard = numbers.getOrNull(0)?.toInt()
        val misses = numbers.getOrNull(2)?.toInt()
        if (heard == null || misses == null) null else parts[0] to Known(heard, numbers[1]?.let(LocalDate::ofEpochDay), misses)
    }.toMap()

    /** Two logs in one: of each phrase the one that was heard more often. */
    fun join(here: Map<String, Known>, saved: Map<String, Known>): Map<String, Known> =
        (here.keys + saved.keys).associateWith { p -> listOfNotNull(here[p], saved[p]).maxBy { it.heard } }

    private const val PHRASE_PARTS = 4
    private const val TIMES = 3
    private const val PAUSE_S = 15L
    private const val SAME_S = 180L
    private const val MIN_QUESTIONS = 5
    private const val MAX_QUESTIONS = 10
    private const val OPTIONS = 4
    private const val NIGHT_H = 4L
    private const val BEFORE_BED_MIN = 30L
    private const val HOME_M = 100f
    private const val MAX_UNSURE = 3
    private val USUAL_BED: LocalTime = LocalTime.of(22, 30)
}
