package org.openstrap.app.halo

import org.openstrap.app.halo.Mandarin.Move
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What you are doing, from the accelerometer of the phone in the pocket and the strap's step count. It is fed and asked
 * from two threads.
 *
 * shortcut: sitting and standing still are both [Move.Still], and the limits are from textbook gaits, not measured on
 * this phone; tune them with a recording if it mixes things up.
 */
class Motion {
    private class Peak(val at: Long, val height: Float)

    private var now = 0L
    private var gravity: FloatArray? = null
    private var smooth = 0f

    /** The step under way: how high it went so far, or null between steps. */
    private var rising: Float? = null
    private val peaks = ArrayDeque<Peak>()

    /** The strap's step count as it came in, over the last [STRAP_MS]. */
    private val counts = ArrayDeque<Pair<Long, Int>>()
    private var restless = 0L

    private var weightless: Long? = null
    private var landingUntil = 0L

    private var flatSince: Long? = null
    private var flatEnd: Long? = null
    private var uprightSince: Long? = null
    private var moment: Move? = null

    /** A sample in m/s² at [ms]; y is the phone's long side. [inHand]: it's being looked at, so its tilt says nothing. */
    @Synchronized
    fun add(ms: Long, x: Float, y: Float, z: Float, inHand: Boolean) {
        val dt = (ms - now).coerceIn(0, MAX_STEP_MS).toFloat()
        now = ms
        // The clock runs since the phone started: calm counts from the first sample.
        if (gravity == null) restless = ms
        val size = sqrt(x * x + y * y + z * z)
        step(size - G, dt)
        flight(size)
        tilt(floatArrayOf(x, y, z), dt, inHand)
    }

    /** The strap's step count of the day, which starts again at midnight. */
    @Synchronized
    fun steps(total: Int) {
        val last = counts.lastOrNull()?.second
        if (last != null && total < last) counts.clear()
        if (last != null && total > last) restless = now
        counts.addLast(now to total)
        while (counts.first().first < now - STRAP_MS) counts.removeFirst()
    }

    /** What is going on: a jump or standing up once, else what has lasted; null while it isn't clear. */
    @Synchronized
    fun take(): Move? {
        moment?.let {
            moment = null
            return it
        }
        return felt() ?: counted() ?: Move.Still.takeIf { now - restless >= STILL_MS }
    }

    /** The steps the phone feels. */
    private fun felt(): Move? {
        if (peaks.size < MIN_STEPS || now - peaks.last().at > STEP_GAP_MS) return null
        val hard = peaks.map { it.height }.sorted()[peaks.size / 2] >= HARD
        return gait((peaks.size - 1) * MINUTE_MS / (peaks.last().at - peaks.first().at), hard)
    }

    /** The steps the strap counts, for a phone that lies on the table. */
    private fun counted(): Move? {
        val (from, before) = counts.firstOrNull() ?: return null
        val (to, after) = counts.last()
        val fresh = to - from >= STRAP_SPAN_MS && now - to <= STRAP_FRESH_MS
        return if (fresh) gait((after - before) * MINUTE_MS / (to - from), hard = true) else null
    }

    private fun gait(perMinute: Float, hard: Boolean): Move? = when {
        perMinute < WALK -> null
        !hard || perMinute < JOG -> Move.Walk
        perMinute < RUN -> Move.Jog
        else -> Move.Run
    }

    /** Each rise over gravity that isn't too close to the one before is a step. */
    private fun step(over: Float, dt: Float) {
        if (abs(over) > CALM) restless = now
        smooth += (over - smooth) * dt / (SMOOTH_MS + dt)
        val high = rising
        when {
            high != null && smooth < DOWN -> {
                rising = null
                if (now - (peaks.lastOrNull()?.at ?: -STEP_GAP_MS) >= MIN_STEP_MS) peaks.addLast(Peak(now, high))
            }
            high != null -> rising = maxOf(high, smooth)
            smooth > UP -> rising = smooth
        }
        while (peaks.isNotEmpty() && peaks.first().at < now - WINDOW_MS) peaks.removeFirst()
    }

    /** A jump: nothing carries the phone for longer than between two running steps, then it lands hard. */
    private fun flight(size: Float) {
        val from = weightless
        when {
            size < FREE -> if (from == null) weightless = now
            from != null -> {
                weightless = null
                if (now - from >= FLIGHT_MS) landingUntil = now + LANDING_MS
            }
        }
        if (now < landingUntil && size > LANDING) {
            landingUntil = 0
            moment = Move.Jump
        }
    }

    /** Standing up: the thigh, and the phone on it, goes from flat to upright and stays there. */
    private fun tilt(acc: FloatArray, dt: Float, inHand: Boolean) {
        val g = gravity ?: acc.copyOf().also { gravity = it }
        for (i in g.indices) g[i] += (acc[i] - g[i]) * dt / (TILT_MS + dt)
        val upright = abs(g[1]) / sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).coerceAtLeast(1f)
        if (inHand) {
            flatSince = null
            flatEnd = null
        }
        if (upright < FLAT) {
            if (!inHand && flatSince == null) flatSince = now
            if (now - (flatSince ?: now) >= SAT_MS) flatEnd = now
        } else flatSince = null
        if (upright <= UPRIGHT) uprightSince = null
        else if (uprightSince == null) uprightSince = now
        val up = uprightSince ?: return
        val sat = flatEnd ?: return
        if (up - sat > RISE_MS) flatEnd = null
        else if (now - up >= STOOD_MS) {
            flatEnd = null
            moment = Move.StandUp
        }
    }

    private companion object {
        const val G = 9.81f
        const val MAX_STEP_MS = 100L
        const val MINUTE_MS = 60_000f

        const val CALM = 0.8f
        const val STILL_MS = 20_000L

        const val SMOOTH_MS = 40f
        const val UP = 1f
        const val DOWN = 0.3f
        const val MIN_STEP_MS = 250L
        const val STEP_GAP_MS = 1_200L
        const val WINDOW_MS = 6_000L
        const val MIN_STEPS = 6
        /** A jogging step hits harder than any walking one. */
        const val HARD = 6f
        const val WALK = 50f
        const val JOG = 140f
        const val RUN = 165f

        const val STRAP_MS = 30_000L
        const val STRAP_SPAN_MS = 10_000L
        const val STRAP_FRESH_MS = 12_000L

        const val FREE = 4f
        const val FLIGHT_MS = 200L
        const val LANDING_MS = 500L
        const val LANDING = 16f

        const val TILT_MS = 200f
        const val FLAT = 0.5f
        const val UPRIGHT = 0.8f
        const val SAT_MS = 3_000L
        const val RISE_MS = 3_000L
        const val STOOD_MS = 1_000L
    }
}
