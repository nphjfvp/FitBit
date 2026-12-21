package org.openstrap.app.halo

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.data.SportTypes
import org.openstrap.app.device.StartResult
import org.openstrap.app.device.WorkoutSession
import org.openstrap.app.device.WorkoutState

/**
 * The strength workout the strap records alongside the gym log, for the heart rate, load and calories. It begins at the
 * log's own start and is known by it, so a workout the user started on its own is never ended or deleted from here.
 */
class GymRecording(private val session: WorkoutSession) {
    /** Records from [at], small above the tab bar as the log is what's on screen. Does nothing while another workout records. */
    suspend fun start(at: Long): StartResult =
        session.start(SportTypes.STRENGTH_TRAINING, from = at, trackSets = false, small = true).await()

    /** Ends the recording begun at [at], if it is still under way: saved without its summary, or deleted unless [keep]. */
    suspend fun stop(at: Long, keep: Boolean) {
        if ((session.state.value as? WorkoutState.Recording)?.workout?.start != at) return
        session.end()
        withTimeoutOrNull(END_MS) { session.state.first { it !is WorkoutState.Recording } } ?: return
        if (keep) session.dismissSummary() else session.discard(at)
    }

    private companion object {
        const val END_MS = 10_000L
    }
}
