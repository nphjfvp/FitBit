package org.openstrap.app.ui.glow

/* The search on All metrics (board HaloAllMetrics, "Search metrics"): the filter over the index. */

/** [text] lowercased with accents and other combining marks removed, so "Résting" and "resting" are the same word. */
internal fun foldForSearch(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/**
 * The index narrowed to [query] (board HaloAllMetrics, "Search metrics"). The query's words, case and accents aside,
 * must each be found inside a word of a row's name; a query that matches a group's title the same way keeps that
 * whole group. Groups with no row left are dropped, and a blank query keeps everything.
 */
fun filterIndex(groups: List<IndexGroup>, query: String): List<IndexGroup> {
    val words = foldForSearch(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return groups
    fun hits(text: String): Boolean {
        val parts = foldForSearch(text).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.all { w -> parts.any { it.contains(w) } }
    }
    return groups.mapNotNull { g ->
        if (hits(g.title)) g else g.rows.filter { hits(it.name) }.takeIf { it.isNotEmpty() }?.let { IndexGroup(g.title, it) }
    }
}
