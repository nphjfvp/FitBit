package org.openstrap.app.halo

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.testing.idleStrap
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneMovesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = HaloSettings(app)
    private val locations = shadowOf(app.getSystemService(LocationManager::class.java))
    private val moves = PhoneMoves(app, settings, idleStrap(), scope)
    private val now = System.currentTimeMillis() / 1000

    @After fun tearDown() {
        runBlocking { settings.setMoves(false) }
        scope.cancel()
    }

    private fun until(done: suspend () -> Boolean) = runBlocking { withTimeout(10_000) { while (!done()) delay(20) } }

    /** The phone at [latitude], [ago] seconds back. */
    private fun fix(latitude: Double, ago: Long) = Location(LocationManager.NETWORK_PROVIDER).apply {
        this.latitude = latitude
        longitude = 11.5
        accuracy = 30f
        time = (now - ago) * 1000
    }

    private fun latitudes(from: Long = 0) = runBlocking { moves.since(from) }.map { it.lat }

    @Test fun `places are kept while it is on, minutes apart, and gone once it is off`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        // The settings are one store a process, so another test may have left it on.
        runBlocking { settings.setMoves(false) }
        moves.start()
        assertEquals(0, locations.locationUpdateListeners.size)

        runBlocking { settings.setMoves(true) }
        until { locations.locationUpdateListeners.isNotEmpty() }
        val listener = locations.locationUpdateListeners.single()
        // The class knows itself listening a moment after the system does.
        Thread.sleep(SETTLE_MS)
        listener.onLocationChanged(fix(48.1, ago = 900))
        until { latitudes() == listOf(48.1) }
        // Sooner than asked for, as another app may want it.
        listener.onLocationChanged(fix(48.2, ago = 870))
        listener.onLocationChanged(fix(48.3, ago = 720))
        until { latitudes() == listOf(48.1, 48.3) }
        assertEquals(listOf(48.3), latitudes(from = now - 800))

        runBlocking { settings.setMoves(false) }
        until { latitudes().isEmpty() }
        assertEquals(0, locations.locationUpdateListeners.size)
    }

    private companion object {
        const val SETTLE_MS = 200L
    }
}
