package org.openstrap.app

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openstrap.app.ble.BleScanner
import org.openstrap.app.data.HealthRepository
import org.openstrap.app.data.db.OpenStrapDatabase
import org.openstrap.app.data.settings.SettingsStore
import org.openstrap.app.device.BlePermissions
import org.openstrap.app.device.CompanionLink
import org.openstrap.app.device.PhoneAlerts
import org.openstrap.app.device.StrapController
import org.openstrap.app.device.StrapManager
import org.openstrap.app.export.CsvExporter
import org.openstrap.app.health.HealthConnectExporter
import org.openstrap.app.i18n.ResourceStrings
import org.openstrap.app.i18n.Strings

/** Hand-wired dependencies; small enough not to need a DI framework. */
class AppContainer(val app: Application) {
    /** The app's text, first so it is there before anything below writes a notification or a widget. */
    val strings: Strings = ResourceStrings(app).also { Strings.install(it) }

    /**
     * The one scope for work that lives as long as the app. With a [SupervisorJob], an exception nobody caught goes to
     * the thread's default handler, which kills the process, so this handler logs it instead (audit C3). Classes get it
     * passed in rather than building their own.
     */
    // This is where the dispatcher is injected from, so there is nothing to inject it into.
    @Suppress("InjectDispatcher")
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("unstrap", "app scope: uncaught $e", e) },
    )
    val database = OpenStrapDatabase.create(app)
    val settings = SettingsStore(app)
    val haloSettings = org.openstrap.app.halo.HaloSettings(app)

    init {
        // The profile sets the distance system as it is read. Reading it once here puts that in place before the first
        // widget or notification is written, which would otherwise be in kilometres for a moment on an imperial phone.
        // A small file, but this is the main thread at start, so the wait is capped: past it the collector below catches up.
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(PROFILE_WAIT_MS) { settings.profile.first() } }
        // Keeps the distance system on the profile's choice for the app's life, whether or not a screen is reading it.
        appScope.launch { settings.profile.collect { } }
    }
    val health = HealthRepository(database.healthDao())
    /** The max heart rate every zone goes by: `maxHeartRates.current` to follow it, `maxHeartRates.now()` to read it once. */
    val maxHeartRates = org.openstrap.app.data.MaxHeartRates(database.healthDao(), settings.profile)
    val rewards = org.openstrap.app.data.RewardsKeeper(database.healthDao(), settings, maxHeartRates)
    val scanner = BleScanner(app)
    val csv = CsvExporter(database.healthDao())
    val healthConnect = HealthConnectExporter(app, database.healthDao())
    val strap: StrapController = StrapManager(app, settings, database.healthDao(), scope = appScope)
    val companion = CompanionLink(app, settings)
    val phoneAlerts = PhoneAlerts(app, settings, strap)
    val autoHealthConnect = org.openstrap.app.health.HealthConnectAutoSync(app, settings, healthConnect, strap, scope = appScope)
    val workout = org.openstrap.app.device.WorkoutSession(
        app, database.healthDao(), settings, strap, maxHeartRates, callRinging = { phoneAlerts.callRinging }, onSaved = autoHealthConnect::workoutSaved,
        onRemoved = autoHealthConnect::workoutDiscarded,
        scope = appScope,
    )
    /** Saved and the Keep recording notice, from the session's state, on the app scope (audit S10). */
    val workoutNotifier = org.openstrap.app.device.WorkoutNotifier(
        app, workout.state, { database.healthDao().appWorkoutOnce(it) }, appScope,
    )
    val updater = org.openstrap.app.update.AppUpdater(
        app, settings, recording = { workout.state.value is org.openstrap.app.device.WorkoutState.Recording }, scope = appScope,
    )
    /** A GPS workout's route along the roads, for the route card; the road tiles it reads are kept in the cache dir. */
    val routeSnapper = org.openstrap.app.maps.RouteSnapper(
        org.openstrap.app.maps.RoadTiles(java.io.File(app.cacheDir, "road-tiles"), "unstrap/${BuildConfig.VERSION_NAME}"),
    )
    /** Save a copy, Restore and automatic backup's zip. What a restore couldn't do goes to Diagnostics. */
    val backups: org.openstrap.app.data.BackupRepository =
        org.openstrap.app.export.CsvBackups(
            app, database, settings, csv, log = { (strap as? StrapManager)?.log(it) },
            halo = org.openstrap.app.export.CsvBackups.Halo(haloSettings::backup, haloSettings::restore),
        )
    /**
     * Today's steps with the strap's live counter on top: one anchor, so Today and the widgets count alike (audit A5).
     * It follows the strap's readings to know the day each came on.
     */
    val liveSteps = org.openstrap.app.data.LiveSteps().also { it.follow(strap.todaySteps, appScope) }
    /** Each day as Today and the tabs show it, read and resolved. */
    val days: org.openstrap.app.data.DayRepository = org.openstrap.app.data.RoomDayRepository(health, liveSteps, strap.todaySteps)
    val moves = org.openstrap.app.halo.PhoneMoves(app, haloSettings, strap, appScope)
    /** The workouts, analysed, for the lists, pages and summaries. */
    val workouts: org.openstrap.app.data.WorkoutRepository =
        org.openstrap.app.data.RoomWorkoutRepository(
            database.healthDao(), settings.profile, maxHeartRates, settings.heartZones, haloSettings.workoutThreshold,
            haloSettings.gymVisits.map { org.openstrap.app.halo.GymVisits.capped(it, System.currentTimeMillis() / 1000) }, moves::since,
        )

    init {
        // The Recovery cache follows the data from here on.
        health.start(appScope, HealthRepository.recoveryInputs(database))
    }
    /** What the home screen widgets show, read fresh each time. The strap's notification reads the Moment from it too. */
    val widgetSnapshot = org.openstrap.app.widget.WidgetSnapshot(
        health, database.healthDao(), settings, liveSteps,
        syncing = { strap.sync.value is org.openstrap.app.device.SyncState.Running },
        todaySteps = { strap.todaySteps.value },
        workoutState = { workout.state.value },
        location = { org.openstrap.app.device.locationAvailable(app) },
        placed = { org.openstrap.app.widget.placedWidgets(app) },
        bluetoothOff = { strap.connection.value == org.openstrap.app.device.ConnectionState.BluetoothOff },
        liveHeartRate = {
            strap.liveHeartRate.value.takeIf { strap.connection.value is org.openstrap.app.device.ConnectionState.Connected }
        },
        liveWorkout = {
            org.openstrap.app.widget.LiveWorkoutFigures(workout.kcal.value?.active, workout.stats.value?.average, workout.stats.value?.max)
        },
    )

    /** The moment as the Moment widget reads it, for the strap's notification: its name, lead and Today's sentence. */
    val strapMoment: suspend () -> org.openstrap.app.device.StrapMoment? = {
        val now = java.time.Instant.now()
        val zone = java.time.ZoneId.systemDefault()
        widgetSnapshot.gather(setOf(org.openstrap.app.data.WidgetKind.Moment), now, zone).momentWidget?.getOrThrow()
            ?.let { org.openstrap.app.widget.MomentWidgetModel.from(it, now, zone) }
            ?.let { org.openstrap.app.device.StrapMoment(it.name, it.lead, it.sentences.firstOrNull()) }
    }

    val halo = org.openstrap.app.halo.HaloScheduler(app, haloSettings, strap, database.healthDao(), workout, appScope)
    val gym = org.openstrap.app.halo.GymTracker(app, haloSettings, strap, database.healthDao(), workout, maxHeartRates, appScope)
    val everyday = org.openstrap.app.halo.EverydayWalks(strap, workouts, workout, appScope)
    val morning = org.openstrap.app.halo.MorningAdvice(
        app, haloSettings, strap,
        recovery = { day -> org.openstrap.app.data.RecoveryEngine(database.healthDao()).compute(day, settings.profile.first()) },
        steps = { from, to -> health.dailySteps(from, to).first() }, scope = appScope,
    )
    val mandarin = org.openstrap.app.halo.MandarinCoach(
        app, haloSettings, strap, places = gym, usualBed = health::usualBedtime,
        page = org.openstrap.app.ui.device.PageRowKeys.MANDARIN, scope = appScope,
    )
    val phoneRinger = org.openstrap.app.halo.PhoneRinger(app, haloSettings, strap, appScope)

    /** The home screen widgets' refreshes. Built last: it watches the strap, the workout and settings. */
    val widgets = org.openstrap.app.widget.WidgetUpdater(app, appScope, settings, strap, workout, health.sleepEdits(), widgetSnapshot)
}

