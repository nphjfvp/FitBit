package org.openstrap.app.ui.halo

import android.app.Application
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openstrap.app.data.HeartZones
import org.openstrap.app.data.MaxHeartRates
import org.openstrap.app.data.Recovery
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.data.WorkoutRecorder
import org.openstrap.app.data.Workouts
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.AppWorkoutHeartRate
import org.openstrap.app.data.db.WorkoutHeartRate
import org.openstrap.app.data.settings.SettingsStore
import org.openstrap.app.device.WorkoutSession
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.Breathing
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.GymPlace
import org.openstrap.app.halo.GymTracker
import org.openstrap.app.halo.HaloScheduler
import org.openstrap.app.halo.Diary
import org.openstrap.app.halo.Drills
import org.openstrap.app.halo.HaloSettings
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.MandarinCoach
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.halo.Morning
import org.openstrap.app.halo.MorningAdvice
import org.openstrap.app.halo.Routines
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.halo.TimeBuzzConfig
import org.openstrap.app.testing.ComposeRules
import org.openstrap.app.testing.idleStrap
import org.openstrap.app.testing.inMemoryDb
import org.openstrap.app.testing.night
import org.openstrap.app.testing.profile
import org.openstrap.app.ui.components.FloatingNavBar
import org.openstrap.app.ui.components.GlassHost
import org.openstrap.app.ui.components.LocalGlassHost
import org.openstrap.app.ui.dashboard.DayPicker
import org.openstrap.app.ui.dashboard.MomentHeader
import org.openstrap.app.ui.dashboard.StrapChip
import org.openstrap.app.ui.glow.GlowWorkoutDetailScreen
import org.openstrap.app.ui.glow.WorkoutsList
import org.openstrap.app.ui.root.Tab
import org.openstrap.app.ui.root.tabItems
import org.openstrap.app.ui.theme.OpenStrapTheme
import org.openstrap.app.ui.workout.PhoneSummary
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowTextToSpeech
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.sin

