package org.openstrap.app.ui.halo

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.halo.Breathing.Feel
import org.openstrap.app.halo.Breathing.Phase
import org.openstrap.app.halo.HaloSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BreathViewModelTest {
    private val settings = HaloSettings(ApplicationProvider.getApplicationContext<Application>())
    private val buzzes = mutableListOf<List<Int>>()

    private fun saved() = runBlocking { settings.breathFeel.first() }

    private fun settle() = repeat(30) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }

    @Test fun `a buzz picked is felt at once, and none for off`() {
        val vm = BreathViewModel(settings, { buzzes += it }, emptyFlow())
        vm.setFeel(Feel.Medium)
        settle()
        assertEquals(Feel.Medium, saved())
        assertEquals(listOf(Feel.Medium.pattern(Phase.In)), buzzes)
        vm.setFeel(Feel.Off)
        settle()
        assertEquals(Feel.Off, saved())
        assertEquals(1, buzzes.size)
    }

    @Test fun `without the strap the choice is saved all the same`() {
        val vm = BreathViewModel(settings, { throw IOException("not connected") }, emptyFlow())
        vm.setFeel(Feel.Strong)
        settle()
        assertEquals(Feel.Strong, saved())
        assertEquals(Feel.Strong, vm.feel.value)
    }
}
