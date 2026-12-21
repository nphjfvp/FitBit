package org.openstrap.app.halo

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.openstrap.app.data.MaxHeartRates
import org.openstrap.app.data.SleepSource
import org.openstrap.app.data.SportTypes
import org.openstrap.app.data.Summaries
import org.openstrap.app.data.WorkoutSuggestions
import org.openstrap.app.data.catching
import org.openstrap.app.data.db.HealthDao
import org.openstrap.app.data.db.restingHrIn
import org.openstrap.app.device.StrapController
import org.openstrap.app.device.WorkoutSession
import java.time.ZoneId
import kotlin.coroutines.resume

/**
 * The gym: a proximity alert writes down when the phone is there, and after each sync the time at the gym with a high
 * heart rate is saved as a strength workout ([GymVisits]).
 */
@Suppress("LongParameterList")
class GymTracker(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    private val dao: HealthDao,
    private val workout: WorkoutSession,
    private val maxHeartRates: MaxHeartRates,
    private val scope: CoroutineScope,
) {
    private val locations = requireNotNull(app.getSystemService(LocationManager::class.java))

    // Mutable: the system adds KEY_PROXIMITY_ENTERING to it. Explicit, so nothing else can fill it in.
    private val proximity = PendingIntent.getBroadcast(
        app, ACTION_GYM.hashCode(), Intent(app, HaloReceiver::class.java).setAction(ACTION_GYM),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun start() {
        scope.launch { settings.gym.collect { register(it) } }
        scope.launch { strap.syncEnded.collect { catching { saveGymWorkouts() }.onFailure { e -> Log.w(TAG, "gym: $e") } } }
    }

    val hasLocation: Boolean get() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    /** The proximity alert fires in the background only with location allowed "all the time". */
    val hasBackgroundLocation: Boolean get() = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    /** Saves where the phone is now as the gym; false when the location isn't allowed or can't be had. */
    suspend fun setGymHere(): Boolean {
        val here = here(indoors = false) ?: return false
        settings.setGym(GymPlace(here.latitude, here.longitude))
        return true
    }

    suspend fun clearGym() = settings.setGym(null)

    internal fun onProximity(entering: Boolean) {
        val now = System.currentTimeMillis() / MS
        scope.launch { if (entering) settings.gymEntered(now) else settings.gymLeft(now) }
    }

    // Checked through hasLocation, which lint can't follow.
    @SuppressLint("MissingPermission")
    private fun register(g: GymPlace?) {
        locations.removeProximityAlert(proximity)
        if (g != null && hasLocation) locations.addProximityAlert(g.latitude, g.longitude, RADIUS_M, NO_EXPIRY, proximity)
    }

    /** Where the phone is now; null when that isn't allowed or can't be told. [indoors], the Wi-Fi around knows it better than GPS. */
    // Checked through hasLocation, which lint can't follow.
    @SuppressLint("MissingPermission")
    suspend fun here(indoors: Boolean): Location? {
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        val provider = (if (indoors) providers.reversed() else providers)
            .firstOrNull { hasLocation && locations.isProviderEnabled(it) } ?: return null
        return suspendCancellableCoroutine { done ->
            locations.getCurrentLocation(provider, null, app.mainExecutor) { done.resume(it) }
        }
    }

    private suspend fun saveGymWorkouts() {
        val now = System.currentTimeMillis() / MS
        // An exit the phone never noticed would keep a visit open for good: past MAX_VISIT_S it counts as over.
        val visits = settings.gymVisits.first()
            .map { if (it.last == Long.MAX_VALUE && now - it.first > MAX_VISIT_S) it.first..(it.first + MAX_VISIT_S) else it }
            .filter { it.last != Long.MAX_VALUE }
        if (visits.isEmpty()) return
        val from = visits.minOf { it.first }
        val series = Summaries.bucketAverage(
            Summaries.heartRateSeries(dao.heartRateOnce(from, now), dao.activityOnce(from, now)), MINUTE_S,
        )
        val resting = dao.restingHrIn(now - RESTING_DAYS * DAY_S, now, ZoneId.systemDefault()).lastOrNull()?.bpm ?: DEFAULT_RESTING
        val maxHr = maxHeartRates.current.value?.bpm ?: return
        val threshold = settings.workoutThreshold.first() ?: WorkoutSuggestions.threshold(resting, maxHr)
        val busy = dao.workouts().first().map { it.start..it.end } +
            dao.appWorkouts().first().map { it.start..(it.recordedEnd ?: it.end ?: it.start) } +
            // A gym workout you discarded leaves a dismissal, so the next sync doesn't save it again.
            dao.dismissedWorkouts(from).first().map { it.start..it.end } +
            SleepSource(dao).sessionsOnce(from, now).map { it.start..it.end }
        GymVisits.workouts(visits, series, threshold, busy).forEach {
            Log.i(TAG, "gym: saving strength workout ${it.first}..${it.last}")
            workout.saveFromHistory(it.first, it.last, SportTypes.STRENGTH_TRAINING)
        }
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val ACTION_GYM = "io.github.nphjfvp.halo.GYM"
        private const val TAG = "halo"
        private const val RADIUS_M = 100f
        private const val NO_EXPIRY = -1L
        private const val MS = 1000L
        private const val MINUTE_S = 60L
        private const val DAY_S = 86_400L
        private const val RESTING_DAYS = 14
        private const val DEFAULT_RESTING = 60
        private const val MAX_VISIT_S = 4 * 3600L
    }
}
