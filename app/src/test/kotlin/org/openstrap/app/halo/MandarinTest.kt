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

    @Test fun `the quiz asks today's phrases, mistakes first, with four different answers`() {
        val known = words(Move.Walk).associateWith { Known(heard = 1, day = today) } +
            (words(Move.Jump)[1] to Known(heard = 4, day = today.minusDays(5), misses = 1)) +
            (words(Move.Run)[0] to Known(heard = 4, day = today.minusDays(5)))
        val quiz = Mandarin.quiz(phrases, known, today, Random(1))
        assertEquals("today's five and the mistake", words(Move.Walk).toSet() + words(Move.Jump)[1], quiz.map { it.phrase.hanzi }.toSet())
        assertEquals(words(Move.Jump)[1], quiz.first().phrase.hanzi)
        for (q in quiz) {
            assertEquals(4, q.options.toSet().size)
            assertTrue(q.phrase in q.options)
        }
        assertEquals("both ways round", setOf(true, false), quiz.map { it.toGerman }.toSet())
    }

    @Test fun `a short day is filled up to five, a long one ends at ten`() {
        val old = phrases.take(8).associate { it.hanzi to Known(heard = 3, day = today.minusDays(2)) }
        assertEquals(5, Mandarin.quiz(phrases, old + (phrases[0].hanzi to Known(1, today)), today, Random(1)).size)
        assertEquals(10, Mandarin.quiz(phrases, phrases.associate { it.hanzi to Known(1, today) }, today, Random(1)).size)
        assertEquals("nothing heard yet", 0, Mandarin.quiz(phrases, emptyMap(), today, Random(1)).size)
    }

    @Test fun `a wrong answer brings a phrase back until it's right as often`() {
        val k = Known(heard = 1, day = today)
        assertEquals(1, k.answered(right = false).misses)
        assertEquals(0, k.answered(right = false).answered(right = true).misses)
        assertEquals(0, k.answered(right = true).misses)
        assertEquals(Known(2, today.plusDays(1), 0), k.heardOn(today.plusDays(1)))
    }

    @Test fun `what is known survives saving, and a broken line only loses itself`() {
        val known = mapOf("我跳" to Known(3, today, 1), "我在家" to Known(1, null, 0))
        assertEquals(known, Mandarin.parse(Mandarin.format(known)))
        assertEquals(mapOf("我跳" to Known(3, today, 1)), Mandarin.parse("x|y\n" + Mandarin.format(known).lines().first { "我跳" in it }))
    }

    @Test fun `a backup keeps the further of the two`() {
        val here = mapOf("我跳" to Known(3, today, 1))
        val saved = mapOf("我跳" to Known(9, today.minusDays(9), 0), "我在家" to Known(1, today, 0))
        assertEquals(saved, Mandarin.join(here, saved))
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