/**
 * Every Halo page and its main sheets, drawn with a sample day: a page that crashes or misses its text fails here.
 * Run with `-Proborazzi.test.record=true` (as .github/workflows/halo-shots.yml does) it also stores their pictures.
 *
 * One test method, as the settings are one store a process and the compose rule takes its content once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "de-rDE-w411dp-h2400dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HaloPagesTest {
    @get:Rule val rules = ComposeRules()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.systemDefault()
    private val clock: Clock = Clock.fixed(ZonedDateTime.of(TODAY, LocalTime.of(15, 20), zone).toInstant(), zone)
    private val now = clock.instant().epochSecond
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = inMemoryDb()
    private val settings = HaloSettings(app)
    private val host = GlassHost()
    private val missing = mutableListOf<String>()
    private var page by mutableStateOf<(@Composable () -> Unit)?>(null)

    private val agent = CoachAgent(settings, "[]", zone)
    private val med = MedViewModel(settings, { from, to -> MedData(beats(from, to), usualBed = LocalTime.of(23, 15)) }, clock)
    private val blood = BloodViewModel(settings, agent, "", clock)
    private val curves = CurvesViewModel(settings, ::beats, clock, zone)
    private val coach = CoachViewModel(settings, agent, { "{}" }, { it })
    private val lifts = LiftsViewModel(
        settings, agent, "",
        LiftsStrap(data = { LiftsData(mapOf(TODAY to 7.4), 71) }, beats = { _, _ -> listOf(96, 118, 143, 131) }), clock,
    )
    private val diary = DiaryViewModel(settings, { DiaryData(diaryNights(), steps(TODAY.minusDays(20), TODAY), 8_000, emptySet()) }, clock)
    private lateinit var mandarin: MandarinViewModel
    private lateinit var practice: PracticeViewModel
    private val halo by lazy {
        val dao = db.healthDao()
        val strap = idleStrap()
        val store = SettingsStore(app)
        val max = MaxHeartRates(dao, flowOf(profile()), scope)
        val workout = WorkoutSession(app, dao, store, strap, max, scope = scope)
        val places = GymTracker(app, settings, strap, dao, workout, max, scope)
        val teacher = MandarinCoach(app, settings, strap, places, { null }, "", scope)
        mandarin = MandarinViewModel(settings, teacher, clock)
        practice = PracticeViewModel(settings, teacher, sound = { it })
        HaloViewModel(
            settings, HaloScheduler(app, settings, strap, dao, workout, scope), places,
            { recovery() },
            { MorningAdvice(app, settings, strap, { recovery() }, ::steps, scope).tips(it) },
        )
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `every page draws a sample day`() {
        runBlocking { seed() }
        rules.compose.mainClock.autoAdvance = false
        rules.compose.setContent {
            OpenStrapTheme {
                CompositionLocalProvider(LocalGlassHost provides host) {
                    Box(Modifier.fillMaxWidth().background(Color.Black).testTag(TAG)) {
                        page?.let { key(it) { it() } }
                        host.layers.forEach { layer -> key(layer) { layer.content.value() } }
                    }
                }
            }
        }
        val pad = PaddingValues(bottom = 80.dp)
        val header: @Composable () -> Unit = {
            MomentHeader("Tagebuch", TODAY, StrapChip("82%", StrapChip.Dot.Fine, "", 82), {}, {}, DayPicker(), {}, {}, null, days = false)
        }
        val journal: @Composable (Int) -> Unit = { height ->
            Box(Modifier.height(height.dp)) {
                JournalScreen(JournalModels(med, lifts, blood, halo, diary), showing = true, header, pad, onOpen = {})
                FloatingNavBar(tabItems(), Tab.entries.indexOf(Tab.Journal), {}, Modifier.align(Alignment.BottomCenter), HazeState())
            }
        }
        shoot("journal", "Heute besser machen", "Letzter Tag", "Wie war dein Tag?", "Gym-Tagebuch", "Elvanse") { journal(PHONE_H) }
        shoot("journal-all", "Atmen", "Mandarin", "Blutwerte") { journal(TALL) }
        shoot("diary", "Nichts davon", "6 Tage mit, 14 ohne", "statt", "Schlaf danach", "Kein klarer Unterschied") { DiaryScreen(diary, pad) {} }
        shoot("diary-questions", "Eigenes hinzufügen", tap = "Auswahl ändern") { DiaryScreen(diary, pad) {} }
        val breath = { state: Breathing.State? -> @Composable { BreathPage(state, Breathing.Feel.Soft, pad, {}, {}, {}, {}) } }
        shoot("breath", "Atmen", "5 min", "Starten", "Zart", content = breath(null))
        shoot("breath-in", "Einatmen", "Noch 1:20", content = breath(Breathing.State.Breathe(Breathing.Phase.In, 80, felt = true)))
        shoot("breath-out", "Ausatmen", "Band vibriert gerade nicht", content = breath(Breathing.State.Breathe(Breathing.Phase.Out, 76, felt = false)))
        shoot("breath-done", "Geschafft", "Puls danach", "63", content = breath(Breathing.State.Done(68, 63, felt = true)))
        shoot("med", "Elvanse-Planer") { MedScreen(med, pad, {}) }
        shoot("health", "Gesundheits-Check") { HealthScreen(halo, pad) {} }
        shoot("blood", "Blutwerte", "Ferritin") { BloodScreen(blood, pad) {} }
        shoot("blood-open", "Referenz", tap = "Ferritin") { BloodScreen(blood, pad) {} }
        voice()
        val learn = @Composable { MandarinScreen(mandarin, practice, pad) {} }
        shoot("mandarin", "Gespräche", "Runde starten", "in etwa 14 Wochen", "Üben", "Beim Bewegen", content = learn)
        shoot("mandarin-moving", "Lernzeit starten", "Schon gehört", "wǒ tiào", tap = "Beim Bewegen", content = learn)
        shoot("mandarin-listen", "Lernzeit starten", "nur über Kopfhörer", tap = "Freihändig hören", content = learn)
        shoot("mandarin-words", "1 bis 10", "nǐ, du", tap = "Wortliste", content = learn)
        shoot("mandarin-new", "Neues Wort 1 von 5", "nǐ", tap = "Runde starten", content = learn)
        repeat(5) { mandarin.nextWord() }
        shoot("mandarin-quiz", "Frage 1 von 10", "Anhören", "Text zeigen", content = learn)
        mandarin.answer(mandarin.quiz.value!!.question!!.let { q -> q.options.first { it != q.right } })
        shoot("mandarin-answer", "Frage 1 von 11", "Falsch", "Richtig", "Weiter", content = learn)
        mandarin.closeQuiz()
        shoot("mandarin-build", "Aufgabe 1 von 10", "Übrige Wörter", tap = "Sätze bauen", content = learn)
        (practice.drill.value!!.task as Drills.Task.Build).parts.indices.forEach(practice::tap)
        practice.check()
        shoot("mandarin-build-wrong", "Lösung", "andere Reihenfolge", "Weiter", tap = "Sätze bauen", content = learn)
        shoot("mandarin-speak", "Aufgabe 1 von 10", "Lösung zeigen", tap = "Sprechen", content = learn)
        practice.heard(listOf("我听不懂"))
        shoot("mandarin-speak-wrong", "Verstanden: 我听不懂", "Noch mal sprechen", tap = "Sprechen", content = learn)
        shoot("mandarin-tones", "Welche Töne hörst du", tap = "Töne hören", content = learn)
        shoot("mandarin-scenes", "Hunger", "Verhör", "0 %", tap = "Szenen", content = learn)
        shoot("mandarin-scene", "Laut abspielen", "Text zeigen", tap = "Szenen|Hunger", content = learn)
        shoot("mandarin-scene-text", "Nǐ è ma?", "Hast du Hunger?", tap = "Szenen|Hunger|Text zeigen|Übersetzung zeigen", content = learn)
        shoot("mandarin-hsk", "in etwa 9 Wochen", "Stufe 1", tap = "HSK 1", content = learn)
        shoot("curves", "Kurven") { CurvesScreen(curves, coach, pad, {}, {}) }
        shoot("coach-setup") { CoachScreen(coach, pad) {} }
        shoot("coach-today") { TodayCoach(coach, {}) }
        shoot("coach-chat", "Wie war meine Nacht?") { Box(Modifier.height(PHONE_H.dp)) { CoachChat(coach, pad, {}, {}) } }
        shoot("settings", "Smarter Wecker", "Alltagssport per Standort", "Morgen-Tipp") { HaloScreen(halo, pad) {} }
        runBlocking {
            settings.setSmartAlarm(SmartAlarmConfig(enabled = true, days = 0b0011111))
            settings.setTimeBuzz(TimeBuzzConfig(enabled = true))
            settings.setMoves(true)
        }
        shoot("settings-on", "Weckzeit", "Standort immer zulassen") { HaloScreen(halo, pad) {} }
        shoot("settings-days", tap = "Tage") { HaloScreen(halo, pad) {} }
        shoot("gym", "Training starten", "Muskeln", "Zu kurz kommt") { LiftsScreen(lifts, pad) {} }
        shoot("gym-exercise", "Bankdrücken") { LiftsExercise(lifts, "Bankdrücken", pad, {}, {}) }
        shoot("gym-muscle", "Beine vorn", tap = "Brust, dazu") { LiftsExercise(lifts, "Bankdrücken", pad, {}, {}) }
        shoot("gym-done", "Bankdrücken", "Als Routine speichern") { LiftsWorkout(lifts, at(3), pad, {}, {}, {}) }
        shoot("gym-effective", "Eine Zielzahl pro Woche ist nicht belegt", tap = "Effektive Wdh.") { LiftsScreen(lifts, pad) {} }
        runBlocking { settings.addRoutine(Routines.Routine(1, "Push", planned())) }
        shoot("gym-routines", "Routinen", "Push", "Routine erstellen") { LiftsScreen(lifts, pad) {} }
        shoot("gym-routine", "Routine starten", "4 × 8, Pause 2:30") { LiftsRoutine(lifts, 1, pad) {} }
        shoot("gym-routine-open", "Sätze", "Nach oben", tap = "Seitheben") { LiftsRoutine(lifts, 1, pad) {} }

        runBlocking { settings.startWorkout(running()) }
        shoot("journal-running", "Training läuft") { journal(PHONE_H) }
        shoot("gym-running", "Training läuft", "Satz speichern", "Als Nächstes: Bankdrücken, Satz 3 von 4", "3 effektive Wdh.") {
            LiftsWorkout(lifts, now - RUNNING_S, pad, {}, {}, {})
        }
        shoot("gym-set", "Satz ändern", tap = "80 kg × 9") { LiftsWorkout(lifts, now - RUNNING_S, pad, {}, {}, {}) }
        shoot("gym-add", "Übung suchen oder neu eingeben", tap = "Übung hinzufügen") { LiftsWorkout(lifts, now - RUNNING_S, pad, {}, {}, {}) }

        val walks = listOf(everyday(0, 18), everyday(1, 22), everyday(9, 10))
        val weights = WorkoutRecorder.analyse(AppWorkout(at(2), at(2) + 3_600, STRENGTH, averageHeartRate = 118), emptyList(), MAX_HR, HeartZones.STANDARD)
        shoot("everyday-list", "Alltagssport", "2 Mal in 7 Tagen, 30 min mehr als davor") {
            WorkoutsList(TODAY, walks.map { it.analysis } + weights, null, {}, {}, {}, {}, {})
        }
        shoot("everyday-walk", "Alltagssport", "Change sport") { EverydayPage(walks.first(), pad) }
        shoot("everyday-change", "Now", tap = "Change sport") { EverydayPage(walks.first(), pad) }
        assertEquals(emptyList<String>(), missing)
    }

    /** A walk home of [minutes] minutes, [days] days ago, as saved from the strap's history. */
    private fun everyday(days: Int, minutes: Int): PhoneSummary {
        val start = at(days, hour = 14)
        val end = start + minutes * 60L
        val w = AppWorkout(
            start, end, Workouts.EVERYDAY_SPORT, averageHeartRate = 118, distanceMeters = minutes * 75f, distanceFromSteps = true,
            activeKcal = minutes * 5f, totalKcal = minutes * 6f,
        )
        val hr = (start..end step 5).map { AppWorkoutHeartRate(start, it, 108 + ((it - start) / 60).toInt(), false) }
        return PhoneSummary(
            WorkoutRecorder.analyse(w, hr, MAX_HR, HeartZones.STANDARD), hr.map { WorkoutHeartRate(start, it.timestamp, it.bpm) },
            start, end, null, distanceMeters = w.distanceMeters, distanceFromSteps = true,
        )
    }

    @Composable
    private fun EverydayPage(s: PhoneSummary, pad: PaddingValues) = Box(Modifier.height(TALL.dp)) {
        GlowWorkoutDetailScreen(s.analysis, s, listOf(s.analysis), null, pad, {}, {}, onTrim = { _, _ -> })
    }

    /** Brings up the phone's voice, with Chinese. */
    private fun voice() {
        mandarin.say(mandarin.phrases.first())
        settle()
        ShadowTextToSpeech.addLanguageAvailability(Locale.SIMPLIFIED_CHINESE)
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.SUCCESS)
    }

    /** Draws [content], taps [tap] if given (or one after the other, parted by |), stores the picture [name], and notes which of [texts] aren't there. */
    private fun shoot(name: String, vararg texts: String, tap: String? = null, content: @Composable () -> Unit) {
        // A lambda of its own, so the page starts afresh.
        page = { content() }
        settle()
        tap?.split('|')?.forEach {
            rules.compose.onAllNodes(hasText(it, substring = true)).onFirst().performClick()
            settle()
        }
        rules.compose.onNodeWithTag(TAG).captureRoboImage("build/halo-shots/$name.png")
        // A page's title is a content description.
        missing += texts.filter {
            rules.compose.onAllNodes(hasText(it, substring = true) or hasContentDescription(it, substring = true)).fetchSemanticsNodes().isEmpty()
        }.map { "$name: $it" }
    }

    /** The view models read on their own threads, so the page gets real time as well as the compose clock's. */
    private fun settle() = repeat(ROUNDS) {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        rules.compose.mainClock.advanceTimeBy(FRAMES_MS)
        Thread.sleep(REAL_MS)
    }

    private suspend fun seed() {
        settings.setHome(GymPlace(48.1, 11.5))
        for (hanzi in listOf("我在休息", "我在走路", "我走了几步", "我站起来", "我跳")) settings.heard(hanzi, TODAY)
        settings.setMedDose(50)
        settings.setMedMax(70)
        for (d in 14 downTo 1) {
            settings.addIntake(MedPlan.Intake(at(d, 7, 40), MedPlan.Kind.Elvanse, 50))
            settings.addIntake(MedPlan.Intake(at(d, 9 + d % 6, 0), MedPlan.Kind.Caffeine, 0))
        }
        settings.addIntake(MedPlan.Intake(at(0, 7, 45), MedPlan.Kind.Elvanse, 50))
        settings.addIntake(MedPlan.Intake(at(0, 10, 10), MedPlan.Kind.Caffeine, 0))
        settings.addBlood(
            listOf(
                Blood.Value(TODAY.minusDays(200), "Ferritin", 22.0, "ng/ml", 30.0, 400.0),
                Blood.Value(TODAY.minusDays(20), "Ferritin", 27.5, "ng/ml", 30.0, 400.0),
                Blood.Value(TODAY.minusDays(200), "Vitamin D (25-OH)", 18.0, "ng/ml", 30.0, 100.0),
                Blood.Value(TODAY.minusDays(20), "Vitamin D (25-OH)", 41.0, "ng/ml", 30.0, 100.0),
                Blood.Value(TODAY.minusDays(20), "TSH", 1.8, "mU/l", 0.4, 4.0),
                Blood.Value(TODAY.minusDays(20), "Hämoglobin", 15.1, "g/dl", 13.5, 17.5),
            ),
        )
        settings.editDiary {
            (20 downTo 1).map { d ->
                val drank = d % 3 == 2 && d < 20
                Diary.Entry(TODAY.minusDays(d.toLong()), if (drank) 3 else 3 + d % 2, mapOf("Alkohol" to drank, "Viel Stress" to (d % 5 == 0)))
            }
        }
        settings.setCoachHistory(
            listOf(
                Coach.Msg("user", "Wie war meine Nacht?"),
                Coach.Msg("assistant", "Du hast 7 h 24 min geschlafen, davon 80 min tief. Dein Ruhepuls lag bei 55, das ist dein üblicher Wert."),
                Coach.Msg("user", "Soll ich heute schwer trainieren?"),
                Coach.Msg("assistant", "Ja, **deine Erholung passt**. Beim Bankdrücken stehen 80 kg für 9 Wiederholungen an."),
            ),
        )
        settings.setCoachNotes("Trainiert drei Mal die Woche.\nTrinkt den Kaffee am liebsten vormittags.")
        for ((d, kg) in listOf(24 to 72.5, 17 to 75.0, 10 to 77.5, 3 to 80.0)) settings.importWorkout(done(d, kg))
        for (d in listOf(20, 13, 6)) settings.importWorkout(legs(d))
    }

    private fun done(days: Int, kg: Double) = Lifts.Workout(
        at(days), TODAY.minusDays(days.toLong()),
        listOf(
            Lifts.Exercise("Bankdrücken", listOf(set(Lifts.Kind.Warmup, 40.0, 12), set(kg = kg, reps = 9).copy(rir = 2), set(kg = kg, reps = 8).copy(rir = 1), set(Lifts.Kind.Failure, kg, 7))),
            Lifts.Exercise("Latzug breiter Griff am Kabelturm", listOf(set(kg = kg - 15, reps = 12), set(kg = kg - 15, reps = 10))),
            Lifts.Exercise("Seitheben", listOf(set(kg = 10.0, reps = 15), set(kg = 10.0, reps = 14))),
        ),
        at(days) + 4_200, "Schulter war gut",
    )

    private fun legs(days: Int) = Lifts.Workout(
        at(days), TODAY.minusDays(days.toLong()),
        listOf(
            Lifts.Exercise("Beinpresse", listOf(set(kg = 140.0, reps = 12), set(kg = 140.0, reps = 12))),
            Lifts.Exercise("Beinbeuger", listOf(set(kg = 45.0, reps = 10))),
        ),
        at(days) + 3_000,
    )

    private fun running() = Lifts.Workout(
        now - RUNNING_S, TODAY,
        listOf(
            Lifts.Exercise(
                "Bankdrücken",
                listOf(Lifts.Lift(Lifts.Kind.Warmup, 40.0, 12, now - 900), Lifts.Lift(Lifts.Kind.Normal, 80.0, 10, now - 600, rir = 2), Lifts.Lift(Lifts.Kind.Normal, 80.0, 9, now - 40)),
                Lifts.Plan(4, 8, 150),
            ),
            Lifts.Exercise("Latzug breiter Griff am Kabelturm", emptyList(), Lifts.Plan(3, 10, 90)),
            Lifts.Exercise("Seitheben", emptyList()),
        ),
    )

    private fun planned() = listOf(
        Lifts.Exercise("Bankdrücken", emptyList(), Lifts.Plan(4, 8, 150)), Lifts.Exercise("Seitheben", emptyList(), Lifts.Plan(3, 15, 60)),
    )

    private fun set(kind: Lifts.Kind = Lifts.Kind.Normal, kg: Double, reps: Int) = Lifts.Lift(kind, kg, reps)

    /** The epoch second [days] ago at [hour]:[minute]. */
    private fun at(days: Int, hour: Int = 17, minute: Int = 0) =
        TODAY.minusDays(days.toLong()).atTime(hour, minute).atZone(zone).toEpochSecond()

    /** A heart rate a minute: a slow wave of the day, up to now. */
    private fun beats(from: Long, to: Long) =
        (from until minOf(to, now) step 60).map { MedPlan.Beat(it, (72 + 14 * sin((it - from) / 9_000.0)).toInt(), 0) }

    /** The nights after the diary's days ([seed]): shorter and with a faster heart after alcohol. */
    private fun diaryNights() = (20 downTo 1).map { d ->
        val drank = d % 3 == 2 && d < 20
        val (asleep, rhr) = if (drank) 380 + d % 4 * 10 to 61f + d % 2 else 450 + d % 4 * 10 to 54f + d % 3
        Morning.Night(TODAY.minusDays(d - 1L), at(d, 23, 30), at(d - 1, 7, 30), asleep, rhr, 48f + d % 5)
    }

    /** Enough steps on every day but yesterday. */
    private fun steps(from: LocalDate, to: LocalDate) =
        generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.associateWith { if (it == TODAY.minusDays(1)) 3_200 else 9_400 }

    /** Sixty ordinary nights, the last two with a raised heart rate and a warmer skin. */
    private fun recovery(): RecoveryResult {
        val last = (TODAY.atStartOfDay(zone).toEpochSecond() / 86_400).toInt()
        val nights = (last - 59..last).map { i -> if (i > last - 2) night(i, hrv = 38f, rhr = 63f, temp = 34.6f) else night(i, rhr = 54f + i % 3) }
        return RecoveryResult(
            TODAY, Recovery.Readiness(71, emptyList(), 30, false, emptyList(), false),
            Recovery.ChargeDay(emptyList(), null, null, 0f, 0f, 0f, 0f, null, null, anchored = true), emptyList(),
            0f, null, 52f, 190f, true, Recovery.StressThreshold(60, null, 0), nights = nights,
            dailyLoads = (28 downTo 1).map { TODAY.minusDays(it.toLong()) to 40f + it % 5 },
        )
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 3, 18)
        const val TAG = "page"
        const val PHONE_H = 914
        const val TALL = 1_900
        const val STRENGTH = 52
        const val MAX_HR = 190
        const val RUNNING_S = 1_900L
        const val ROUNDS = 25
        const val FRAMES_MS = 80L
        const val REAL_MS = 20L
    }
}
