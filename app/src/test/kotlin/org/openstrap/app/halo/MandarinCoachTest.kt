package org.openstrap.app.halo

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.MaxHeartRates
import org.openstrap.app.data.settings.SettingsStore
import org.openstrap.app.device.WorkoutSession
import org.openstrap.app.testing.idleStrap
import org.openstrap.app.testing.inMemoryDb
import org.openstrap.app.testing.profile
import org.openstrap.app.ui.halo.MandarinViewModel
import org.openstrap.app.ui.halo.PracticeViewModel
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowTextToSpeech
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MandarinCoachTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = inMemoryDb()
    private val settings = HaloSettings(app)
    private val coach = run {
        val dao = db.healthDao()
        val strap = idleStrap()
        val max = MaxHeartRates(dao, flowOf(profile()), scope)
        val workout = WorkoutSession(app, dao, SettingsStore(app), strap, max, scope = scope)
        MandarinCoach(app, settings, strap, GymTracker(app, settings, strap, dao, workout, max, scope), { null }, "", scope)
    }
    private val accelerometer = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
    private val sensors = shadowOf(app.getSystemService(SensorManager::class.java)).also { it.addSensor(accelerometer) }
    private val day = Mandarin.day(LocalDateTime.now())
    private val jump by lazy { coach.phrases.first { it.move == Mandarin.Move.Jump } }

    @Before fun setUp() = runBlocking {
        settings.setHome(null)
        settings.setMandarinQuiz(day.minusDays(1))
        settings.setMandarinPath(Mandarin.Path.Talk)
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    /** Runs [block] while the main thread does its part and the voice, once asked for, comes up with Chinese. */
    private fun <T> pumped(block: suspend () -> T): T {
        val result = scope.async { block() }
        while (!result.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowTextToSpeech.getLastTextToSpeechInstance()?.let {
                ShadowTextToSpeech.addLanguageAvailability(Locale.SIMPLIFIED_CHINESE)
                shadowOf(it).onInitListener.onInit(TextToSpeech.SUCCESS)
            }
            Thread.sleep(POLL_MS)
        }
        return runBlocking { result.await() }
    }

    private fun spoken() = ShadowTextToSpeech.getLastTextToSpeechInstance()?.let { shadowOf(it).spokenTextList }.orEmpty()

    @Test fun `without headphones it only speaks at a tap`() {
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        audio.setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()))
        pumped { coach.say(jump, aloud = false) }
        assertEquals("the phone's speaker stays silent", emptyList<String>(), spoken())
        pumped { coach.say(jump, aloud = true) }
        assertEquals(listOf(jump.hanzi), spoken())
        audio.setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()))
        pumped { coach.say(jump, aloud = false) }
        assertEquals(listOf(jump.hanzi, jump.hanzi), spoken())
    }

    @Test fun `learning needs a home and to notice leaving it`() {
        assertEquals(LearningProblem.NoHome, pumped { coach.learn(15) })
        runBlocking { settings.setHome(GymPlace(48.1, 11.5)) }
        assertEquals(LearningProblem.NotAllowed, pumped { coach.learn(15) })
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals("only while the app is open isn't enough", LearningProblem.NotAllowed, pumped { coach.learn(15) })
        assertNull(coach.learning.value)
    }

    @Test fun `a lesson at home shows the phrase, says it only over headphones and brings the quiz`() {
        val still = coach.phrases.filter { it.move == Mandarin.Move.Still }.map { it.hanzi }
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        homeAnd(48.1)
        audio.setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()))
        lieStill()
        assertTrue(coach.learning.value?.phrase?.hanzi in still)
        assertEquals("nobody around hears it", emptyList<String>(), spoken())
        audio.setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLE_HEADSET).build()))
        lieStill()
        until { spoken().isNotEmpty() }
        assertTrue(spoken().first() in still)
        coach.stop()
        until { coach.learning.value == null }
        assertEquals("the phone's sensors rest again", 0, sensors.listeners.size)
        until { shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.isNotEmpty() }
    }

    @Test fun `away from home it doesn't start`() {
        homeAnd(48.2)
        assertEquals(LearningProblem.Away, pumped { coach.learn(15) })
        assertNull(coach.learning.value)
    }

    /** Home is saved and everything allowed, with the phone at this [latitude] now. */
    private fun homeAnd(latitude: Double) {
        runBlocking { settings.setHome(GymPlace(48.1, 11.5)) }
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val here = Location(LocationManager.NETWORK_PROVIDER)
        here.latitude = latitude
        here.longitude = 11.5
        here.accuracy = 20f
        here.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        locations.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, here)
    }

    /** Starts a lesson with the phone lying still for half a minute, until it has a phrase for that. */
    private fun lieStill() {
        assertNull(pumped { coach.learn(15) })
        until { coach.learning.value != null && sensors.listeners.isNotEmpty() }
        for (i in 0..1_500L) {
            val at = (100_000L + i * 20) * 1_000_000
            sensors.sendSensorEventToListeners(
                SensorEventBuilder.newBuilder().setSensor(accelerometer).setTimestamp(at).setValues(floatArrayOf(0f, 0f, 9.81f)).build(),
            )
        }
        until { coach.learning.value?.phrase != null }
    }

    private fun until(done: () -> Boolean) {
        val end = System.nanoTime() + WAIT_NS
        while (!done()) {
            assertTrue("waited too long", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    @Test fun `the quiz is told about once, and only after a day with phrases`() = runBlocking {
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        coach.start()
        settings.setMandarinQuiz(day)
        coach.onQuiz()
        settle()
        assertEquals("done already", 0, shown.size())
        settings.setMandarinQuiz(day.minusDays(1))
        settings.heard(jump.hanzi, day)
        coach.onQuiz()
        settle()
        assertEquals(1, shown.size())
        assertEquals(day.toEpochDay().toInt(), settings.mandarinQuiz.first())
    }

    @Test fun `a phrase heard three times is asked for before it's said`() {
        homeAnd(48.1)
        val still = coach.phrases.filter { it.move == Mandarin.Move.Still }
        runBlocking { for (p in still) repeat(3) { settings.heard(p.hanzi, day) } }
        shadowOf(app.getSystemService(AudioManager::class.java))
            .setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLE_HEADSET).build()))
        lieStill()
        until { spoken().size >= 2 }
        val asked = still.first { it.german == spoken().first() }
        assertEquals("the meaning first", listOf(asked.german, asked.hanzi), spoken().take(2))
        coach.stop()
        until { coach.learning.value == null }
    }

    @Test fun `a mistake counts once and comes back, and the last answer ends the round`() {
        runBlocking { settings.answered(jump.hanzi, right = false, day.minusDays(30)) }
        val before = runBlocking { settings.mandarin.first().getValue(jump.hanzi).misses }
        val vm = MandarinViewModel(settings, coach)
        pumped { coach.canSpeak() }
        vm.startQuiz()
        settle()
        repeat(vm.quiz.value!!.new.size) { vm.nextWord() }
        assertNull(vm.quiz.value!!.word)
        var missed = false
        while (true) {
            val q = vm.quiz.value!!.question ?: break
            val miss = q.phrase == jump && !missed
            missed = missed || miss
            vm.answer(if (miss) q.options.first { it != q.right } else q.right)
            // Tapped twice, or changed: the first answer stands.
            vm.answer(q.right)
            settle()
            vm.nextQuestion()
        }
        settle()
        val done = vm.quiz.value!!
        assertEquals(done.asked - 1, done.right)
        assertEquals("the mistake once more", listOf(jump), done.questions.drop(done.asked).map { it.phrase })
        val known = runBlocking { settings.mandarin.first() }
        assertEquals(before + 1, known.getValue(jump.hanzi).misses)
        assertEquals("asked today", day, known.getValue(jump.hanzi).memory?.day)
        assertEquals(day.toEpochDay().toInt(), runBlocking { settings.mandarinQuiz.first() })
        assertEquals("nothing more today", 0, Mandarin.due(coach.lists(Mandarin.Path.Talk).flatten(), known, day).size)
    }

    private fun plug(device: Int) = shadowOf(app.getSystemService(AudioManager::class.java))
        .setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(device).build()))

    @Test fun `listening needs headphones but no home, and counts nothing as known`() {
        val before = runBlocking { settings.mandarin.first() }
        plug(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        assertEquals(LearningProblem.NoHeadphones, pumped { coach.listen(15) })
        assertNull(coach.learning.value)
        plug(AudioDeviceInfo.TYPE_BLE_HEADSET)
        assertNull(pumped { coach.listen(15) })
        until { spoken().size >= 3 }
        val p = coach.words(Mandarin.Path.Talk).map { it.example ?: it }.first { it.hanzi == spoken().first() }
        assertEquals("heard, meant, heard", listOf(p.hanzi, p.german, p.hanzi), spoken().take(3))
        assertEquals(p, coach.learning.value?.phrase)
        coach.stop()
        until { coach.learning.value == null }
        assertEquals(before, runBlocking { settings.mandarin.first() })
    }

    @Test fun `a round by ear stays silent without headphones until it's tapped`() {
        plug(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        pumped { coach.canSpeak() }
        val vm = MandarinViewModel(settings, coach)
        vm.startQuiz()
        settle()
        repeat(vm.quiz.value!!.new.size) { vm.nextWord() }
        settle()
        val q = vm.quiz.value!!.question!!
        assertTrue("asked by ear", q.byEar)
        assertEquals(emptyList<String>(), spoken())
        vm.say(q.right)
        settle()
        assertEquals(listOf(q.right.hanzi), spoken())
    }

    @Test fun `without a Chinese voice the round is asked in writing`() {
        val vm = MandarinViewModel(settings, coach)
        vm.startQuiz()
        settle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        settle()
        assertEquals(LearningProblem.NoVoice, vm.problem.value)
        assertTrue(vm.quiz.value!!.questions.none { it.byEar })
    }

    @Test fun `practice counts the first try and leaves the memory alone`() {
        val before = runBlocking { settings.mandarin.first() }
        val vm = PracticeViewModel(settings, coach, sound = { it })
        vm.start(Drills.Kind.Speak)
        settle()
        vm.heard(emptyList())
        assertNull("closed without a word", vm.drill.value!!.verdict)
        vm.heard(listOf("错"))
        assertEquals(false, vm.drill.value!!.verdict)
        vm.heard(listOf(vm.drill.value!!.task!!.phrase.hanzi))
        assertEquals("said again", true to 0, vm.drill.value!!.let { it.verdict to it.right })
        vm.next()
        vm.heard(listOf("错", vm.drill.value!!.task!!.phrase.hanzi))
        assertEquals(true to 1, vm.drill.value!!.let { it.verdict to it.right })
        vm.start(Drills.Kind.Build)
        settle()
        val task = vm.drill.value!!.task as Drills.Task.Build
        for (p in Drills.parts(task.phrase)) vm.tap(task.parts.indices.first { it !in vm.drill.value!!.built && task.parts[it] == p })
        vm.check()
        assertEquals(true, vm.drill.value!!.verdict)
        vm.tap(0)
        assertEquals("done is done", task.parts.size, vm.drill.value!!.built.size)
        assertEquals(before, runBlocking { settings.mandarin.first() })
    }

    /** What was launched gets real time, on its own threads and on the main one. */
    private fun settle() = repeat(ROUNDS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(POLL_MS)
    }

    private companion object {
        const val POLL_MS = 10L
        const val ROUNDS = 30
        const val WAIT_NS = 20_000_000_000L
    }
}
