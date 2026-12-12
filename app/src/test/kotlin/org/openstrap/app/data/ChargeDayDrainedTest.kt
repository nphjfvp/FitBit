package org.openstrap.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ChargeDayDrainedTest {
    @Test
    fun drainedAddsMovementStressAndLiving() {
        val day = Recovery.ChargeDay(emptyList(), null, null, 38f, 12.5f, 5.25f, 40f, null, null, anchored = true)
        assertEquals(57.75f, day.drained, 0f)
    }
}
