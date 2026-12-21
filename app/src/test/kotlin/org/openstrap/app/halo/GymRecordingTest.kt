package org.openstrap.app.halo

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.MaxHeartRates
import org.openstrap.app.data.SportTypes
import org.openstrap.app.data.settings.SettingsStore
import org.openstrap.app.device.StartResult
import org.openstrap.app.device.WorkoutSession
import org.openstrap.app.device.WorkoutState
import org.openstrap.app.testing.FixedClock
import org.openstrap.app.testing.idleStrap
import org.openstrap.app.testing.inMemoryDb
import org.openstrap.app.testing.profile
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GymRecordingTest {
    private val clock = FixedClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = inMemoryDb()
    private val dao = db.healthDao()
    private val session = WorkoutSession(
        ApplicationProvider.getApplicationContext(), dao, SettingsStore(ApplicationProvider.getApplicationContext()), idleStrap(),
        MaxHeartRates(dao, flowOf(profile())), clock = { clock.now }, scope = scope,
    )
    private val gym = GymRecording(session)

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `it records small from the log's start, and is saved without its summary`() = runBlocking {
        val at = clock.now
        assertEquals(StartResult.Started, gym.start(at))
        assertTrue(session.minimized.value)
        clock.advance(Duration.ofMinutes(40))
        gym.stop(at, keep = true)
        assertEquals(WorkoutState.Idle, session.state.value)
        val saved = dao.appWorkoutOnce(at)
        assertEquals(at + 2_400, saved?.end)
        assertEquals(SportTypes.STRENGTH_TRAINING, saved?.sportType)
    }

    @Test fun `it goes with a deleted log`() = runBlocking {
        val at = clock.now
        gym.start(at)
        clock.advance(Duration.ofMinutes(40))
        gym.stop(at, keep = false)
        withTimeout(WAIT_MS) { while (dao.appWorkoutOnce(at) != null) delay(POLL_MS) }
    }

    @Test fun `a workout the user started is left alone`() = runBlocking {
        val own = clock.now
        session.start(sportType = 1).await()
        clock.advance(Duration.ofMinutes(5))
        assertEquals(StartResult.AlreadyRecording, gym.start(clock.now))
        gym.stop(clock.now, keep = false)
        assertEquals(own, (session.state.value as WorkoutState.Recording).workout.start)
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 20L
    }
}
