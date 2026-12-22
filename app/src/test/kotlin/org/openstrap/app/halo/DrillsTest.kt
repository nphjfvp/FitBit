package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Drills.Kind
import org.openstrap.app.halo.Mandarin.Known
import org.openstrap.app.halo.Mandarin.Phrase
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

class DrillsTest {
    private val talk = words("talk")
    private val scenes = Scenes.parse(File("src/main/res/raw/scenes.txt").readText())
    private val today = LocalDate.of(2026, 3, 18)

    private fun words(name: String) = Mandarin.words(File("src/main/res/raw/$name.txt").readText())

    private fun begun(vararg words: Phrase) = words.associate { it.hanzi to Known().answered(right = true, today) }

    private fun parts(hanzi: String, pinyin: String) = Drills.parts(Phrase(null, hanzi, pinyin, "")).map { it.hanzi to it.pinyin }

    @Test fun `a sentence comes apart the way its pinyin is written`() {
        assertEquals(listOf("你" to "nǐ", "什么" to "shénme", "时候" to "shíhou", "来" to "lái"), parts("你什么时候来？", "Nǐ shénme shíhou lái?"))
        assertEquals(listOf("你" to "nǐ", "去" to "qù", "哪儿" to "nǎr"), parts("你去哪儿？", "Nǐ qù nǎr?"))
        assertEquals(listOf("我" to "wǒ", "有" to "yǒu", "女儿" to "nǚ'ér"), parts("我有女儿。", "Wǒ yǒu nǚ'ér."))
        assertEquals(listOf("哦" to "ò", "嗯" to "ǹg", "儿子" to "érzi"), parts("哦，嗯，儿子。", "Ò, ǹg, érzi."))
    }

    @Test fun `every sentence has a syllable for each character`() {
        val all = (talk + words("hsk1")).flatMap { listOfNotNull(it, it.example) } + scenes.flatMap { s -> s.lines.map { it.phrase } }
        for (p in all) {
            val parts = Drills.parts(p)
            assertEquals(p.pinyin, p.hanzi.filter { Character.isIdeographic(it.code) }, parts.joinToString("") { it.hanzi })
            assertTrue("${p.hanzi} ${p.pinyin}", parts.all { it.hanzi.isNotEmpty() })
        }
    }

    @Test fun `a syllable is asked in its four tones, two in three other ways`() {
        assertEquals(listOf("mā", "má", "mǎ", "mà"), Drills.tones("mǎ", Random(1)))
        assertEquals("the neutral one stays", listOf("māma", "máma", "mǎma", "màma"), Drills.tones("māma", Random(1)))
        val two = Drills.tones("Zhōngguó", Random(1))!!
        assertTrue("Zhōngguó" in two)
        assertEquals(4, two.toSet().size)
        assertEquals(listOf("nǖ", "nǘ", "nǚ", "nǜ"), Drills.tones("nǚ", Random(1)))
    }

    @Test fun `tones that can't be told apart by ear aren't asked`() {
        assertNull("said as kéyǐ", Drills.tones("kěyǐ", Random(1)))
        assertNull("no tone at all", Drills.tones("ma", Random(1)))
        assertNull("too many", Drills.tones("shēngrì kuàilè", Random(1)))
        val sounds = (0..50).flatMap { Drills.tones("méiyǒu", Random(it))!! }.toSet()
        assertFalse("měiyǒu sounds the same", "měiyǒu" in sounds)
    }

    @Test fun `a drill takes the words begun, and the start of the list before there are enough`() {
        val first = Drills.round(Kind.Speak, talk, emptyMap(), Random(1))
        assertEquals(10, first.size)
        assertTrue(first.all { t -> talk.take(50).any { it == t.phrase || it.example == t.phrase } })
        val known = begun(*talk.subList(100, 200).toTypedArray())
        val later = Drills.round(Kind.Speak, talk, known, Random(1))
        assertTrue(later.all { t -> talk.subList(100, 200).any { it == t.phrase || it.example == t.phrase } })
    }

