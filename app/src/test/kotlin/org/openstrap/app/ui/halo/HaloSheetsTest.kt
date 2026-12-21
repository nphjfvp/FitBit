package org.openstrap.app.ui.halo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.halo.TimeBuzzConfig
import org.openstrap.app.testing.ComposeRules
import org.openstrap.app.ui.components.GlassHost
import org.openstrap.app.ui.components.LocalGlassHost
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Halo page's wheel sheets: Speichern hands the picked value back and closes the sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HaloSheetsTest {
    @get:Rule val rules = ComposeRules()

    @Test fun `Speichern on the window sheet saves and closes it`() {
        var saved: SmartAlarmConfig? = null
        openWindowSheet(SmartAlarmConfig(windowMinutes = 45)) { saved = it }
        rules.compose.onNodeWithText("Weckfenster").assertExists()
        rules.compose.onNodeWithText("Speichern").performScrollTo().performClick()
        rules.compose.waitForIdle()

        assertEquals(45, saved?.windowMinutes)
        rules.compose.onNodeWithText("Weckfenster").assertDoesNotExist()
    }

    @Test fun `Speichern keeps the value the wheel was turned to`() {
        var saved: SmartAlarmConfig? = null
        openWindowSheet(SmartAlarmConfig(windowMinutes = 30)) { saved = it }
        // Two blank rows lead the wheel, so row 3 at the top puts its fourth value, 45 min, in the middle.
        rules.compose.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        rules.compose.waitForIdle()
        rules.compose.onNodeWithText("Speichern").performScrollTo().performClick()
        rules.compose.waitForIdle()

        assertEquals(45, saved?.windowMinutes)
    }

    private fun openWindowSheet(alarm: SmartAlarmConfig, onAlarm: (SmartAlarmConfig) -> Unit) {
        val host = GlassHost()
        rules.compose.setContent {
            var open by remember { mutableStateOf(true) }
            CompositionLocalProvider(LocalGlassHost provides host) {
                if (open) {
                    HaloSheets(
                        HaloSheetKind.Window, alarm, TimeBuzzConfig(), null,
                        onAlarm = onAlarm, onBuzz = {}, onThreshold = {}, onDismiss = { open = false },
                    )
                }
                // The sheet draws in the app's overlay, whose blur isn't needed to tap it.
                host.layers.forEach { layer -> key(layer) { layer.content.value() } }
            }
        }
    }
}
