package org.openstrap.app.halo

import org.openstrap.app.halo.Mandarin.Known
import org.openstrap.app.halo.Mandarin.Phrase
import java.text.Normalizer
import kotlin.random.Random

/**
 * Practice beside the daily round, with the words begun so far: putting a sentence together, saying one, and telling the
 * tones apart by ear. It leaves alone when a word is asked again, as that counts from its rounds.
 */
object Drills {
    enum class Kind { Build, Speak, Tones }

    sealed interface Task {
        val phrase: Phrase

        /** The words of [phrase], out of order. */
        data class Build(override val phrase: Phrase, val parts: List<Phrase>) : Task {
            /** Whether [built] reads like the sentence. Two equal words may have changed places. */
            fun isRight(built: List<Phrase>): Boolean = built.joinToString("") { it.hanzi } == characters(phrase.hanzi)
        }

        data class Speak(override val phrase: Phrase) : Task

        /** The pinyin of [phrase] among others that only differ in tone. */
        data class Tones(override val phrase: Phrase, val options: List<String>) : Task
    }

    /** Up to [SIZE] tasks with the [words] begun, and with the first of the list until there are [LEAST]. */
    fun round(kind: Kind, words: List<Phrase>, known: Map<String, Known>, random: Random = Random): List<Task> =
        pool(words, known).shuffled(random).mapNotNull { task(kind, it, random) }.take(SIZE)

    /** What to practise with, in learning order. */
    fun pool(words: List<Phrase>, known: Map<String, Known>): List<Phrase> {
        val (begun, rest) = words.partition { known[it.hanzi]?.memory != null }
        return begun + rest.take((LEAST - begun.size).coerceAtLeast(0))
    }

    private fun task(kind: Kind, word: Phrase, random: Random): Task? = when (kind) {
        Kind.Build -> word.example?.let { sentence ->
            val parts = parts(sentence)
            // A shuffle of three may well leave them as they were.
            if (parts.toSet().size < MIN_PARTS) null
            else Task.Build(sentence, generateSequence { parts.shuffled(random) }.first { it != parts })
        }
        // A single word is too short for the phone to make out well.
        Kind.Speak -> Task.Speak(word.example ?: word)
        Kind.Tones -> tones(word.pinyin, random)?.let { Task.Tones(word, it) }
    }

    /** The words of [sentence] the way its pinyin writes them apart, without capitals and punctuation. */
    fun parts(sentence: Phrase): List<Phrase> {
        val hanzi = characters(sentence.hanzi)
        var at = 0
        return sentence.pinyin.lowercase().split(' ').map { w -> w.filter { it.isLetter() || it == '\'' } }.filter { it.isNotEmpty() }.map {
            val from = at
            at = (at + syllables(it)).coerceAtMost(hanzi.length)
            Phrase(null, hanzi.substring(from, at), it, "")
        }
    }

    /** Vowels side by side are one syllable, as pinyin parts others by an apostrophe; an r at the end is a character of its own (儿). */
    private fun syllables(word: String): Int {
        val bare = Normalizer.normalize(word, Normalizer.Form.NFD).filter { it in 'a'..'z' || it == '\'' }
        val r = bare.endsWith('r') && bare != "er" && !bare.endsWith("'er")
        return VOWELS.findAll(bare).count().coerceAtLeast(1) + if (r) 1 else 0
    }

    /**
     * [pinyin] in four ways that only differ in tone, or null when it can't be asked: without a full tone, with more than
     * two, or with a third before a third, which is said as a second.
     */
    fun tones(pinyin: String, random: Random): List<String>? {
        val at = pinyin.indices.filter { i -> TONES.any { pinyin[i] in it } }
        if (at.size !in 1..2) return null
        val ways = at.fold(listOf(pinyin)) { all, i ->
            val vowel = TONES.first { pinyin[i] in it }
            all.flatMap { p -> vowel.map { p.replaceRange(i, i + 1, it.toString()) } }
        }.filterNot { p -> at.size == 2 && at.all { i -> TONES.any { it[THIRD] == p[i] } } }
        return when {
            pinyin !in ways -> null
            at.size == 1 -> ways
            else -> ((ways - pinyin).shuffled(random).take(OTHERS) + pinyin).shuffled(random)
        }
    }

    /** Whether one of what the phone [heard] has the [sound] of [hanzi]: it can't know whether 他 or 她 was meant. */
    fun sameSound(hanzi: String, heard: List<String>, sound: (String) -> String): Boolean {
        val wanted = sound(plain(hanzi))
        return heard.any { sound(plain(it)) == wanted }
    }

    /**
     * [text] with what is the phone's choice put one way: digits or characters, 二 or 两, 的 or 得, 哪 or 哪儿.
     * shortcut: numbers from 100 stay digits, as no sentence of the lists has one.
     */
    private fun plain(text: String) = characters(DIGITS.replace(text) { m -> m.value.toIntOrNull()?.let(::spelled) ?: m.value })
        .replace("儿", "").replace('得', '的').replace('地', '的').replace('两', '二')

    private fun spelled(n: Int): String? {
        if (n >= TEN * TEN) return null
        val tens = if (n < TEN) "" else (if (n < 2 * TEN) "" else NUMBERS[n / TEN].toString()) + "十"
        return if (n % TEN == 0 && n > 0) tens else tens + NUMBERS[n % TEN]
    }

    private fun characters(text: String) = text.filter { Character.isIdeographic(it.code) }

    /** Each vowel in its four tones. */
    private val TONES = listOf("āáǎà", "ēéěè", "īíǐì", "ōóǒò", "ūúǔù", "ǖǘǚǜ")
    private const val THIRD = 2
    private const val OTHERS = 3
    private val VOWELS = Regex("[aeiou]+")
    private val DIGITS = Regex("[0-9]+")
    private const val NUMBERS = "零一二三四五六七八九"
    private const val TEN = 10
    private const val SIZE = 10
    private const val LEAST = 50
    private const val MIN_PARTS = 3
}
