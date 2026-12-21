package org.openstrap.app.halo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openstrap.app.MainActivity
import org.openstrap.app.R
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.data.catching
import org.openstrap.app.device.StrapController
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.exp

/**
 * [Morning]'s advice from the app's own data, and its notification: once a morning, with the first sync that brings the
 * night just ended. It needs no coach and nothing leaves the phone.
 */
class MorningAdvice(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    /** The recovery model of a day. */
    private val recovery: suspend (LocalDate) -> RecoveryResult,
    /** Each day's steps between two days. */
    private val steps: suspend (LocalDate, LocalDate) -> Map<LocalDate, Int>,
    private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch { strap.syncEnded.collect { catching { check(LocalDateTime.now()) }.onFailure { e -> Log.w(TAG, "morning: $e") } } }
    }

    /** Today's advice from today's model [r]; null while there are too few nights to say anything. */
    suspend fun tips(r: RecoveryResult, zone: ZoneId = ZoneId.systemDefault()): List<Morning.Hint>? {
        val nights = r.nights.map { n ->
            val v = HealthCheck.of(n)
            val date = Instant.ofEpochSecond(n.day).atZone(zone).toLocalDate()
            Morning.Night(date, n.start, n.end, n.asleepMinutes, v.rhr, v.hrvLn?.let(::exp))
        }
        if (nights.size < MIN_NIGHTS) return null
        return Morning.tips(
            Morning.Facts(
                r.date, nights, steps(r.date.minusDays(STEP_DAYS), r.date.minusDays(1)), r.activity?.stepGoal ?: STEP_GOAL,
                r.sleepNeed, r.usualBedtime, settings.medLog.first(), settings.lifts.first(), settings.muscles.first(), zone,
            ),
        )
    }

    private suspend fun check(now: LocalDateTime) {
        val today = now.toLocalDate()
        val due = settings.morningTip.first() && settings.morningSent.first() != today.toEpochDay().toInt()
        if (now.toLocalTime() !in MORNING || !due) return
        val r = recovery(today)
        // Not before the night is over: a sync in it brings the sleep so far.
        val up = r.nights.lastOrNull()?.end?.let { LocalDateTime.ofInstant(Instant.ofEpochSecond(it), ZoneId.systemDefault()) }
        val over = up != null && up.toLocalDate() == today && up.plusMinutes(UP_MINUTES) <= now
        val hints = if (over) tips(r).orEmpty() else emptyList()
        if (hints.isNotEmpty()) {
            show(hints)
            settings.setMorningSent(today.toEpochDay().toInt())
        }
    }

    private fun show(hints: List<Morning.Hint>) {
        val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.halo_morning_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            app, ID, Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_JOURNAL, "")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lines = hints.map { app.getString(R.string.halo_morning_line, spanText(it.span), tipText(it)) }
        manager.notify(
            ID,
            NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_stat_unstrap)
                .setContentTitle(app.getString(R.string.halo_morning_title)).setContentText(lines.first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n\n")))
                .setAutoCancel(true).setContentIntent(open).build(),
        )
    }

    private companion object {
        const val TAG = "halo"
        const val CHANNEL = "halo_morning"
        const val ID = 7_511
        const val MIN_NIGHTS = 7
        const val STEP_DAYS = 90L
        const val STEP_GOAL = 8_000
        const val UP_MINUTES = 20L
        val MORNING = LocalTime.of(5, 0)..LocalTime.of(12, 0)
    }
}
