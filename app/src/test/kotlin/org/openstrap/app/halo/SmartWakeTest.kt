package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.data.db.ActivityMinute
import org.openstrap.app.data.db.SleepStage
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class SmartWakeTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val day: LocalDate = LocalDate.of(2026, 12, 15)
    private fun at(h: Int, m: Int, d: LocalDate = day) = ZonedDateTime.of(d, java.time.LocalTime.of(h, m), zone).toEpochSecond()
    private fun before(h: Int, m: Int) = at(h, m, day.minusDays(1))

    private fun minutes(from: Long, n: Int, kind: Int, intensity: Int = 0, hr: Int? = 55) =
        List(n) { ActivityMinute(from + it * 60L, steps = 0, intensity = intensity, kind = kind, heartRate = hr) }

    // Sleep onset

    @Test fun onsetIsFirstOfFifteenSleepMinutes() {
        val m = minutes(before(23, 0), 41, kind = 0) + minutes(before(23, 41), 20, kind = 5)
        assertEquals(before(23, 41), SmartWake.sleepOnset(m))
    }

    @Test fun shortDozeIsNotOnset() {
        val m = minutes(before(23, 0), 10, kind = 5) + minutes(before(23, 10), 5, kind = 0) + minutes(before(23, 15), 30, kind = 4)
        assertEquals(before(23, 15), SmartWake.sleepOnset(m))
    }

    @Test fun gapBreaksRun() {
        val m = minutes(before(23, 0), 10, kind = 5) + minutes(before(23, 20), 10, kind = 5)
        assertNull(SmartWake.sleepOnset(m))
    }

    // Window

    private val clock = SmartAlarmConfig(enabled = true, hour = 7, minute = 0, windowMinutes = 30)
    private val length = SmartAlarmConfig(enabled = true, mode = SmartAlarmConfig.Mode.SleepLength, sleepMinutes = 480, windowMinutes = 30)

    @Test fun clockWindowEndsAtAlarm() = assertEquals(at(6, 30)..at(7, 0), SmartWake.window(clock, day, zone, onset = null))

    @Test fun clockWindowCrossesMidnight() =
        assertEquals(before(23, 45)..at(0, 15), SmartWake.window(clock.copy(hour = 0, minute = 15), day, zone, onset = null))

    @Test fun sleepLengthWindowFollowsTarget() =
        assertEquals(at(7, 30)..at(8, 0), SmartWake.window(length, day, zone, onset = before(23, 30)))

    @Test fun latestCutsWindow() = assertEquals(
        at(7, 30)..at(7, 45),
        SmartWake.window(length.copy(latestOn = true, latestHour = 7, latestMinute = 45), day, zone, onset = before(23, 30)),
    )

    @Test fun latestOffLeavesWindow() = assertEquals(
        at(10, 0)..at(10, 30),
        SmartWake.window(length.copy(latestOn = false, latestHour = 8), day, zone, onset = at(2, 0)),
    )

    @Test fun latestBeforeTargetWakesBeforeLatest() = assertEquals(
        at(7, 30)..at(8, 0),
        SmartWake.window(length.copy(latestOn = true, latestHour = 8, latestMinute = 0), day, zone, onset = at(2, 0)),
    )

    @Test fun noOnsetNoLatestNoWindow() = assertNull(SmartWake.window(length, day, zone, onset = null))

    @Test fun noOnsetWithLatestWakesBeforeLatest() = assertEquals(
        at(7, 30)..at(8, 0),
        SmartWake.window(length.copy(latestOn = true, latestHour = 8, latestMinute = 0), day, zone, onset = null),
    )

    @Test fun windowLengthIsUsed() = assertEquals(
        at(6, 0)..at(7, 0), SmartWake.window(clock.copy(windowMinutes = 60), day, zone, onset = null),
    )

    // Baseline

    private fun night(start: Long): Pair<List<SleepStage>, List<ActivityMinute>> =
        listOf(
            SleepStage(start, start + 30 * 60, start, SleepStage.DEEP),
            SleepStage(start + 30 * 60, start + 90 * 60, start, SleepStage.LIGHT),
        ) to (minutes(start, 30, kind = 5, hr = 50) + minutes(start + 30 * 60, 60, kind = 5, hr = 58))

    @Test fun baselineNeedsThreeNights() {
        val nights = listOf(night(before(0, 0) - 2 * 86_400), night(before(0, 0) - 86_400))
        assertNull(SmartWake.baseline(nights.flatMap { it.first }, nights.flatMap { it.second }))
    }

    @Test fun baselineIsMedianHeartRateOfDeepAndLight() {
        val nights = (1..3).map { night(before(0, 0) - it * 86_400L) }
        assertEquals(Baseline(deepHr = 50, lightHr = 58), SmartWake.baseline(nights.flatMap { it.first }, nights.flatMap { it.second }))
    }

    // Waking

    @Test fun wakeOnMovementThroughLastFiveMinutes() =
        assertTrue(SmartWake.shouldWake(minutes(at(6, 40), 3, kind = 5) + minutes(at(6, 43), 5, kind = 5, intensity = 12), null))

    @Test fun briefMovementDoesNotWake() =
        assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 6, kind = 5) + minutes(at(6, 46), 2, kind = 5, intensity = 12), null))

    @Test fun wakeOnHeartRateAboveMidpoint() {
        val baseline = Baseline(deepHr = 52, lightHr = 60)
        assertTrue(SmartWake.shouldWake(minutes(at(6, 40), 5, kind = 5, hr = 57), baseline))
        assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 5, kind = 5, hr = 55), baseline))
    }

    @Test fun oneDeepMinuteAtTheEndHoldsOff() {
        val baseline = Baseline(deepHr = 52, lightHr = 60)
        assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 4, kind = 5, hr = 58) + minutes(at(6, 44), 1, kind = 5, hr = 53), baseline))
    }

    @Test fun stillNremWithoutBaselineIsDeepEnough() =
        assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 5, kind = 5), null))

    @Test fun remIsLightEnough() = assertTrue(SmartWake.shouldWake(minutes(at(6, 40), 5, kind = 4), null))

    @Test fun fiveMinutesMustBeConsecutive() =
        assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 3, kind = 4) + minutes(at(6, 45), 2, kind = 4), null))

    @Test fun tooLittleDataNoWake() = assertFalse(SmartWake.shouldWake(minutes(at(6, 40), 4, kind = 4), null))

    // Next wake day (the test day is a Tuesday)

    private fun now(h: Int, m: Int) = ZonedDateTime.of(day, java.time.LocalTime.of(h, m), zone)

    @Test fun lengthModeKeepsTodayUntilNoon() = assertEquals(day, SmartWake.nextWakeDay(length, now(7, 46)))

    @Test fun lengthModeSkipsTheDayAlreadyWoken() =
        assertEquals(day.plusDays(1), SmartWake.nextWakeDay(length, now(7, 46), woken = day))

    @Test fun clockModeMovesOnOnceWindowIsOver() = assertEquals(day.plusDays(1), SmartWake.nextWakeDay(clock, now(7, 1)))

    @Test fun clockModeKeepsTodayDuringWindow() = assertEquals(day, SmartWake.nextWakeDay(clock, now(6, 45)))

    @Test fun onlyChosenDays() = assertEquals(LocalDate.of(2026, 12, 21), SmartWake.nextWakeDay(clock.copy(days = 0x01), now(6, 0)))

    @Test fun ringsOnTheNextMinute() = assertEquals(1_200L, SmartWake.ringAt(1_130L))

    @Test fun ringsAMinuteLaterWhenTheNextIsTooClose() = assertEquals(1_260L, SmartWake.ringAt(1_195L))
}
