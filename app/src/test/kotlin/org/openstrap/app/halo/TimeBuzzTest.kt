package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class TimeBuzzTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(h: Int, m: Int, s: Int = 0, day: Int = 14) = ZonedDateTime.of(2026, 12, day, h, m, s, 0, zone)
    private fun longs(n: Int) = List(n) { listOf(TimeBuzz.LONG, TimeBuzz.PAUSE) }.flatten().dropLast(1)

    @Test fun halfPastTwoIsTwoLongTwoShort() =
        assertEquals(listOf(600, 400, 600, 1200, 150, 400, 150), TimeBuzz.pattern(LocalTime.of(14, 30)))

    @Test fun noonIsTwelveLong() = assertEquals(longs(12), TimeBuzz.pattern(LocalTime.NOON))

    @Test fun lateEveningRoundsToMidnightAsTwelve() {
        assertEquals(longs(12), TimeBuzz.pattern(LocalTime.of(23, 53)))
        assertEquals(longs(12), TimeBuzz.pattern(LocalTime.MIDNIGHT))
    }

    @Test fun sevenPastRoundsDownEightPastRoundsUp() {
        assertEquals(longs(9), TimeBuzz.pattern(LocalTime.of(9, 7)))
        assertEquals(longs(9) + listOf(TimeBuzz.GAP, TimeBuzz.SHORT), TimeBuzz.pattern(LocalTime.of(9, 8)))
    }

    @Test fun nextSlotSameDay() = assertEquals(at(11, 0), TimeBuzz.nextAt(at(10, 20), TimeBuzzConfig(enabled = true)))

    @Test fun slotItselfIsNotNext() = assertEquals(at(12, 0), TimeBuzz.nextAt(at(11, 0), TimeBuzzConfig(enabled = true)))

    @Test fun halfHourlySlots() =
        assertEquals(at(10, 30), TimeBuzz.nextAt(at(10, 20), TimeBuzzConfig(enabled = true, everyMinutes = 30)))

    @Test fun afterLastSlotGoesToTomorrow() =
        assertEquals(at(8, 0, day = 15), TimeBuzz.nextAt(at(22, 0, 30), TimeBuzzConfig(enabled = true)))

    @Test fun beforeFirstSlotIsFirst() = assertEquals(at(8, 0), TimeBuzz.nextAt(at(3, 0), TimeBuzzConfig(enabled = true)))

    @Test fun disabledHasNone() = assertNull(TimeBuzz.nextAt(at(10, 20), TimeBuzzConfig(enabled = false)))
}
