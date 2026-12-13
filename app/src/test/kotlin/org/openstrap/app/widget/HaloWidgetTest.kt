package org.openstrap.app.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.testing.FileStrings

/** The Wecker widget's alarm line: what the smart alarm will do next, as the Halo page sets it. */
class HaloWidgetTest {
    private val strings = FileStrings()

    @Test fun `off says so`() = assertEquals("Smarter Wecker aus", alarmLine(SmartAlarmConfig(enabled = false), strings, use24Hour = true))

    @Test fun `clock mode gives the window before the time`() = assertEquals(
        "Weckt zwischen 06:15 und 06:45",
        alarmLine(SmartAlarmConfig(enabled = true, hour = 6, minute = 45, windowMinutes = 30), strings, use24Hour = true),
    )

    @Test fun `the window may start the evening before`() = assertEquals(
        "Weckt zwischen 23:40 und 00:10",
        alarmLine(SmartAlarmConfig(enabled = true, hour = 0, minute = 10, windowMinutes = 30), strings, use24Hour = true),
    )

    @Test fun `sleep length mode gives the length`() = assertEquals(
        "Weckt nach 8 h 15 min Schlaf",
        alarmLine(SmartAlarmConfig(enabled = true, mode = SmartAlarmConfig.Mode.SleepLength, sleepMinutes = 495), strings, use24Hour = true),
    )
}
