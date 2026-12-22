package org.openstrap.app.ui.root

import android.icu.text.Transliterator
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.flow.first
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.StateFlow
import org.openstrap.app.AppContainer
import org.openstrap.app.R
import org.openstrap.app.i18n.Strings
import org.openstrap.app.data.RecoveryEngine
import org.openstrap.app.data.SampleData
import org.openstrap.app.data.SleepSource
import org.openstrap.app.data.Today
import org.openstrap.app.data.WorkoutAnalysis
import org.openstrap.app.export.AutoBackup
import org.openstrap.app.ui.alarms.AlarmsViewModel
import org.openstrap.app.halo.CoachAgent
import org.openstrap.app.halo.CoachContext
import org.openstrap.app.halo.GymRecording
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.halo.MorningAdvice
import org.openstrap.app.halo.nightsOf
import org.openstrap.app.ui.halo.CoachViewModel
import org.openstrap.app.ui.halo.BloodViewModel
import org.openstrap.app.ui.halo.BreathViewModel
import org.openstrap.app.ui.halo.CurvesViewModel
import org.openstrap.app.ui.halo.LiftsData
import org.openstrap.app.ui.halo.LiftsStrap
import org.openstrap.app.ui.halo.LiftsViewModel
import org.openstrap.app.ui.halo.HaloViewModel
import org.openstrap.app.ui.halo.MedData
import org.openstrap.app.ui.halo.DiaryData
import org.openstrap.app.ui.halo.DiaryViewModel
import org.openstrap.app.ui.halo.MandarinViewModel
import org.openstrap.app.ui.halo.MedViewModel
import org.openstrap.app.ui.halo.PracticeViewModel
import org.openstrap.app.ui.alarms.PhoneAlertsViewModel
import org.openstrap.app.ui.dashboard.DayViewModel
import org.openstrap.app.ui.device.DeviceViewModel
import org.openstrap.app.ui.firmware.FirmwareViewModel
import org.openstrap.app.ui.workout.WorkoutsViewModel

/**
 * How each of the app's view models is made from the container, in one place, so the app root and the pages that
 * share a view model with it can't build it two ways.
 */
