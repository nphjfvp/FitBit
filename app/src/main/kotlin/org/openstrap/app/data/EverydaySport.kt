package org.openstrap.app.data

/**
 * Everyday sport: being on the way somewhere with a raised pulse, home from the shop say, which is good for you and still
 * no workout. It is kept as a kind of its own ([Workouts.EVERYDAY_SPORT]), told from a workout by where the phone was, or
 * by the strap's steps where the phone doesn't know.
 *
 * shortcut: a bus in town is as fast as a bike, so a raised pulse in one counts too; the strap's movement could tell them
 * apart. By steps alone a ride stays a suggestion and a treadmill counts as a walk.
 */
object EverydaySport {
    /** From this many steps a minute it's running, which is a workout. */
    private const val RUN_STEPS = 140
    /** About half a kilometre: less is a few steps about the house or the gym. */
    private const val MIN_STEPS = 700
    /** A place the phone is less sure of than this, in metres, says nothing about a walk. */
    private const val SURE_M = 100f
    /** Longer between two places, and nobody knows what was between them. */
    private const val MAX_LEG_S = 600L
    /** From a stroll with red lights to a quick bike, in metres a second; past it it's a car or a train. */
    private val ON_THE_WAY = 0.6..7.0
    /** As the crow flies between places, so about [MIN_STEPS]' way. */
    private const val MIN_WAY_M = 400
    private const val MINUTE_S = 60L
    private const val WEEK_S = 7 * 86_400L

    /** Everyday sport over seven days: how often, how long, and how long in the seven days [before]. */
    data class Week(val times: Int, val minutes: Int, val before: Int)

    /** A stretch of everyday sport and the metres the phone covered in it, 0 when it doesn't know. */
    data class Trip(val range: LongRange, val meters: Float)

    /** The part of the way between two places that lies in a stretch. */
    private class Leg(val seconds: Long, val meters: Double, val onTheWay: Boolean)

    /** Whether [start] to [end] was everyday sport, by the phone's [places] where they tell, else by the [steps]. */
    fun was(start: Long, end: Long, steps: Map<Long, Int>, places: List<Route.Point>): Boolean {
        val legs = legs(start, end, places)
        val known = legs.sumOf { it.seconds }
        if (2 * known < end - start) return walked(start, end, steps)
        val onTheWay = legs.filter { it.onTheWay }
        val minutes = minutes(start, end, steps)
        val ran = 2 * minutes.count { it >= RUN_STEPS } >= minutes.size
        return !ran && 2 * onTheWay.sumOf { it.seconds } >= known && onTheWay.sumOf { it.meters } >= MIN_WAY_M
    }

    /** The metres covered on the way from [start] to [end], between the phone's [places]. */
    fun meters(start: Long, end: Long, places: List<Route.Point>): Float =
        legs(start, end, places).filter { it.onTheWay }.sumOf { it.meters }.toFloat()

    private fun legs(start: Long, end: Long, places: List<Route.Point>): List<Leg> =
        places.filter { it.accuracy <= SURE_M }.zipWithNext()
            .filter { (a, b) -> b.t - a.t in 1..MAX_LEG_S && b.t > start && a.t < end }
            .map { (a, b) ->
                val seconds = b.t - a.t
                val inside = minOf(b.t, end) - maxOf(a.t, start)
                val meters = Route.meters(a, b)
                Leg(inside, meters * inside / seconds, meters > maxOf(a.accuracy, b.accuracy) && meters / seconds in ON_THE_WAY)
            }

    private fun minutes(start: Long, end: Long, steps: Map<Long, Int>) =
        (start / MINUTE_S * MINUTE_S until end step MINUTE_S).map { steps[it] ?: 0 }

    /** Whether [start] to [end] was walked: at least half its minutes at a walking pace. [steps] by the minute's start. */
    fun walked(start: Long, end: Long, steps: Map<Long, Int>): Boolean {
        val minutes = minutes(start, end, steps)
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
