package org.openstrap.app.ui.halo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** The Halo page's wheel sheets: Save hands the picked value back and closes the sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HaloSheetsTest {
    @get:Rule val rules = ComposeRules()

    @Test fun `Save on the window sheet saves and closes it`() {
        var saved: SmartAlarmConfig? = null
        val host = GlassHost()
        rules.compose.setContent {
            var open by remember { mutableStateOf(true) }
            CompositionLocalProvider(LocalGlassHost provides host) {
                if (open) {
                    HaloSheets(
                        HaloSheetKind.Window, SmartAlarmConfig(windowMinutes = 45), TimeBuzzConfig(), null,
                        onAlarm = { saved = it }, onBuzz = {}, onThreshold = {}, onDismiss = { open = false },
                    )
                }
                // The sheet draws in the app's overlay, whose blur isn't needed to tap it.
                host.layers.forEach { layer -> key(layer) { layer.content.value() } }
            }
        }
        rules.compose.onNodeWithText("Weckfenster").assertExists()
        rules.compose.onNodeWithText("Save").performScrollTo().performClick()
        rules.compose.waitForIdle()

        assertEquals(45, saved?.windowMinutes)
        rules.compose.onNodeWithText("Weckfenster").assertDoesNotExist()
    }
}
