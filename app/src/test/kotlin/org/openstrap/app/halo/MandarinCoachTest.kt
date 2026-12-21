package org.openstrap.app.halo

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowTextToSpeech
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
    private val day = Mandarin.day(LocalDateTime.now())
    private val jump by lazy { coach.phrases.first { it.move == Mandarin.Move.Jump } }

    @Before fun setUp() = runBlocking {
        settings.setHome(null)
        settings.setMandarinQuiz(day.minusDays(1))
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

    @Test fun `a mistake counts once, and the last answer ends the quiz`() {
        runBlocking {
            settings.answered(jump.hanzi, right = true)
            settings.heard(jump.hanzi, day)
        }
        val before = runBlocking { settings.mandarin.first().getValue(jump.hanzi).misses }
        val vm = MandarinViewModel(settings, coach)
        settle()
        vm.startQuiz()
        val questions = vm.quiz.value!!.questions
        val index = questions.indexOfFirst { it.phrase == jump }
        questions.forEachIndexed { i, q ->
            vm.answer(if (i == index) q.options.first { it != q.phrase } else q.phrase)
            // Tapped twice, or changed: the first answer stands.
            vm.answer(q.phrase)
            settle()
            vm.nextQuestion()
        }
        settle()
        assertNull(vm.quiz.value!!.question)
        assertEquals(questions.size - 1, vm.quiz.value!!.right)
        assertEquals(before + 1, runBlocking { settings.mandarin.first().getValue(jump.hanzi).misses })
        assertEquals(day.toEpochDay().toInt(), runBlocking { settings.mandarinQuiz.first() })
    }

    /** What was launched gets real time, on its own threads and on the main one. */
    private fun settle() = repeat(ROUNDS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(POLL_MS)
    }

    private companion object {
        const val POLL_MS = 10L
        const val ROUNDS = 30
    }
}
