package org.openstrap.app.halo

import org.openstrap.app.halo.Mandarin.Known
import org.openstrap.app.halo.Mandarin.Phrase

/** Short talks of two people, everyday ones and such as films have, in the words of the talk list. */
object Scenes {
    /** What one of the two says, the [second] or the first. */
    data class Line(val second: Boolean, val phrase: Phrase)

    data class Scene(val title: String, val lines: List<Line>)

    /** The scenes of res/raw/scenes.txt: "# title", then a line each: A or B, characters, pinyin and meaning. */
    fun parse(text: String): List<Scene> = text.split(Regex("^# ", RegexOption.MULTILINE)).filter { it.isNotBlank() }.map { scene ->
        val rows = scene.lines()
        Scene(
            rows.first(),
            rows.drop(1).map { it.split('|') }.filter { it.size == PARTS }.map { row ->
                val (hanzi, pinyin, german) = row.drop(1)
                Line(row.first() == "B", Phrase(null, hanzi, pinyin, german))
            },
        )
    }

    /** How much of [scene] is known, in percent: the words made only of characters from words already begun. */
    fun known(scene: Scene, known: Map<String, Known>): Int {
        val begun = known.filterValues { it.memory != null }.keys.flatMap { it.toList() }.toSet()
        val words = scene.lines.flatMap { Drills.parts(it.phrase) }
        return words.count { w -> w.hanzi.all { it in begun } } * PERCENT / words.size.coerceAtLeast(1)
    }

    private const val PARTS = 4
    private const val PERCENT = 100
}
