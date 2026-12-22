package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Mandarin.Known
import org.openstrap.app.halo.Mandarin.Move
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

class MandarinTest {
    private val phrases = Mandarin.phrases(File("src/main/res/raw/mandarin.txt").readText())
    private val today = LocalDate.of(2026, 3, 18)

    private fun words(move: Move) = phrases.filter { it.move == move }.map { it.hanzi }

    @Test fun `every move has phrases, each phrase and meaning once`() {
        assertEquals("a line that can't be read is dropped", File("src/main/res/raw/mandarin.txt").readLines().size, phrases.size)
        for (m in Move.entries) assertTrue("$m", words(m).size >= 3)
        assertEquals(phrases.size, phrases.map { it.hanzi }.toSet().size)
        assertEquals(phrases.size, phrases.map { it.german }.toSet().size)
        assertEquals("wǒ tiào", phrases.first { it.move == Move.Jump }.pinyin)
    }

    @Test fun `a phrase comes three times before the next one is new`() {
        val (first, second) = words(Move.Walk)
        assertEquals(first, Mandarin.pick(phrases, Move.Walk, emptyMap())?.hanzi)
        assertEquals(first, Mandarin.pick(phrases, Move.Walk, mapOf(first to Known(heard = 2)))?.hanzi)
        assertEquals(second, Mandarin.pick(phrases, Move.Walk, mapOf(first to Known(heard = 3)))?.hanzi)
    }

    @Test fun `once all are known the least heard comes, a mistaken one sooner`() {
        val w = words(Move.Jump)
        val known = w.associateWith { Known(heard = 9) }
        assertEquals(w[0], Mandarin.pick(phrases, Move.Jump, known)?.hanzi)
        assertEquals(w[2], Mandarin.pick(phrases, Move.Jump, known + (w[2] to Known(heard = 9, misses = 2)))?.hanzi)
    }

    @Test fun `it speaks on a change after a short pause, and on the same move after a long one`() {
        assertTrue(Mandarin.speaks(1_000, Move.Walk, last = null, lastAt = 0))
        assertFalse(Mandarin.speaks(1_010, Move.Still, Move.Walk, 1_000))
        assertTrue(Mandarin.speaks(1_020, Move.Still, Move.Walk, 1_000))
        assertFalse(Mandarin.speaks(1_100, Move.Walk, Move.Walk, 1_000))
        assertTrue(Mandarin.speaks(1_180, Move.Walk, Move.Walk, 1_000))
        assertTrue("each jump is new", Mandarin.speaks(1_020, Move.Jump, Move.Jump, 1_000))
    }

    private val hsk = Mandarin.words(File("src/main/res/raw/hsk1.txt").readText())

    private fun asked(from: List<Mandarin.Phrase>, vararg on: Pair<Int, LocalDate>) =
        on.associate { (i, day) -> from[i].hanzi to Known().answered(right = true, day) }

    @Test fun `every word has its reading and meaning once`() {
        assertEquals("a line that can't be read is dropped", File("src/main/res/raw/hsk1.txt").readLines().size, hsk.size)
        assertEquals(294, hsk.map { it.hanzi }.toSet().size)
        assertEquals("two answers alike", hsk.size, hsk.map { it.german }.toSet().size)
        assertEquals("a word and a phrase alike", emptySet<String>(), hsk.map { it.hanzi }.toSet() intersect phrases.map { it.hanzi }.toSet())
        val (without, with) = hsk.first { it.hanzi == "谢谢" } to hsk.first { it.hanzi == "几" }
        assertNull(without.example)
        assertEquals("Wie viele seid ihr in der Familie?", with.example?.german)
        for (w in hsk) assertTrue(w.hanzi, listOf(w.hanzi, w.pinyin, w.german).all { it.isNotBlank() })
    }

    @Test fun `due is what was heard but never asked, and what may be forgotten by now`() {
        val known = asked(hsk, 0 to today, 1 to today.minusDays(2), 2 to today.minusDays(9)) +
            (phrases[0].hanzi to Known(heard = 1, day = today)) + (phrases[1].hanzi to Known())
        assertEquals(listOf(hsk[2], hsk[1], phrases[0]), Mandarin.due(hsk + phrases, known, today))
        assertEquals("nothing yet", 0, Mandarin.due(hsk + phrases, emptyMap(), today).size)
    }

    @Test fun `new words come in order, so many a day`() {
        assertEquals(hsk.take(5), Mandarin.fresh(hsk, emptyMap(), today, perDay = 5))
        val known = asked(hsk, 0 to today.minusDays(1), 1 to today, 2 to today)
        assertEquals("two were new today", hsk.subList(3, 6), Mandarin.fresh(hsk, known, today, perDay = 5))
        assertEquals("fewer than already begun", 0, Mandarin.fresh(hsk, known, today, perDay = 1).size)
        val again = known + (hsk[0].hanzi to known.getValue(hsk[0].hanzi).answered(right = true, today))
        assertEquals("asked again isn't new", 3, Mandarin.fresh(hsk, again, today, perDay = 5).size)
    }

