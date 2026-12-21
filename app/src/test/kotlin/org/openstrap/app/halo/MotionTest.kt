package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openstrap.app.halo.Mandarin.Move
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

class MotionTest {
    private val motion = Motion()
    /** Since the phone started, so never near zero. */
    private var ms = 9_000_000L

    /** Samples for [seconds] at 50 a second; [acc] gives x, y, z from the seconds since it began. */
    private fun feel(seconds: Double, inHand: Boolean = false, acc: (Double) -> Triple<Double, Double, Double>) {
        repeat((seconds * 50).toInt()) { i ->
            val (x, y, z) = acc(i / 50.0)
            motion.add(ms, x.toFloat(), y.toFloat(), z.toFloat(), inHand)
            ms += 20
        }
    }

    /** Upright in the pocket, each of [perMinute] steps a bump of [size] on gravity. */
    private fun steps(seconds: Double, perMinute: Int, size: Double) = feel(seconds) { t ->
        val w = sin(2 * PI * t * perMinute / 60)
        Triple(0.3 * w, G + if (w > 0) size * w else 0.4 * max(-1.0, -size / 4) * -w, 0.2)
    }

    private val sitting = { _: Double -> Triple(0.4, 0.5, G) }
    private val standing = { _: Double -> Triple(0.4, G, 0.6) }

    @Test fun `lying still for a while is resting, not at once`() {
        assertNull("nothing felt yet", motion.take())
        feel(10.0, acc = sitting)
        assertNull(motion.take())
        feel(12.0, acc = sitting)
        assertEquals(Move.Still, motion.take())
    }

    @Test fun `steps tell walking, jogging and running apart`() {
        steps(8.0, perMinute = 105, size = 3.0)
        assertEquals(Move.Walk, motion.take())
        steps(8.0, perMinute = 152, size = 16.0)
        assertEquals(Move.Jog, motion.take())
        steps(8.0, perMinute = 178, size = 22.0)
        assertEquals(Move.Run, motion.take())
        feel(3.0, acc = standing)
        assertNull("just stopped", motion.take())
    }

    @Test fun `quick but soft steps are still walking`() {
        steps(8.0, perMinute = 170, size = 3.0)
        assertEquals(Move.Walk, motion.take())
    }

    @Test fun `a few steps are no walk yet`() {
        feel(5.0, acc = standing)
        steps(2.0, perMinute = 105, size = 3.0)
        assertNull(motion.take())
    }

    @Test fun `a jump is weightless, then lands`() {
        feel(3.0, acc = standing)
        jump(0.3)
        assertEquals(Move.Jump, motion.take())
        assertNull("said once", motion.take())
    }

    @Test fun `the short flight between running steps is no jump`() {
        feel(3.0, acc = standing)
        jump(0.12)
        assertNull(motion.take())
    }

    private fun jump(flight: Double) {
        feel(flight) { Triple(0.2, 0.8, 0.3) }
        feel(0.1) { Triple(2.0, 28.0, 4.0) }
        feel(0.4, acc = standing)
    }

    @Test fun `the thigh going from flat to upright is standing up`() {
        feel(5.0, acc = sitting)
        rise()
        assertEquals(Move.StandUp, motion.take())
        assertNull("said once", motion.take())
    }

    @Test fun `a phone picked up to look at isn't standing up`() {
        feel(5.0, acc = sitting)
        rise(inHand = true)
        assertNull(motion.take())
    }

    @Test fun `sitting down isn't standing up`() {
        feel(5.0, acc = standing)
        feel(1.0) { t -> Triple(0.4, G * cos(t * PI / 2), G * sin(t * PI / 2)) }
        feel(3.0, acc = sitting)
        assertNull(motion.take())
    }

    private fun rise(inHand: Boolean = false) {
        feel(1.0, inHand) { t -> Triple(0.4, G * sin(t * PI / 2), G * cos(t * PI / 2)) }
        feel(3.0, inHand, standing)
    }

    @Test fun `the strap's steps count while the phone lies on the table`() {
        motion.steps(1_000)
        repeat(30) { i ->
            feel(1.0, acc = sitting)
            motion.steps(1_000 + (i + 1) * 100 / 60)
        }
        assertEquals(Move.Walk, motion.take())
    }

    @Test fun `a new day's step count isn't walking`() {
        motion.steps(9_000)
        feel(25.0, acc = sitting)
        motion.steps(3)
        assertEquals(Move.Still, motion.take())
    }

    private companion object {
        const val G = 9.81
    }
}