class OpenStrapApp : Application(), androidx.work.Configuration.Provider {
    lateinit var container: AppContainer
        private set

    /** WorkManager as Glance's widget sessions need it: rendering on their own thread ([WidgetWork]). */
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().setWorkerFactory(org.openstrap.app.widget.WidgetWork).build()

    override fun onCreate() {
        super.onCreate()
        // The phone's 12 or 24 hour clock, before anything writes a time, and from then on as it changes.
        PhoneClock.follow(this)
        container = AppContainer(this)
        container.companion.refresh()
        // A workout still recording when the process died carries on (the service restarts it too).
        container.workout.restore()
        container.workoutNotifier.start()
        // Android restarts the process on its own (companion presence, a reboot): reconnect without the screen.
        // A no-op when nothing is paired, a connection is already up, or the user tapped Disconnect.
        if (BlePermissions.granted(this)) container.strap.backgroundConnect()
        // The widgets watch what they show from now on, turn the day over at midnight (alarms don't survive a reboot or
        // an update, so it's set on each start) and, on Android 15 and later, give the picker their previews (spec 6.4).
        container.widgets.start()
        // The daily check for a new OpenStrap, unless it was turned off on the Updates page.
        container.updater.start()
        // Looks for the first morning of the week, for the weekly recap (workouts spec 3.4).
        org.openstrap.app.device.WeeklyRecap.schedule(this)
        // Halo's smart alarm and time buzz: their alarms are gone after a reboot or an update, so they're set on each start.
        container.halo.start()
        container.gym.start()
        container.moves.start()
        container.everyday.start()
        container.morning.start()
        container.mandarin.start()
        container.phoneRinger.start()
        org.openstrap.app.widget.HaloWidget.follow(this, container.appScope)
    }
}

/** How long the start waits for the profile's distance system before going on without it. */
private const val PROFILE_WAIT_MS = 300L
