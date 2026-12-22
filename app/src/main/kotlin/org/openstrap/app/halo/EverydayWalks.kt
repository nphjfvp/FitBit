package org.openstrap.app.halo

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.openstrap.app.data.WorkoutRepository
import org.openstrap.app.data.Workouts
import org.openstrap.app.data.catching
import org.openstrap.app.device.StrapController
import org.openstrap.app.device.WorkoutSession

/**
 * Saves everyday sport as what it is after each sync, so a walk home is never offered as a workout
 * ([org.openstrap.app.data.EverydaySport]).
 */
class EverydayWalks(
    private val strap: StrapController,
    private val workouts: WorkoutRepository,
    private val workout: WorkoutSession,
    private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch { strap.syncEnded.collect { catching { save() }.onFailure { e -> Log.w(TAG, "everyday: $e") } } }
    }

    /** A stretch over a workout already saved is refused there, so the ones saved before cost nothing. */
    internal suspend fun save(now: Long = System.currentTimeMillis() / MS) =
        workouts.everydaySport(now - LOOK_BACK_S, now).forEach {
            workout.saveFromHistory(it.range.first, it.range.last, Workouts.EVERYDAY_SPORT, it.meters)
        }

    private companion object {
        const val TAG = "halo"
        const val MS = 1000L
        /** As far as Today offers workouts: yesterday and today. */
        const val LOOK_BACK_S = 2 * 86_400L
    }
}