@Suppress("TooManyFunctions") // A factory a page, by design.
internal object ViewModelFactories {
    /** The day shown, which moves on to the new day as soon as the phone's date, time or time zone changes. */
    fun day(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            DayViewModel(
                c.days, c.settings.profile, c.autoHealthConnect::sleepEdited, dateChanges = Today.changes(c.app),
                saved = createSavedStateHandle(),
            )
        }
    }

    fun workouts(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { WorkoutsViewModel(c.workouts, dateChanges = Today.changes(c.app)) }
    }

    /** [workouts] is the workouts view model's list: both live as long as the activity, so the list is worked out once. */
    fun root(c: AppContainer, workouts: StateFlow<List<WorkoutAnalysis>>): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            AppRootViewModel(
                c.settings, c.health, c.database.healthDao(), c.strap, c.workout, c.rewards, c.healthConnect, c.updater, workouts,
            )
        }
    }

    fun device(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            DeviceViewModel(
                c.settings, c.strap, c.companion, c.scanner::scan, c.backups,
                AutoBackup(c.app, c.settings, c.workout.restored, c.workout.state, c.backups),
                c.healthConnect, c.autoHealthConnect,
                { SampleData.load(c.database.healthDao()) },
            )
        }
    }

    fun firmware(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { FirmwareViewModel(c.strap, c.settings, c.app.cacheDir) { c.app.contentResolver.openInputStream(it) } }
    }

    fun phoneAlerts(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { PhoneAlertsViewModel(c.phoneAlerts, c.settings) }
    }

    fun alarms(c: AppContainer): ViewModelProvider.Factory = viewModelFactory { initializer { AlarmsViewModel(c.strap) } }
    fun halo(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            HaloViewModel(c.haloSettings, c.halo, c.gym, loadRecovery = {
                val today = Today.on(java.time.Clock.systemDefaultZone())
                RecoveryEngine(c.database.healthDao()).compute(today, c.settings.profile.first())
            }, loadTips = { c.morning.tips(it) })
        }
    }

    fun coach(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            CoachViewModel(
                c.haloSettings, CoachAgent(c.haloSettings, tools(c)), context = {
                    CoachContext.load(c.haloSettings, {
                        val today = Today.on(java.time.Clock.systemDefaultZone())
                        RecoveryEngine(c.database.healthDao()).compute(today, c.settings.profile.first())
                    })
                },
                system = { Strings.app.format(R.string.halo_coach_system, it) },
            )
        }
    }

    fun blood(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { BloodViewModel(c.haloSettings, CoachAgent(c.haloSettings, tools(c)), Strings.app.get(R.string.halo_blood_prompt)) }
    }

    fun lifts(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            val dao = c.database.healthDao()
            val recording = GymRecording(c.workout)
            val strap = LiftsStrap(
                data = {
                    val today = Today.on(java.time.Clock.systemDefaultZone())
                    val r = RecoveryEngine(dao).compute(today, c.settings.profile.first())
                    LiftsData(CoachContext.slept(r, java.time.ZoneId.systemDefault()), r.readiness.score)
                },
                beats = { from, to -> dao.activityOnce(from, to).mapNotNull { m -> m.heartRate?.takeIf { it > 0 } } },
                rest = { if (it > 0) c.halo.startRest(it) else c.halo.stopRest() },
                // Without a strap there is nothing to record.
                record = { if (c.settings.pairedDevice.first() != null) recording.start(it) },
                stop = recording::stop,
            )
            LiftsViewModel(c.haloSettings, CoachAgent(c.haloSettings, tools(c)), Strings.app.get(R.string.halo_lifts_prompt), strap)
        }
    }

    fun curves(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            CurvesViewModel(c.haloSettings, load = { from, to ->
                c.database.healthDao().activityOnce(from, to)
                    .mapNotNull { m -> m.heartRate?.takeIf { it > 0 }?.let { MedPlan.Beat(m.timestamp, it, m.steps) } }
            })
        }
    }

    private fun tools(c: AppContainer) = c.app.resources.openRawResource(R.raw.coach_tools).bufferedReader().use { it.readText() }

    fun mandarin(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { MandarinViewModel(c.haloSettings, c.mandarin) }
    }

    fun practice(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            val pinyin = Transliterator.getInstance("Han-Latin")
            PracticeViewModel(c.haloSettings, c.mandarin, sound = pinyin::transliterate)
        }
    }

    fun breath(c: AppContainer): ViewModelProvider.Factory =
        viewModelFactory { initializer { BreathViewModel(c.haloSettings, c.strap::buzz, c.strap.heartRateReadings) } }

    fun diary(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            DiaryViewModel(c.haloSettings, load = {
                val zone = java.time.ZoneId.systemDefault()
                val today = Today.on(java.time.Clock.system(zone))
                val dao = c.database.healthDao()
                val r = RecoveryEngine(dao).compute(today, c.settings.profile.first())
                val nights = nightsOf(r, zone)
                val from = nights.firstOrNull()?.date ?: today
                DiaryData(
                    nights, c.health.dailySteps(from, today).first(), r.activity?.stepGoal ?: MorningAdvice.STEP_GOAL,
                    dao.appWorkoutsAll().filter { it.end != null }
                        .map { java.time.Instant.ofEpochSecond(it.start).atZone(zone).toLocalDate() }.filter { it >= from }.toSet(),
                )
            })
        }
    }

    fun med(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer { MedViewModel(c.haloSettings, load = { from, to -> medData(c, from, to) }) }
    }

    /** The planner's history: heart rate minutes, the sleeps and each evening's main sleep start, the usual bedtime. */
    private suspend fun medData(c: AppContainer, from: Long, to: Long): MedData {
        val dao = c.database.healthDao()
        val zone = java.time.ZoneId.systemDefault()
        val sleeps = SleepSource(dao).sessionsOnce(from, to)
        val starts = RecoveryEngine.mainsByMorning(sleeps, zone).entries.associate { (morning, s) ->
            java.time.Instant.ofEpochSecond(morning).atZone(zone).toLocalDate().minusDays(1) to s.start
        }
        return MedData(
            beats = dao.activityOnce(from, to).mapNotNull { m -> m.heartRate?.let { MedPlan.Beat(m.timestamp, it, m.steps) } },
            asleep = sleeps.map { it.start..it.end },
            sleepStarts = starts,
            usualBed = RecoveryEngine(dao).usualBedtime(Today.on(java.time.Clock.systemDefaultZone()), zone),
        )
    }
}
