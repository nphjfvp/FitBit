package org.openstrap.app.halo

/**
 * The movement reminder: a buzz after an hour in the day with hardly a step, counted on the strap's live step total.
 * It starts the hour again on each buzz, on walking, on a new day's count and while it should stay quiet.
 */
object MoveReminder {
    /** The hours it may buzz in: from 08:00 to before 21:00. */
    const val FROM_HOUR = 8
    const val TO_HOUR = 21

    /** How often the phone looks. */
    const val CHECK_S = 900L

    private const val SITTING_S = 3600L

    /** Steps that count as having moved: a short walk, not a few steps to the kitchen and back. */
    private const val MOVED_STEPS = 50

    /** A rising pair of buzzes. */
    val PATTERN = listOf(300, 200, 600)

    /** Since when (epoch seconds) nobody walked, and the day's step total then. */
    data class State(val since: Long, val steps: Int)

    /**
     * The next state and whether to buzz now, from the last [state], the time [now], the strap's [steps] today (null
     * when unknown), the [hour] of the day and [quiet] (not worn, asleep, in a workout or not connected).
     */
    fun check(state: State?, now: Long, steps: Int?, hour: Int, quiet: Boolean): Pair<State, Boolean> {
        val fresh = State(now, steps ?: 0)
        return when {
            steps == null -> (state ?: fresh) to false
            state == null || quiet || hour !in FROM_HOUR until TO_HOUR -> fresh to false
            steps < state.steps || steps - state.steps >= MOVED_STEPS -> fresh to false
            now - state.since >= SITTING_S -> fresh to true
            else -> state to false
        }
    }
}
