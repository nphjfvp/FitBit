package org.openstrap.app.halo

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs
import kotlin.random.Random

/**
 * Learning Mandarin, by moving and word by word: while a learning time runs at home, a short phrase says what you are
 * doing right now; a round a day brings a few new words and asks what may be forgotten by now ([Memory]). This is what to
 * say when, what to ask, and what is known by now.
 */
@Suppress("TooManyFunctions") // What to say, what to ask, and the log of both.
object Mandarin {
    /** What the phone in the pocket and the strap can tell apart ([Motion]). */
    enum class Move(val key: String, val moment: Boolean = false) {
        Still("still"), Walk("walk"), Jog("jog"), Run("run"),

        /** A [moment] is over as soon as it's noticed, so each one is new. */
        StandUp("stand", true), Jump("jump", true),
    }

    /** Which words come next: those films say most often, or level 1 of the HSK exam. What was begun on one is known on the other. */
    enum class Path { Talk, Hsk }

    /**
     * A phrase for a [move], or a word, which has none but may come with an [example] and with its [share] of all the
     * words said in films, in percent.
     */
    data class Phrase(
        val move: Move?,
        val hanzi: String,
        val pinyin: String,
        val german: String,
        val example: Phrase? = null,
        val share: Double = 0.0,
    )

    /**
     * How often a phrase was heard, the last day it was, and its wrong answers not yet made good; once it was asked, how
     * well it's remembered and [since] when. Hearing it alone is no answer.
     */
    data class Known(
        val heard: Int = 0,
        val day: LocalDate? = null,
        val misses: Int = 0,
        val memory: Memory? = null,
        val since: LocalDate? = null,
    ) {
        fun heardOn(date: LocalDate) = copy(heard = heard + 1, day = date)

        fun answered(right: Boolean, on: LocalDate) = copy(
            // Right again within the round is only short-term, so the phrase stays a mistaken one for the day.
            misses = if (!right) misses + 1 else if (memory?.day == on) misses else (misses - 1).coerceAtLeast(0),
            memory = memory?.answered(right, on) ?: Memory.first(right, on), since = since ?: on,
        )
    }

    /** What does it mean, read or only heard, as a word or in a sentence; or how do you say it. */
    enum class Ask { Read, Hear, Sentence, Say }

    /** Asks for [phrase], with the [right] one of the [options]: itself, or a sentence with it. */
    data class Question(val phrase: Phrase, val options: List<Phrase>, val ask: Ask, val right: Phrase = phrase) {
        val byEar: Boolean get() = ask == Ask.Hear || ask == Ask.Sentence
    }

    /** A round of learning: the words to look at first, then what to ask. */
    data class Round(val new: List<Phrase>, val questions: List<Question>)

