package org.openstrap.app.halo

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * How well one thing is remembered, after FSRS-6 with its default weights (py-fsrs 6.3.4, MIT): the [stability] is the
 * days until nine in ten such things are still known, the [difficulty] goes from 1 to 10, [day] is the last answer's.
 *
 * shortcut: every right answer counts as "good", none as easy or hard; ask for more once the quiz tells them apart.
 */
@Suppress("MagicNumber") // The places of FSRS's weights, as it numbers them.
data class Memory(val stability: Double, val difficulty: Double, val day: LocalDate) {
    /** When to ask again. */
    val due: LocalDate get() = day.plusDays((stability / FACTOR * (KEPT.pow(1 / DECAY) - 1)).roundToLong().coerceAtLeast(1))

    /** Three weeks and more without asking. */
    val firm: Boolean get() = stability >= FIRM_DAYS

    fun answered(right: Boolean, on: LocalDate): Memory {
        val days = ChronoUnit.DAYS.between(day, on).coerceAtLeast(0)
        val next = when {
            days == 0L -> sameDay(right)
            right -> recalled(chance(days))
            else -> forgotten(chance(days))
        }
        return Memory(next.coerceAtLeast(LEAST), harder(right), on)
    }

    /** How likely it is still known after [days]. */
    private fun chance(days: Long) = (1 + FACTOR * days / stability).pow(DECAY)

    private fun sameDay(right: Boolean): Double {
        val grown = exp(W[17] * ((if (right) GOOD else AGAIN) - GOOD + W[18])) * stability.pow(-W[19])
        return stability * if (right) grown.coerceAtLeast(1.0) else grown
    }

    private fun recalled(chance: Double) =
        stability * (1 + exp(W[8]) * (HARDEST + 1 - difficulty) * stability.pow(-W[9]) * (exp((1 - chance) * W[10]) - 1))

    private fun forgotten(chance: Double) = minOf(
        W[11] * difficulty.pow(-W[12]) * ((stability + 1).pow(W[13]) - 1) * exp((1 - chance) * W[14]),
        stability / exp(W[17] * W[18]),
    )

    private fun harder(right: Boolean): Double {
        val step = -W[6] * ((if (right) GOOD else AGAIN) - GOOD) * (HARDEST - difficulty) / (HARDEST - EASIEST)
        return (W[7] * firstDifficulty(EASY) + (1 - W[7]) * (difficulty + step)).coerceIn(EASIEST, HARDEST)
    }

    companion object {
        fun first(right: Boolean, on: LocalDate): Memory {
            val rating = if (right) GOOD else AGAIN
            return Memory(W[rating.toInt() - 1], firstDifficulty(rating).coerceIn(EASIEST, HARDEST), on)
        }

        private fun firstDifficulty(rating: Double) = W[4] - exp(W[5] * (rating - 1)) + 1

        private val W = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483,
            0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
        private const val AGAIN = 1.0
        private const val GOOD = 3.0
        private const val EASY = 4.0
        private const val EASIEST = 1.0
        private const val HARDEST = 10.0
        private const val LEAST = 0.001
        private const val FIRM_DAYS = 21.0

        /** The share still known when it's asked again. */
        private const val KEPT = 0.9
        private val DECAY = -W[20]
        private val FACTOR = KEPT.pow(1 / DECAY) - 1
    }
}
