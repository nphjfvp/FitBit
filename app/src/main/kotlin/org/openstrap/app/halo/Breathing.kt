package org.openstrap.app.halo

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.data.catching
import kotlin.math.roundToInt

/** Slow breathing led by the strap: one buzz to breathe in, two to breathe out, and the pulse before and after. */
object Breathing {
    /** Six breaths a minute, the longer part out. */
    @Suppress("MagicNumber") // The rhythm itself.
    enum class Phase(val seconds: Int) { In(4), Out(6) }

    /**
     * How the strap tells, from not at all to strongest, as vibrate and pause milliseconds: [into] a breath, [out] of it and
     * once it's [over]. The strap takes no strength for a buzz and has no setting for it, so a gentler one is a shorter one.
     */
    @Suppress("MagicNumber") // The buzzes themselves.
    enum class Feel(private val into: List<Int>, private val out: List<Int>, val over: List<Int>) {
        Off(emptyList(), emptyList(), emptyList()),
        Soft(listOf(60), listOf(60, 200, 60), listOf(60, 200, 60, 200, 60)),
        Medium(listOf(150), listOf(110, 200, 110), listOf(300)),
        Strong(listOf(450), listOf(150, 200, 150), listOf(800)),
        ;

        fun pattern(phase: Phase): List<Int> = if (phase == Phase.In) into else out
    }

    sealed interface State {
        /** Sitting still for [MEASURE_S] while the pulse is read, before or [after] the breathing. */
        data class Measure(val after: Boolean) : State

        /** This [phase] of a breath, [left] seconds before the end; [felt] is false when the strap didn't take its buzz. */
        data class Breathe(val phase: Phase, val left: Int, val felt: Boolean) : State

        /** The mean pulse [before] and [after], null when too little of it came. */
        data class Done(val before: Int?, val after: Int?, val felt: Boolean) : State
    }

    const val MEASURE_S = 30

    /** Fewer readings than this are no pulse. */
    private const val LEAST = 10
    private const val MINUTE_S = 60
    private const val MS = 1_000L

    /** One session of [minutes], state by state; it ends with whoever collects it. */
    fun session(minutes: Int, feel: Feel, buzz: suspend (List<Int>) -> Unit, pulse: Flow<Int>): Flow<State> = channelFlow {
        var felt = true
        var sending: Job? = null
        // Beside the breathing, and left out while the one before is still on its way: a slow strap must not slow it.
        fun tell(pattern: List<Int>) {
            if (pattern.isNotEmpty() && sending?.isActive != true) sending = launch { felt = catching { buzz(pattern) }.isSuccess }
        }
        send(State.Measure(after = false))
        val before = measure(pulse)
        var left = minutes * MINUTE_S
        while (left > 0) for (phase in Phase.entries) {
            tell(feel.pattern(phase))
            send(State.Breathe(phase, left, felt))
            delay(phase.seconds * MS)
            left -= phase.seconds
        }
        tell(feel.over)
        send(State.Measure(after = true))
        send(State.Done(before, measure(pulse), felt))
    }

    private suspend fun measure(pulse: Flow<Int>): Int? {
        val read = mutableListOf<Int>()
        withTimeoutOrNull(MEASURE_S * MS) {
            pulse.collect { read += it }
            // A stream that ends early still leaves the time to sit.
            delay(MEASURE_S * MS)
        }
        return read.takeIf { it.size >= LEAST }?.average()?.roundToInt()
    }
}