    @Test fun `each drill has what it needs`() {
        val known = begun(*talk.take(200).toTypedArray())
        for (t in Drills.round(Kind.Build, talk, known, Random(1))) {
            t as Drills.Task.Build
            assertTrue("a sentence to build", t.parts.size >= 3)
            assertEquals(Drills.parts(t.phrase).toSet(), t.parts.toSet())
            assertNotEquals("not in order already", Drills.parts(t.phrase), t.parts)
        }
        for (t in Drills.round(Kind.Tones, talk, known, Random(1))) {
            t as Drills.Task.Tones
            assertTrue(t.phrase.pinyin in t.options)
            assertEquals(4, t.options.toSet().size)
        }
        assertTrue("a whole sentence is told apart better", Drills.round(Kind.Speak, talk, known, Random(1)).any { "。" in it.phrase.hanzi })
    }

    @Test fun `what is said right sounds right, however it's written`() {
        val sound = { s: String -> s.replace("她", "ta1").replace("他", "ta1") }
        assertTrue(Drills.sameSound("他来了。", listOf("塔来了", "她来了"), sound))
        assertFalse(Drills.sameSound("他来了。", listOf("他走了"), sound))
        assertFalse("nothing heard", Drills.sameSound("他来了。", emptyList(), sound))
    }

    @Test fun `numbers the phone writes as digits count, and so does another way to write the same`() {
        val same = { hanzi: String, heard: String -> Drills.sameSound(hanzi, listOf(heard)) { it } }
        assertTrue(same("一杯咖啡。", "1杯咖啡"))
        assertTrue("liǎng or èr is up to the phone", same("我要两个。", "我要2个"))
        assertTrue(same("等我十分钟。", "等我10分钟"))
        assertTrue(same("二十五。", "25"))
        assertTrue("20 has no zero", same("二十。", "20"))
        assertTrue("哪儿 and 哪, 得 and 的", same("你说得很好。去哪儿？", "你说的很好去哪"))
        assertFalse(same("一杯咖啡。", "2杯咖啡"))
    }

    @Test fun `a sentence is built right in its order, whichever of two equal words comes first`() {
        val task = Drills.Task.Build(Phrase(null, "你好你来", "nǐ hǎo nǐ lái", ""), emptyList())
        val (you, good, again, come) = Drills.parts(task.phrase)
        assertTrue(task.isRight(listOf(again, good, you, come)))
        assertFalse(task.isRight(listOf(you, good, come, again)))
        assertFalse("not done yet", task.isRight(listOf(you, good)))
    }

    @Test fun `there is enough to practise on the first day and on either path`() {
        for (list in listOf(talk, words("hsk1"))) for (kind in Kind.entries) {
            val tasks = Drills.round(kind, list, emptyMap(), Random(1))
            assertTrue("$kind: ${tasks.size}", tasks.size >= 8)
            assertEquals("none twice", tasks.size, tasks.map { it.phrase }.toSet().size)
        }
    }

    @Test fun `a scene is a talk of two in words of the list`() {
        assertTrue(scenes.size >= 10)
        val taught = talk.flatMap { it.hanzi.toList() }.toSet()
        for (s in scenes) {
            assertTrue(s.title, s.title.isNotBlank() && s.lines.size >= 5)
            assertEquals(s.title, setOf(true, false), s.lines.map { it.second }.toSet())
            for (l in s.lines) assertEquals(s.title, "", l.phrase.hanzi.filter { Character.isIdeographic(it.code) && it !in taught })
        }
        assertEquals(scenes.size, scenes.map { it.title }.toSet().size)
    }

    @Test fun `a scene tells how much of it is known`() {
        val s = Scenes.parse("# Kurz\nA|你好！|Nǐ hǎo!|Hallo!\nkaputt\nB|你是谁？|Nǐ shì shéi?|Wer bist du?").single()
        assertEquals(2, s.lines.size)
        assertEquals(0, Scenes.known(s, emptyMap()))
        // 你, 你 and 是 of 你 好 你 是 谁.
        assertEquals(60, Scenes.known(s, begun(*talk.filter { it.hanzi in setOf("你", "是") }.toTypedArray())))
        assertEquals("heard isn't learned", 0, Scenes.known(s, mapOf("你" to Known(heard = 1, day = today))))
    }
}
