package org.openstrap.app.halo

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.MainActivity
import org.openstrap.app.OpenStrapApp
import org.openstrap.app.R
import org.openstrap.app.data.SleepSource
import org.openstrap.app.data.catching
import org.openstrap.app.data.db.HealthDao
import org.openstrap.app.device.ConnectionState
import org.openstrap.app.device.StrapController
import org.openstrap.app.device.WorkoutSession
import org.openstrap.app.device.WorkoutState
import org.openstrap.protocol.services.Alarm
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Runs the smart alarm and the time buzz: sets their alarms, finds when sleep began, watches the wake window, rings the
 * strap's own alarm (tapping its front stops it) and keeps one as the backup for a phone that dies in the night.
 */
@Suppress("TooManyFunctions")
class HaloScheduler(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    private val dao: HealthDao,
    private val workout: WorkoutSession,
    private val scope: CoroutineScope,
) {
    private val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
    private val notifications = requireNotNull(app.getSystemService(NotificationManager::class.java))
    private var wakeJob: Job? = null
    private var stopJob: Job? = null
    private var cleanup: Job? = null

    private val _ringing = MutableStateFlow(false)

    /** True from waking until Aus, a swipe or [BUZZ_MAX_MS]: the widget's stop button shows meanwhile. */
    val ringing: StateFlow<Boolean> = _ringing.asStateFlow()

    /** The day Halo last woke on, so the morning's re-arm moves on to the next day ([SmartWake.nextWakeDay]). */
    @Volatile private var woken: LocalDate? = null

    /** A backup alarm time (epoch seconds) the strap hasn't taken yet: written again after the next sync. */
    @Volatile private var pendingBackup: Long? = null

    // shortcut: kept in memory only, so a process restart starts the hour again; persist it if that turns out to matter.
    @Volatile private var moveState: MoveReminder.State? = null

    fun start() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.halo_channel_wake), NotificationManager.IMPORTANCE_HIGH),
        )
        scope.launch { settings.smartAlarm.collect { catching { armSmartAlarm(it) }.onFailure { e -> log("arm failed: $e") } } }
        scope.launch { settings.timeBuzz.collect { armTimeBuzz(it) } }
        scope.launch { strap.syncEnded.collect { pendingBackup?.let { at -> catching { writeBackup(at) } } } }
        scope.launch {
            settings.moveReminder.collect { on ->
                moveState = null
                if (on) setExact(ACTION_MOVE, System.currentTimeMillis() / MS + MoveReminder.CHECK_S) else cancel(ACTION_MOVE)
            }
        }
    }

    /** The settings page's gesture test ([StrapController.gestureTest]). */
    suspend fun gestureTest(phases: List<String>, phaseSeconds: Int) = strap.gestureTest(phases, phaseSeconds)

    /** "Test now" on the settings page. */
    suspend fun buzzTimeNow() = strap.buzz(TimeBuzz.pattern(LocalTime.now()))

    /** Buzzes in [seconds], when the rest between two sets is over; a new set starts it anew. */
    fun startRest(seconds: Int) = setExact(ACTION_REST, System.currentTimeMillis() / MS + seconds)

    fun stopRest() = cancel(ACTION_REST)

    fun stopWake() {
        _ringing.value = false
        notifications.cancel(NOTIFICATION_ID)
        // Takes the strap's alarm away too, so a ring that wasn't tapped off can't come back next week.
        cleanup = scope.launch {
            catching { strap.stopCallBuzz() }
            deleteBackup()
        }
        stopJob?.cancel()
    }

    internal fun onAlarm(intent: Intent) {
        when (intent.action) {
            ACTION_ONSET -> scope.launch {
                awake(SYNC_WAIT_MS + WORK_MS) { catching { onOnsetCheck(intent.getLongExtra(EXTRA_DAY, 0)) } }
                    .onFailure { log("onset: $it") }
            }
            ACTION_WINDOW -> startWindow(intent.getLongExtra(EXTRA_START, 0), intent.getLongExtra(EXTRA_END, 0))
            ACTION_TIME -> scope.launch { awake(WORK_MS) { catching { onTime() } }.onFailure { log("time buzz: $it") } }
            ACTION_MOVE -> scope.launch { awake(WORK_MS) { catching { onMove() } }.onFailure { log("move: $it") } }
            ACTION_REST -> scope.launch { awake(WORK_MS) { catching { strap.buzz(REST_PATTERN) } }.onFailure { log("rest: $it") } }
            ACTION_STOP -> stopWake()
        }
    }

    // Smart alarm

    private suspend fun armSmartAlarm(c: SmartAlarmConfig) {
        cancel(ACTION_ONSET)
        cancel(ACTION_WINDOW)
        if (!c.enabled) {
            deleteBackup()
            return
        }
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val day = SmartWake.nextWakeDay(c, now, woken)
        if (c.mode == SmartAlarmConfig.Mode.Clock) {
            val w = SmartWake.window(c, day, zone, onset = null) ?: return
            armWindow(w)
            writeBackup(w.last)
        } else {
            val check = maxOf(ZonedDateTime.of(day, LocalTime.of(ONSET_HOUR, 0), zone), now.plusMinutes(1))
            setAlarmClock(ACTION_ONSET, check.toEpochSecond()) { putExtra(EXTRA_DAY, day.toEpochDay()) }
            SmartWake.window(c, day, zone, onset = null)?.let { writeBackup(it.last) } ?: deleteBackup()
        }
    }

    private suspend fun onOnsetCheck(epochDay: Long) {
        val c = settings.smartAlarm.first()
        if (!c.enabled || c.mode != SmartAlarmConfig.Mode.SleepLength) return
        val zone = ZoneId.systemDefault()
        val day = LocalDate.ofEpochDay(epochDay)
        val now = System.currentTimeMillis() / MS
        syncAndWait(SYNC_WAIT_MS)
        val from = ZonedDateTime.of(day.minusDays(1), LocalTime.of(EVENING_HOUR, 0), zone).toEpochSecond()
        val onset = SmartWake.sleepOnset(dao.activityOnce(from, now))
        log("onset: ${onset ?: "not yet"}")
        val window = SmartWake.window(c, day, zone, onset)
        val nextCheck = now + RECHECK_S
        val giveUp = ZonedDateTime.of(day, LocalTime.of(SmartWake.GIVE_UP_HOUR, 0), zone).toEpochSecond()
        when {
            // Already over: this morning's wake has been (a re-arm after it, or a restart), or the phone slept through it.
            window != null && window.last <= now -> {
                woken = day
                armSmartAlarm(c)
            }
            window != null && (onset != null || window.first <= nextCheck) -> {
                armWindow(window)
                writeBackup(window.last)
            }
            nextCheck < giveUp -> setAlarmClock(ACTION_ONSET, nextCheck) { putExtra(EXTRA_DAY, epochDay) }
            else -> armSmartAlarm(c)
        }
    }

    private fun armWindow(w: LongRange) = setAlarmClock(ACTION_WINDOW, w.first) {
        putExtra(EXTRA_START, w.first)
        putExtra(EXTRA_END, w.last)
    }

    private fun startWindow(start: Long, end: Long) {
        if (wakeJob?.isActive == true || end <= 0) return
        wakeJob = scope.launch {
            awake((end - start) * MS + BUZZ_MAX_MS + REARM_DELAY_MS + SYNC_WAIT_MS * 2) {
                catching { watchWindow(end) }.onFailure { log("window: $it") }
                wake()
                woken = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(end), ZoneId.systemDefault()).toLocalDate()
                // Until the ring is over and its alarm gone: the next backup takes the same slot, which that would delete.
                stopJob?.join()
                cleanup?.join()
                // The next backup is written once this window is over, so a strap alarm for today's time can't ring again.
                delay(((end - System.currentTimeMillis() / MS) * MS).coerceAtLeast(0) + REARM_DELAY_MS)
                catching { armSmartAlarm(settings.smartAlarm.first()) }.onFailure { log("re-arm: $it") }
            }
        }
    }

    /** Returns once the last minutes look like light sleep, or at the window's [end]. */
    private suspend fun watchWindow(end: Long) {
        val now = { System.currentTimeMillis() / MS }
        val baseline = (now() - BASELINE_DAYS * DAY_S).let { from ->
            val sleep = SleepSource(dao)
            SmartWake.baseline(sleep.sessionsOnce(from, now()).flatMap { sleep.stagesOnce(it) }, dao.activityOnce(from, now()))
        }
        log("window: until $end, baseline $baseline")
        while (now() < end) {
            withTimeoutOrNull((end - now()) * MS) { syncAndWait(SYNC_WAIT_MS) }
            if (SmartWake.shouldWake(dao.activityOnce(now() - RECENT_S, now()), baseline)) {
                log("window: light sleep, waking")
                return
            }
            delay(minOf(POLL_MS, (end - now()).coerceAtLeast(0) * MS))
        }
    }

    private suspend fun wake() {
        _ringing.value = true
        // The strap's own alarm in Halo's slot, as tapping its front stops it. The phone's buzz (Aus only) when it can't.
        val rung = catching { writeBackup(SmartWake.ringAt(System.currentTimeMillis() / MS)) }.isSuccess && pendingBackup == null
        if (!rung) {
            pendingBackup = null
            catching { strap.startCallBuzz(pulsed = true) }.onFailure { log("wake buzz: $it") }
        }
        val stop = PendingIntent.getBroadcast(
            app, 0, Intent(app, HaloReceiver::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_unstrap)
                .setContentTitle(app.getString(R.string.halo_wake_title))
                .setContentText(app.getString(R.string.halo_wake_text))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setDeleteIntent(stop)
                .addAction(0, app.getString(R.string.halo_wake_stop), stop)
                .build(),
        )
        stopJob = scope.launch {
            delay(BUZZ_MAX_MS)
            stopWake()
        }
    }

    /**
     * Strap alarm at [at] on that weekday only, in Halo's slot (the highest free one), replacing the one written before.
     * A weekday rather than "once", so it rings on the wake day even when that isn't tomorrow; Halo takes it away after waking.
     */
    private suspend fun writeBackup(at: Long) {
        pendingBackup = at
        val time = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(at), ZoneId.systemDefault())
        val (caps, existing) = strap.readAlarms()
        val mine = settings.backupAlarmIndex.first()
        val used = existing.map { it.index }.toSet() - setOfNotNull(mine)
        val index = mine?.takeIf { it < caps.maxCount } ?: (caps.maxCount - 1 downTo 0).firstOrNull { it !in used }
            ?: return log("backup: no free strap alarm")
        val day = 1 shl (time.dayOfWeek.value - 1)
        strap.saveAlarm(Alarm(index, time.hour, time.minute, day, enabled = true), isNew = existing.none { it.index == index })
        settings.setBackupAlarmIndex(index)
        pendingBackup = null
        log("backup: strap alarm $index at ${time.toLocalTime()}")
    }

    private suspend fun deleteBackup() {
        pendingBackup = null
        val index = settings.backupAlarmIndex.first() ?: return
        catching { strap.deleteAlarm(index) }
            .onSuccess { settings.setBackupAlarmIndex(null) }
            .onFailure { log("backup: delete failed: $it") }
    }

    // Time buzz

    private fun armTimeBuzz(c: TimeBuzzConfig) {
        val next = TimeBuzz.nextAt(ZonedDateTime.now(), c)
        if (next == null) cancel(ACTION_TIME) else setExact(ACTION_TIME, next.toEpochSecond())
    }

    private suspend fun onTime() {
        try {
            if (!quiet()) strap.buzz(TimeBuzz.pattern(LocalTime.now()))
        } finally {
            armTimeBuzz(settings.timeBuzz.first())
        }
    }

    // Movement reminder

    private suspend fun onMove() {
        if (!settings.moveReminder.first()) return
        try {
            val now = System.currentTimeMillis() / MS
            val (next, buzz) = MoveReminder.check(moveState, now, strap.todaySteps.value?.steps, LocalTime.now().hour, quiet())
            moveState = next
            if (buzz) strap.buzz(MoveReminder.PATTERN)
        } finally {
            setExact(ACTION_MOVE, System.currentTimeMillis() / MS + MoveReminder.CHECK_S)
        }
    }

    /** Not now: the strap isn't connected or worn, a workout is recording, or its newest minute is asleep. */
    private suspend fun quiet(): Boolean {
        val now = System.currentTimeMillis() / MS
        val newest = dao.activityOnce(now - HOUR_S, now).lastOrNull()
        return strap.connection.value !is ConnectionState.Connected ||
            workout.state.value !is WorkoutState.Idle ||
            dao.lastWearEvent()?.worn == false ||
            (newest != null && SmartWake.asleep(newest))
    }

    // Plumbing

    /** Keeps the CPU on for [block] (at most [timeoutMs]): an alarm's broadcast only keeps it on while the receiver runs. */
    private suspend fun <T> awake(timeoutMs: Long, block: suspend () -> T): T {
        val lock = requireNotNull(app.getSystemService(PowerManager::class.java)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "halo:work")
        lock.acquire(timeoutMs)
        try {
            return block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private suspend fun syncAndWait(timeoutMs: Long) {
        if (strap.connection.value !is ConnectionState.Connected) strap.backgroundConnect()
        withTimeoutOrNull(timeoutMs) {
            coroutineScope {
                val ended = async(start = CoroutineStart.UNDISPATCHED) { strap.syncEnded.first() }
                strap.syncNow()
                ended.await()
            }
        }
    }

    private fun pending(action: String, extras: Intent.() -> Unit = {}): PendingIntent = PendingIntent.getBroadcast(
        app, action.hashCode(), Intent(app, HaloReceiver::class.java).setAction(action).apply(extras),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Wake-up alarms: exact even in Doze, shown as the next alarm (Halo is an alarm clock, so USE_EXACT_ALARM). */
    private fun setAlarmClock(action: String, atSeconds: Long, extras: Intent.() -> Unit = {}) {
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(atSeconds * MS, open), pending(action, extras))
    }

    private fun setExact(action: String, atSeconds: Long) {
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atSeconds * MS, pending(action))
        } catch (e: SecurityException) {
            log("exact alarm refused, setting a window: $e")
            alarms.setWindow(AlarmManager.RTC_WAKEUP, atSeconds * MS, TIME_WINDOW_MS, pending(action))
        }
    }

    private fun cancel(action: String) = alarms.cancel(pending(action))

    private fun log(message: String) {
        Log.i(TAG, message)
    }

    companion object {
        const val ACTION_ONSET = "io.github.nphjfvp.halo.ONSET"
        const val ACTION_WINDOW = "io.github.nphjfvp.halo.WINDOW"
        const val ACTION_TIME = "io.github.nphjfvp.halo.TIME"
        const val ACTION_STOP = "io.github.nphjfvp.halo.STOP"
        const val ACTION_MOVE = "io.github.nphjfvp.halo.MOVE"
        const val ACTION_REST = "io.github.nphjfvp.halo.REST"
        const val ACTION_FIND_STOP = "io.github.nphjfvp.halo.FIND_STOP"
        /** Two firm buzzes, apart from the movement reminder's rising pair. */
        private val REST_PATTERN = listOf(400, 150, 400)
        private const val EXTRA_DAY = "day"
        private const val EXTRA_START = "start"
        private const val EXTRA_END = "end"
        private const val CHANNEL = "halo_wake"
        private const val NOTIFICATION_ID = 0x4A10
        private const val TAG = "halo"
        private const val MS = 1000L
        private const val DAY_S = 86_400L
        private const val HOUR_S = 3600L
        private const val RECENT_S = 600L
        private const val RECHECK_S = 1800L
        private const val POLL_MS = 180_000L
        private const val SYNC_WAIT_MS = 90_000L
        private const val BUZZ_MAX_MS = 300_000L
        private const val TIME_WINDOW_MS = 60_000L
        private const val REARM_DELAY_MS = 60_000L
        private const val WORK_MS = 60_000L
        private const val ONSET_HOUR = 4
        private const val EVENING_HOUR = 20
        private const val BASELINE_DAYS = 14
    }
}

/** Halo's alarms, the wake notification's stop button, and the boot that clears every alarm (the app start re-arms them). */
class HaloReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Starting the process is enough after a boot: OpenStrapApp.onCreate re-arms everything.
        val container = (context.applicationContext as OpenStrapApp).container
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> Unit
            GymTracker.ACTION_GYM -> container.gym.onProximity(intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false))
            MandarinCoach.ACTION_STOP -> container.mandarin.stop()
            MandarinCoach.ACTION_QUIZ -> container.mandarin.onQuiz()
            HaloScheduler.ACTION_FIND_STOP -> container.phoneRinger.stop()
            else -> container.halo.onAlarm(intent)
        }
    }
}
