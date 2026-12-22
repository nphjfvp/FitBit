package org.openstrap.app.halo

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.R
import org.openstrap.app.data.catching
import org.openstrap.app.device.StrapController
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** A learning time under way: until when (epoch seconds), and the phrase said last. */
data class Learning(val until: Long, val phrase: Mandarin.Phrase? = null)

/** What keeps a learning time from starting. */
enum class LearningProblem(val text: Int) {
    NoHome(R.string.halo_mandarin_no_home),
    NotAllowed(R.string.halo_mandarin_not_allowed),
    Unsure(R.string.halo_error_location),
    Away(R.string.halo_mandarin_away),
    NoVoice(R.string.halo_mandarin_no_voice),
    NoHeadphones(R.string.halo_mandarin_no_headphones),
    NoEar(R.string.halo_mandarin_no_ear),
}

/**
 * The learning time of [Mandarin]: started by hand, only at home, over by itself. The phone's accelerometer and the
 * strap's steps tell what you are doing ([Motion]), the strap buzzes and the phone's voice says it. The voice only
 * plays over headphones, so nobody around ever hears it. In the evening a notification tells of the day's round.
 *
 * shortcut: any Bluetooth audio counts as headphones, a speaker too; ask for the device's name if that turns out wrong.
 */
@Suppress("TooManyFunctions", "LongParameterList") // One learning time, and the quiz that comes from it.
class MandarinCoach(
    private val app: Application,
    private val settings: HaloSettings,
    private val strap: StrapController,
    /** Knows where the phone is. */
    private val places: GymTracker,
    /** When you usually go to sleep, as of a day. */
    private val usualBed: suspend (LocalDate) -> LocalTime?,
    /** The row key of the page its notifications open. */
    private val page: String,
    private val scope: CoroutineScope,
) {
    private val sensors = requireNotNull(app.getSystemService(SensorManager::class.java))
    private val audio = requireNotNull(app.getSystemService(AudioManager::class.java))
    private val power = requireNotNull(app.getSystemService(PowerManager::class.java))
    private val alarms = requireNotNull(app.getSystemService(AlarmManager::class.java))
    private val notifications = requireNotNull(app.getSystemService(NotificationManager::class.java))
    private val speaker = Speaker(app)
    private var job: Job? = null

    /** Every phrase there is. */
    val phrases: List<Mandarin.Phrase> by lazy {
        Mandarin.phrases(read(R.raw.mandarin))
    }

    private fun read(file: Int) = app.resources.openRawResource(file).bufferedReader().use { it.readText() }

    private val talk by lazy { Mandarin.words(read(R.raw.talk)) }
    private val hsk by lazy { Mandarin.words(read(R.raw.hsk1)) }

    /** The talks to listen to. */
    val scenes: List<Scenes.Scene> by lazy { Scenes.parse(read(R.raw.scenes)) }

    /** The words of a [path], in learning order. */
    fun words(path: Mandarin.Path): List<Mandarin.Phrase> = when (path) {
        Mandarin.Path.Talk -> talk
        Mandarin.Path.Hsk -> hsk
    }

    /** All there is to ask about, the words of [path] first. */
    fun lists(path: Mandarin.Path): List<List<Mandarin.Phrase>> =
        listOf(words(path), phrases) + (Mandarin.Path.entries - path).map(::words)

    private val _learning = MutableStateFlow<Learning?>(null)
    val learning: StateFlow<Learning?> = _learning.asStateFlow()

    fun start() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.halo_mandarin_channel), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(QUIZ_CHANNEL, app.getString(R.string.halo_mandarin_quiz_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        scope.launch { catching { armQuiz() }.onFailure { e -> Log.w(TAG, "mandarin: quiz: $e") } }
    }

    /** Saves where the phone is now as home; false when that can't be told. */
    suspend fun setHomeHere(): Boolean {
        val here = places.here(indoors = true) ?: return false
        settings.setHome(GymPlace(here.latitude, here.longitude))
        return true
    }

    /** Starts a learning time of [minutes], or returns what is in the way. */
    suspend fun learn(minutes: Int): LearningProblem? {
        val home = settings.home.first() ?: return LearningProblem.NoHome
        val here = if (places.hasBackgroundLocation) places.here(indoors = true) else null
        val problem = when {
            !places.hasBackgroundLocation -> LearningProblem.NotAllowed
            here == null -> LearningProblem.Unsure
            Mandarin.away(0, metres(here, home), here.accuracy) == null -> LearningProblem.Away
            !canSpeak() -> LearningProblem.NoVoice
            else -> null
        }
        if (problem == null) begin(minutes) { move(home, it) }
        return problem
    }

    /** Starts [minutes] of asking for words by ear alone, or returns what is in the way. */
    suspend fun listen(minutes: Int): LearningProblem? {
        val problem = when {
            !headphones() -> LearningProblem.NoHeadphones
            !canSpeak() -> LearningProblem.NoVoice
            else -> null
        }
        if (problem == null) begin(minutes, ::askByEar)
        return problem
    }

    private suspend fun begin(minutes: Int, lesson: suspend (Long) -> Unit) {
        job?.cancelAndJoin()
        job = scope.launch { catching { run(minutes, lesson) }.onFailure { e -> Log.w(TAG, "mandarin: $e") } }
    }

    /** Whether the phone has a Chinese voice. A voice that never comes up counts as none. */
    suspend fun canSpeak(): Boolean = withTimeoutOrNull(VOICE_MS) { speaker.ready() } == true

    fun stop() {
        job?.cancel()
    }

    /** Says [p]: at a tap out loud, else only over headphones. */
    suspend fun say(p: Mandarin.Phrase, aloud: Boolean) {
        if ((aloud || headphones()) && speaker.ready()) speaker.say(p, meaning = false)
    }

    /** Plays the whole of [scene], out loud as it's only ever asked for by a tap; false without a voice for it. */
    suspend fun play(scene: Scenes.Scene): Boolean = canSpeak().also { if (it) speaker.play(scene.lines) }

    /** Stops what a tap had it say. */
    fun hush() = speaker.stop()

    /** One short buzz on the strap; nothing without it. */
    suspend fun buzz() {
        catching { strap.buzz(BUZZ) }
    }

    // Held for as long as the learning time runs, with the limit as a net; released below.
    private suspend fun run(minutes: Int, lesson: suspend (Long) -> Unit) {
        val until = seconds() + minutes * MINUTE_S
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "halo:mandarin")
        lock.acquire((minutes + 1) * MINUTE_S * MS)
        val noisy = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(app, unplugged, noisy, ContextCompat.RECEIVER_NOT_EXPORTED)
        _learning.value = Learning(until)
        show()
        try {
            lesson(until)
        } finally {
            speaker.stop()
            app.unregisterReceiver(unplugged)
            if (lock.isHeld) lock.release()
            _learning.value = null
            notifications.cancel(ID)
            withContext(NonCancellable) { armQuiz() }
        }
    }

    /** Says what the body does until [until], or until the phone is away from [home]. */
    private suspend fun move(home: GymPlace, until: Long) {
        val motion = Motion()
        val feeling = Feeling(motion)
        sensors.registerListener(feeling, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SAMPLE_US)
        try {
            coroutineScope {
                val steps = launch { strap.todaySteps.filterNotNull().collect { motion.steps(it.steps) } }
                val atHome = launch { stayAtHome(home) }
                talk(motion, until, atHome)
                steps.cancel()
                atHome.cancel()
            }
        } finally {
            sensors.unregisterListener(feeling)
        }
    }

    /**
     * Goes through what was begun until [until], or until the headphones are gone: what a sentence means, then how to say
     * the next, and so on. Nothing is counted as known by it, as nobody hears the answers.
     */
    private suspend fun askByEar(until: Long) {
        val pool = Drills.pool(words(settings.mandarinPath.first()), settings.mandarin.first()).map { it.example ?: it }
        generateSequence { pool.shuffled() }.flatten().forEachIndexed { i, p ->
            // A call goes first.
            while (audio.mode != AudioManager.MODE_NORMAL) delay(TICK_MS)
            if (seconds() >= until || !headphones()) return
            _learning.update { it?.copy(phrase = p) }
            show()
            speaker.teach(p, backwards = i % 2 == 1)
            delay(TICK_MS)
        }
    }

    /** Says what is going on until [until], or until [atHome] is over. */
    private suspend fun talk(motion: Motion, until: Long, atHome: Job) {
        var last: Mandarin.Move? = null
        var at = 0L
        while (seconds() < until && atHome.isActive) {
            delay(TICK_MS)
            val move = motion.take()
            if (move == null || !Mandarin.speaks(seconds(), move, last, at)) continue
            last = move
            at = seconds()
            tell(move)
        }
    }

    private suspend fun tell(move: Mandarin.Move) {
        val known = settings.mandarin.first()
        val p = Mandarin.pick(phrases, move, known) ?: return
        buzz()
        delay(BUZZ_LEAD_MS)
        val new = (known[p.hanzi]?.heard ?: 0) < WITH_MEANING
        if (headphones() && audio.mode == AudioManager.MODE_NORMAL) if (new) speaker.say(p, meaning = true) else speaker.ask(p)
        settings.heard(p.hanzi, Mandarin.day(LocalDateTime.now()))
        _learning.update { it?.copy(phrase = p) }
        show()
    }

    /** Returns once the phone is away from [home], or its place stays unknown. */
    private suspend fun stayAtHome(home: GymPlace) {
        var unsure: Int? = 0
        while (unsure != null) {
            delay(CHECK_MS)
            val here = places.here(indoors = true)
            unsure = Mandarin.away(unsure, here?.let { metres(it, home) }, here?.accuracy)
        }
        Log.i(TAG, "mandarin: not at home any more")
    }

    private fun metres(here: Location, home: GymPlace): Float {
        val result = FloatArray(1)
        Location.distanceBetween(here.latitude, here.longitude, home.latitude, home.longitude, result)
        return result[0]
    }

    private fun headphones() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

    /** Pulling the headphones out would send the rest of the sentence to the phone's speaker. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = speaker.stop()
    }

    private inner class Feeling(private val motion: Motion) : SensorEventListener {
        private var checked = 0L
        private var inHand = false

        override fun onSensorChanged(e: SensorEvent) {
            val ms = e.timestamp / NS_PER_MS
            if (ms - checked >= MS) {
                checked = ms
                // With the screen on the phone is being looked at, not in the pocket.
                inHand = power.isInteractive
            }
            motion.add(ms, e.values[0], e.values[1], e.values[2], inHand)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** The learning time's notification: until when, the phrase said last, and a way to end it. */
    private fun show() {
        val l = _learning.value ?: return
        val until = LocalDateTime.ofInstant(java.time.Instant.ofEpochSecond(l.until), ZoneId.systemDefault()).toLocalTime()
        val text = l.phrase?.let { app.getString(R.string.halo_mandarin_said, it.hanzi, it.pinyin, it.german) }
            ?: app.getString(R.string.halo_mandarin_waiting)
        notifications.notify(
            ID,
            NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_stat_unstrap)
                .setContentTitle(app.getString(R.string.halo_mandarin_until, org.openstrap.app.presentation.TimeOfDay.format(until)))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(journalIntent(app, page))
                .addAction(0, app.getString(R.string.halo_mandarin_stop), pending(ACTION_STOP)).build(),
        )
    }

    /** Notes that the round of [day] is done, so this evening stays quiet. */
    suspend fun quizDone(day: LocalDate) {
        settings.setMandarinQuiz(day)
        armQuiz()
    }

    /** Sets the next evening to look for something to ask: today's, or tomorrow's once that's done; past its time, in a minute. */
    private suspend fun armQuiz() {
        if (settings.mandarin.first().isEmpty()) return
        val now = LocalDateTime.now()
        val today = Mandarin.day(now)
        val done = settings.mandarinQuiz.first() == today.toEpochDay().toInt()
        val at = maxOf(Mandarin.quizAt(if (done) today.plusDays(1) else today, usualBed(now.toLocalDate())), now.plusMinutes(1))
        alarms.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pending(ACTION_QUIZ),
        )
    }

    internal fun onQuiz() {
        scope.launch {
            val day = Mandarin.day(LocalDateTime.now())
            val due = settings.mandarinQuiz.first() != day.toEpochDay().toInt() && Mandarin.reminds(settings.mandarin.first(), day)
            quizDone(day)
            if (due) notifications.notify(
                QUIZ_ID,
                NotificationCompat.Builder(app, QUIZ_CHANNEL).setSmallIcon(R.drawable.ic_stat_unstrap)
                    .setContentTitle(app.getString(R.string.halo_mandarin_quiz_title))
                    .setContentText(app.getString(R.string.halo_mandarin_quiz_text))
                    .setAutoCancel(true).setContentIntent(journalIntent(app, page)).build(),
            )
        }
    }

    private fun pending(action: String) = PendingIntent.getBroadcast(
        app, action.hashCode(), Intent(app, HaloReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun seconds() = System.currentTimeMillis() / MS

    companion object {
        const val ACTION_STOP = "io.github.nphjfvp.halo.MANDARIN_STOP"
        const val ACTION_QUIZ = "io.github.nphjfvp.halo.MANDARIN_QUIZ"
        private const val TAG = "halo"
        private const val CHANNEL = "halo_mandarin"
        private const val QUIZ_CHANNEL = "halo_mandarin_quiz"
        private const val ID = 0x4A12
        private const val QUIZ_ID = 0x4A13
        private const val MS = 1000L
        private const val MINUTE_S = 60L
        private const val NS_PER_MS = 1_000_000L
        private const val SAMPLE_US = 20_000
        private const val TICK_MS = 1_000L
        private const val CHECK_MS = 120_000L
        private const val VOICE_MS = 3_000L
        /** From the buzz to the voice, for the ear to be ready. */
        private const val BUZZ_LEAD_MS = 600L
        /** So many times a phrase comes with its meaning after it, then the meaning asks for it. */
        private const val WITH_MEANING = 3
        private val BUZZ = listOf(150)
        private val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}
