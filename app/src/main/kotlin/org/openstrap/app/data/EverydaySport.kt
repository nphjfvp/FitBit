package org.openstrap.app.data

/**
 * Everyday sport: walking somewhere with a raised pulse, home from the shop say, which is good for you and still no
 * workout. It is kept as a kind of its own ([Workouts.EVERYDAY_SPORT]), told from a workout by the strap's steps.
 *
 * shortcut: steps stand in for the way covered, as the app has no route unless a workout records. A ride has no steps
 * and stays a suggestion, and a treadmill outside the gym counts as a walk; a background location would tell them apart.
 */
object EverydaySport {
    /** From this many steps a minute it's running, which is a workout. */
    private const val RUN_STEPS = 140
    /** About half a kilometre: less is a few steps about the house or the gym. */
    private const val MIN_STEPS = 700
    private const val MINUTE_S = 60L
    private const val WEEK_S = 7 * 86_400L

    /** Everyday sport over seven days: how often, how long, and how long in the seven days [before]. */
    data class Week(val times: Int, val minutes: Int, val before: Int)

    /** Whether [start] to [end] was walked: at least half its minutes at a walking pace. [steps] by the minute's start. */
    fun walked(start: Long, end: Long, steps: Map<Long, Int>): Boolean {
        val minutes = (start / MINUTE_S * MINUTE_S until end step MINUTE_S).map { steps[it] ?: 0 }
        val walking = minutes.count { it in Recovery.LOAD_WALK_STEPS until RUN_STEPS }
        return minutes.sum() >= MIN_STEPS && 2 * walking >= minutes.size
    }

    /** The seven days up to [until] and the seven before, from what was [done] as (start, seconds). */
    fun week(done: List<Pair<Long, Long>>, until: Long): Week {
        val now = done.filter { it.first in until - WEEK_S until until }
        val before = done.filter { it.first in until - 2 * WEEK_S until until - WEEK_S }
        fun minutes(of: List<Pair<Long, Long>>) = (of.sumOf { it.second } / MINUTE_S).toInt()
        return Week(now.size, minutes(now), minutes(before))
    }
}