    @Test fun `a round shows the new words, then asks what is due and the new ones last`() {
        val known = asked(hsk, 0 to today.minusDays(3), 1 to today.minusDays(3)) + (phrases[0].hanzi to Known(heard = 1, day = today))
        val round = Mandarin.round(phrases, hsk, known, today, perDay = 3, Random(1))
        assertEquals(hsk.subList(2, 5), round.new)
        val asked = round.questions.map { it.phrase }
        assertEquals(setOf(hsk[0], hsk[1], phrases[0]), asked.take(3).toSet())
        assertEquals(hsk.subList(2, 5).toSet(), asked.drop(3).toSet())
        for (q in round.questions) {
            assertEquals(4, q.options.toSet().size)
            assertTrue(q.phrase in q.options)
            assertEquals("words among words", q.phrase.move == null, q.options.all { it.move == null })
        }
        assertEquals("both ways round", setOf(true, false), round.questions.map { it.toGerman }.toSet())
    }

    @Test fun `a long pause is caught up in rounds of twenty`() {
        val known = hsk.take(50).associate { it.hanzi to Known().answered(right = true, today.minusDays(90)) }
        val round = Mandarin.round(phrases, hsk, known, today, perDay = 5, Random(1))
        assertEquals("first what is due", emptyList<Mandarin.Phrase>(), round.new)
        assertEquals(20, round.questions.size)
    }

    @Test fun `the evening reminds of phrases of the day, and of what is due while learning goes on`() {
        assertFalse(Mandarin.reminds(emptyMap(), today))
        assertTrue(Mandarin.reminds(mapOf("我跳" to Known(1, today)), today))
        assertFalse("heard the day before", Mandarin.reminds(mapOf("我跳" to Known(1, today.minusDays(1))), today))
        assertTrue(Mandarin.reminds(asked(hsk, 0 to today.minusDays(2)), today))
        assertFalse("nothing due", Mandarin.reminds(asked(hsk, 0 to today.minusDays(1)), today))
        assertFalse("given up weeks ago", Mandarin.reminds(asked(hsk, 0 to today.minusDays(8)), today))
    }

    @Test fun `a wrong answer brings a phrase back until it's right as often`() {
        val k = Known(heard = 1, day = today)
        assertEquals(1, k.answered(right = false, today).misses)
        assertEquals("right at last in the same round", 1, k.answered(right = false, today).answered(right = true, today).misses)
        assertEquals(0, k.answered(right = false, today).answered(right = true, today.plusDays(1)).misses)
        assertEquals(0, k.answered(right = true, today).misses)
        assertEquals(Known(2, today.plusDays(1), 0), k.heardOn(today.plusDays(1)))
    }

    @Test fun `what is known survives saving, and a broken line only loses itself`() {
        val known = mapOf("我跳" to Known(3, today, 1), "我在家" to Known(1, null, 0))
        assertEquals(known, Mandarin.parse(Mandarin.format(known)))
        val learned = asked(hsk, 0 to today).mapValues { (_, k) -> k.answered(right = false, today.plusDays(2)) }
        assertEquals(learned, Mandarin.parse(Mandarin.format(learned)))
        assertEquals("the day it was new", today, learned.values.single().since)
        assertEquals(mapOf("我跳" to Known(3, today, 1)), Mandarin.parse("x|y\n" + Mandarin.format(known).lines().first { "我跳" in it }))
    }

    @Test fun `a backup keeps the further of the two`() {
        val here = mapOf("我跳" to Known(3, today, 1))
        val saved = mapOf("我跳" to Known(9, today.minusDays(9), 0), "我在家" to Known(1, today, 0))
        assertEquals(saved, Mandarin.join(here, saved))
        val learned = mapOf("我跳" to Known(1, today).answered(right = true, today))
        assertEquals("the one asked later", saved + learned, Mandarin.join(learned, saved))
    }

    @Test fun `the quiz comes half an hour before bed, over midnight too`() {
        assertEquals(today.atTime(22, 45), Mandarin.quizAt(today, LocalTime.of(23, 15)))
        assertEquals(today.plusDays(1).atTime(0, 10), Mandarin.quizAt(today, LocalTime.of(0, 40)))
        assertEquals(today.atTime(23, 40), Mandarin.quizAt(today, LocalTime.of(0, 10)))
        assertEquals("no nights yet", today.atTime(22, 0), Mandarin.quizAt(today, null))
    }

    @Test fun `after midnight it is still the day before`() {
        assertEquals(today, Mandarin.day(today.plusDays(1).atTime(0, 30)))
        assertEquals(today, Mandarin.day(today.atTime(4, 0)))
    }

    @Test fun `far from home ends it, an unsure place waits a little`() {
        assertEquals(0, Mandarin.away(misses = 2, metres = 90f, accuracy = 20f))
        assertEquals(0, Mandarin.away(misses = 0, metres = 160f, accuracy = 80f))
        assertNull("gone", Mandarin.away(misses = 0, metres = 300f, accuracy = 20f))
        assertNull("a vague fix far off is gone too", Mandarin.away(misses = 0, metres = 900f, accuracy = 2_000f))
        assertEquals(1, Mandarin.away(misses = 0, metres = null, accuracy = null))
        assertNull(Mandarin.away(misses = 2, metres = null, accuracy = null))
    }
}