    /** The phrases of res/raw/mandarin.txt: a line each, its move, characters, pinyin and meaning. */
    fun phrases(text: String): List<Phrase> = text.lines().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size != PHRASE_PARTS) return@mapNotNull null
        val (key, hanzi, pinyin) = parts
        Move.entries.firstOrNull { it.key == key }?.let { Phrase(it, hanzi, pinyin, german = parts.last()) }
    }

    /**
     * The words of res/raw/talk.txt or hsk1.txt in learning order: characters, pinyin and meaning, some with an example's,
     * and in the talk list the share.
     */
    fun words(text: String): List<Phrase> = text.lines().mapNotNull { line ->
        val all = line.split('|')
        val parts = all.chunked(WORD_PARTS).filter { it.size == WORD_PARTS }
        val rest = all.drop(parts.size * WORD_PARTS)
        val share = if (rest.isEmpty()) 0.0 else rest.singleOrNull()?.toDoubleOrNull()
        if (parts.size !in 1..2 || share == null) return@mapNotNull null
        val (word, example) = parts.map { (hanzi, pinyin, german) -> Phrase(null, hanzi, pinyin, german) }.let { it[0] to it.getOrNull(1) }
        word.copy(example = example, share = share)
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

    /** What to ask by [day], the longest due first: what was asked before, and phrases heard but never asked. */
    fun due(all: List<Phrase>, known: Map<String, Known>, day: LocalDate): List<Phrase> = all.mapNotNull { p ->
        val k = known[p.hanzi]
        (k?.memory?.due ?: k?.day)?.takeIf { it <= day }?.let { p to it }
    }.sortedBy { it.second }.map { it.first }

    /** The next new [words], [perDay] of them less those already begun [today]. */
    fun fresh(words: List<Phrase>, known: Map<String, Known>, today: LocalDate, perDay: Int): List<Phrase> {
        val begun = words.count { known[it.hanzi]?.since == today }
        return words.filter { known[it.hanzi]?.memory == null }.take((perDay - begun).coerceAtLeast(0))
    }

    /**
     * A round for [today]: [MAX_DUE] of what is due at most, from any of the [lists], and new words of the first unless
     * more than that is waiting. With [hears] the meaning is asked for by ear.
     */
    fun round(
        lists: List<List<Phrase>>,
        known: Map<String, Known>,
        today: LocalDate,
        perDay: Int,
        hears: Boolean,
        random: Random = Random,
    ): Round {
        val due = due(lists.flatten().distinctBy { it.hanzi }, known, today)
        val new = if (due.size > MAX_DUE) emptyList() else fresh(lists.first(), known, today, perDay)
        val asked = due.take(MAX_DUE).shuffled(random) + new.shuffled(random)
        return Round(
            new,
            asked.mapIndexed { i, p ->
                val list = lists.first { p in it }
                val sentence = if (hears && i % 2 == 0) sentences(list, p, known).randomOrNull(random) else null
                val right = sentence ?: p
                // By ear 他 and 她 are the same.
                val others = near(list, p).mapNotNull { if (sentence == null) it else it.example }
                    .filter { it != right && !(hears && it.pinyin.equals(right.pinyin, ignoreCase = true)) }.take(NEAR)
                val ask = when {
                    i % 2 == 1 -> Ask.Say
                    !hears -> Ask.Read
                    else -> if (sentence == null) Ask.Hear else Ask.Sentence
                }
                Question(p, (others.shuffled(random).take(OPTIONS - 1) + right).shuffled(random), ask, right)
            },
        )
    }

    /** The sentences to hear [p] in once it's begun: its own and those of other words begun, as a changing one teaches more. */
    private fun sentences(list: List<Phrase>, p: Phrase, known: Map<String, Known>): List<Phrase> =
        if (known[p.hanzi]?.memory == null) emptyList()
        else list.filter { known[it.hanzi]?.memory != null }.mapNotNull { it.example }
            .filter { e -> e == p.example || p.hanzi in e.hanzi && Drills.parts(e).any { it.hanzi == p.hanzi } }

    /** The others of [all], those learned about when [p] was first, so a wrong answer isn't the only stranger. */
    private fun near(all: List<Phrase>, p: Phrase): List<Phrase> {
        val at = all.indexOf(p)
        return all.withIndex().filter { it.index != at }.sortedBy { abs(it.index - at) }.map { it.value }
    }

    /** Whether the evening of [day] tells of the quiz: after phrases heard, or if something is due and learning still goes on. */
    fun reminds(known: Map<String, Known>, day: LocalDate): Boolean {
        val memories = known.values.mapNotNull { it.memory }
        return known.values.any { it.day == day } ||
            memories.any { it.due <= day } && memories.any { it.day >= day.minusDays(GIVEN_UP_DAYS) }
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

    /** A line each: the characters, how often and when heard, the misses and, once asked, since when and the [Memory]. */
    fun format(known: Map<String, Known>): String = known.entries.joinToString("\n") { (hanzi, k) ->
        val memory = k.memory?.let { listOf(k.since?.toEpochDay() ?: "", it.day.toEpochDay(), it.stability, it.difficulty) }
        (listOf(hanzi, k.heard, k.day?.toEpochDay() ?: "", k.misses) + memory.orEmpty()).joinToString("|")
    }

    fun parse(text: String?): Map<String, Known> = text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split('|')
        val numbers = parts.drop(1).map { it.toLongOrNull() }
        val heard = numbers.getOrNull(0)?.toInt()
        val misses = numbers.getOrNull(2)?.toInt()
        if (heard == null || misses == null) return@mapNotNull null
        val day = { i: Int -> numbers.getOrNull(i)?.let(LocalDate::ofEpochDay) }
        parts[0] to Known(heard, day(1), misses, memory(day(ASKED), parts.drop(ASKED + 2)), day(ASKED - 1))
    }.toMap()

    private fun memory(day: LocalDate?, parts: List<String>): Memory? {
        val numbers = parts.mapNotNull { it.toDoubleOrNull() }
        return if (day == null || numbers.size != 2) null else Memory(numbers[0], numbers[1], day)
    }

    /** Two logs in one: of each phrase the one asked later or, as neither was, heard more often. */
    fun join(here: Map<String, Known>, saved: Map<String, Known>): Map<String, Known> = (here.keys + saved.keys).associateWith { p ->
        listOfNotNull(here[p], saved[p]).maxWith(compareBy({ it.memory?.day ?: LocalDate.MIN }, { it.heard }))
    }

    private const val PHRASE_PARTS = 4
    private const val WORD_PARTS = 3

    /** Where the last answer's day stands among a line's numbers. */
    private const val ASKED = 4
    private const val TIMES = 3
    private const val PAUSE_S = 15L
    private const val SAME_S = 180L
    private const val MAX_DUE = 20
    private const val OPTIONS = 4
    private const val NEAR = 10
    private const val GIVEN_UP_DAYS = 7L
    private const val NIGHT_H = 4L
    private const val BEFORE_BED_MIN = 30L
    private const val HOME_M = 100f
    private const val MAX_UNSURE = 3
    private val USUAL_BED: LocalTime = LocalTime.of(22, 30)
}
