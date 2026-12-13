package org.openstrap.app.halo

/** Find my phone's gesture: the strap taken off and put on again, twice, within [WINDOW_S]. Once could be adjusting it. */
object WearGesture {
    const val WINDOW_S = 30L

    private const val CHANGES = 4

    /** Whether the last [changes] (epoch seconds, worn) are off, on, off, on within [WINDOW_S]. */
    fun twiceOffAndOn(changes: List<Pair<Long, Boolean>>): Boolean {
        val last = changes.takeLast(CHANGES)
        return last.map { it.second } == listOf(false, true, false, true) && last.last().first - last.first().first <= WINDOW_S
    }
}
