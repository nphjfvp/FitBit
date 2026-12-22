package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Test

class GymVisitsTest {
    private val t0 = 1_765_900_000L - 1_765_900_000L % 60
    private fun min(m: Int) = t0 + m * 60L
    private fun hr(from: Int, to: Int, bpm: Int) = (from until to).map { min(it) to bpm }

    private val visit = min(0)..min(90)

    @Test fun gymSpansFirstToLastHighMinute() {
        val series = hr(0, 10, 80) + hr(10, 30, 120) + hr(30, 33, 90) + hr(33, 66, 125) + hr(66, 90, 85)
        assertEquals(listOf(min(10)..min(66)), GymVisits.workouts(listOf(visit), series, threshold = 110, busy = emptyList()))
    }

    @Test fun gymTooShort() =
        assertEquals(emptyList<LongRange>(), GymVisits.workouts(listOf(visit), hr(10, 18, 130), threshold = 110, busy = emptyList()))

    @Test fun gymSkipsBusy() = assertEquals(
        emptyList<LongRange>(),
        GymVisits.workouts(listOf(visit), hr(10, 60, 130), threshold = 110, busy = listOf(min(0)..min(90))),
    )

    @Test fun spanOverlappingSavedWorkoutIsDropped() = assertEquals(
        emptyList<LongRange>(),
        GymVisits.workouts(listOf(visit), hr(10, 30, 130) + hr(40, 60, 130), threshold = 110, busy = listOf(min(31)..min(39))),
    )

    @Test fun outsideVisitIgnored() = assertEquals(
        emptyList<LongRange>(),
        GymVisits.workouts(listOf(min(100)..min(200)), hr(10, 60, 130), threshold = 110, busy = emptyList()),
    )

    @Test fun aVisitLeftOpenEndsAfterFourHours() {
        val visits = listOf(min(0)..min(90), min(200)..Long.MAX_VALUE)
        assertEquals(visits, GymVisits.capped(visits, now = min(300)))
        assertEquals(listOf(min(0)..min(90), min(200)..min(440)), GymVisits.capped(visits, now = min(500)))
    }

    @Test fun openVisitCountsUpToNow() = assertEquals(
        listOf(min(10)..min(30)),
        GymVisits.workouts(listOf(min(0)..Long.MAX_VALUE), hr(10, 30, 130), threshold = 110, busy = emptyList()),
    )
}
