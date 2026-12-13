package org.openstrap.app.halo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearGestureTest {
    @Test fun offOnTwiceWithinHalfAMinute() =
        assertTrue(WearGesture.twiceOffAndOn(listOf(100L to false, 105L to true, 110L to false, 115L to true)))

    @Test fun onceIsNotEnough() = assertFalse(WearGesture.twiceOffAndOn(listOf(100L to false, 105L to true)))

    @Test fun tooSlow() =
        assertFalse(WearGesture.twiceOffAndOn(listOf(100L to false, 110L to true, 120L to false, 131L to true)))

    @Test fun mustEndPutOn() =
        assertFalse(WearGesture.twiceOffAndOn(listOf(100L to true, 105L to false, 110L to true, 115L to false)))

    @Test fun onlyTheLastFourCount() = assertTrue(
        WearGesture.twiceOffAndOn(listOf(0L to false, 50L to true, 100L to false, 105L to true, 110L to false, 115L to true)),
    )
}
