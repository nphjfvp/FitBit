package org.openstrap.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.db.ActivityMinute
import org.openstrap.app.data.db.AppWorkoutHeartRate
import org.openstrap.app.data.db.OpenStrapDatabase
import org.openstrap.app.data.db.WorkoutHeartRate
import org.openstrap.app.testing.ZoneRule
import org.openstrap.app.testing.appWorkout
import org.openstrap.app.testing.inMemoryDb
import org.openstrap.app.testing.profile
import org.openstrap.app.testing.workout
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The workouts as the repository reads them: a summary read writes nothing, and every list collection gets its zones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomWorkoutRepositoryTest {
    @get:Rule val zone = ZoneRule()

    private lateinit var db: OpenStrapDatabase
    private val start = 1_792_000_000L

    @Before fun setUp() {
        db = inMemoryDb()
    }

    @After fun tearDown() = db.close()

    private fun repo(
        threshold: Int? = null, gym: List<LongRange> = emptyList(), places: List<Route.Point> = emptyList(),
    ): RoomWorkoutRepository {
        val p = flowOf(profile(maxHeartRate = 190))
        return RoomWorkoutRepository(
            db.healthDao(), p, MaxHeartRates(db.healthDao(), p), flowOf(HeartZones.STANDARD), flowOf(threshold), flowOf(gym),
            { from -> places.filter { it.t >= from } },
        )
    }

    private fun minutes(from: Long, n: Int, steps: Int, bpm: Int) = List(n) { ActivityMinute(from + it * 60L, steps, 0, 0, bpm) }

    @Test fun `a walk with a raised pulse is everyday sport once it is over, and never a suggestion`() = runBlocking {
        val dao = db.healthDao()
        val home = start / 60 * 60
        val from = home - 3600
        val now = home + 3600
        val repo = repo(threshold = 110)
        dao.insertActivity(minutes(home, 15, steps = 105, bpm = 125))
        assertEquals(emptyList<LongRange>(), withTimeout(WAIT_MS) { repo.everydaySport(from, now) }.map { it.range })
        dao.insertActivity(minutes(home + 900, 5, steps = 0, bpm = 75))
        assertEquals(listOf(home..home + 900), withTimeout(WAIT_MS) { repo.everydaySport(from, now) }.map { it.range })
        assertEquals(emptyList<Any>(), withTimeout(WAIT_MS) { repo.suggestions(from) { now }.first() })
    }

    @Test fun `the same at the gym, or with few steps, stays a suggestion`() = runBlocking {
        val dao = db.healthDao()
        val treadmill = start / 60 * 60
        val weights = treadmill + 7200
        val from = treadmill - 3600
        val now = weights + 7200
        dao.insertActivity(
            minutes(treadmill, 15, steps = 105, bpm = 125) + minutes(treadmill + 900, 5, steps = 0, bpm = 75) +
                minutes(weights, 40, steps = 12, bpm = 125) + minutes(weights + 2400, 5, steps = 0, bpm = 75),
        )
        val repo = repo(threshold = 110, gym = listOf(treadmill - 600..treadmill + 1200))
        assertEquals(emptyList<LongRange>(), withTimeout(WAIT_MS) { repo.everydaySport(from, now) }.map { it.range })
        assertEquals(listOf(weights, treadmill), withTimeout(WAIT_MS) { repo.suggestions(from) { now }.first() }.map { it.start })
    }

    @Test fun `where the phone was tells a ride from steps on the spot`() = runBlocking {
        val dao = db.healthDao()
        val ride = start / 60 * 60
        val treadmill = ride + 7200
        val from = ride - 3600
        val now = treadmill + 7200
        dao.insertActivity(
            minutes(ride, 15, steps = 0, bpm = 125) + minutes(ride + 900, 5, steps = 0, bpm = 75) +
                minutes(treadmill, 15, steps = 105, bpm = 125) + minutes(treadmill + 900, 5, steps = 0, bpm = 75),
        )
        // Every three minutes 0.007 degrees, about 780 m, further north; then in one place.
        val places = List(6) { Route.Point(ride + it * 180L, 48.1 + it * 0.007, 11.5, 30f) } +
            List(6) { Route.Point(treadmill + it * 180L, 48.135, 11.5, 30f) }
        val repo = repo(threshold = 110, places = places)
        val trip = withTimeout(WAIT_MS) { repo.everydaySport(from, now) }.single()
        assertEquals(ride..ride + 900, trip.range)
        assertEquals(3_890f, trip.meters, 50f)
        assertEquals(listOf(treadmill), withTimeout(WAIT_MS) { repo.suggestions(from) { now }.first() }.map { it.start })
        // Places at the gym say nothing, and without them the steps decide.
        val atTheGym = repo(threshold = 110, gym = listOf(ride - 60..ride + 960), places = places)
        assertEquals(emptyList<Any>(), withTimeout(WAIT_MS) { atTheGym.everydaySport(from, now) })
    }

    @Test fun `what the strap noticed by itself is judged by its steps, what you started is not`() = runBlocking {
        val dao = db.healthDao()
        val walk = start / 60 * 60
        val weights = walk + 7200
        val started = walk + 14_400
        dao.insertWorkouts(
            listOf(
                workout(walk, 20, sportType = Workouts.GENERIC_ACTIVITY, subtype = Workouts.SUBTYPE_AUTO_DETECTED),
                workout(weights, 40, sportType = Workouts.GENERIC_ACTIVITY, subtype = Workouts.SUBTYPE_AUTO_DETECTED),
                workout(started, 20, sportType = SportTypes.WALK, subtype = 0),
            ),
        )
        dao.insertActivity(
            minutes(walk, 20, steps = 100, bpm = 90) + minutes(weights, 40, steps = 12, bpm = 90) + minutes(started, 20, steps = 100, bpm = 90),
        )
        assertEquals(listOf(walk..walk + 1200), withTimeout(WAIT_MS) { repo().everydaySport(walk - 3600, walk + 20_000) }.map { it.range })
    }

    @Test fun `everyday sport keeps its calories and is no training`() = runBlocking {
        val readings = (0L until 1800L).map { AppWorkoutHeartRate(start, start + it, 130, false) }
        val engine = WorkoutEffectEngine(db.healthDao())
        val run = engine.withEffect(appWorkout(start), readings, profile(maxHeartRate = 190))
        val walk = engine.withEffect(appWorkout(start, sportType = Workouts.EVERYDAY_SPORT), readings, profile(maxHeartRate = 190))
        assertNotNull(run.epoc)
        assertNotNull(walk.totalKcal)
        assertNull(walk.epoc)
        assertNull(walk.recoveryMinutes)
    }

    @Test fun `reading a summary writes nothing, and the backfill writes the effect`() = runBlocking {
        val dao = db.healthDao()
        dao.insertAppWorkouts(listOf(appWorkout(start)))
        dao.insertAppWorkoutHeartRate((0L until 1800L).map { AppWorkoutHeartRate(start, start + it, 150, false) })
        val repo = repo()
        assertNotNull(withTimeout(WAIT_MS) { repo.phoneSummary(start).first { it != null } })
        assertNull(dao.appWorkoutOnce(start)?.epoc)
        repo.backfillEffect(start)
        assertNotNull(dao.appWorkoutOnce(start)?.epoc)
    }

    @Test fun `two collections of the list each get their zones`() = runBlocking {
        val dao = db.healthDao()
        dao.insertWorkouts(listOf(workout(start)))
        dao.insertWorkoutHeartRate((0L until 1800L).map { WorkoutHeartRate(start, start + it, 150) })
        val repo = repo()
        val zoned = { l: List<WorkoutAnalysis> -> l.size == 1 && l.single().zoneSeconds.sum() > 0 }
        val lists = withTimeout(WAIT_MS) {
            listOf(async { repo.workouts().first(zoned) }, async { repo.workouts().first(zoned) }).map { it.await() }
        }
        assertEquals(lists[0], lists[1])
    }

    @Test fun `the strength rest recovery averages the rests that fell under the level`() {
        val sets = listOf(
            org.openstrap.app.data.db.AppWorkoutSet(start, 0, start + 60, start + 100, start + 200),
            org.openstrap.app.data.db.AppWorkoutSet(start, 1, start + 300, start + 360, start + 460),
        )
        val readings = listOf(start + 130 to 105, start + 380 to 120, start + 410 to 100)
        assertEquals(40L, WorkoutSummaryData.restRecovery(sets, readings, 110))
        assertNull(WorkoutSummaryData.restRecovery(sets, readings, null))
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
