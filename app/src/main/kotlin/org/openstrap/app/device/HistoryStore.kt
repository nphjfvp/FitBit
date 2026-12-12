package org.openstrap.app.device

import org.openstrap.app.data.DayKey
import org.openstrap.app.data.Days
import org.openstrap.app.data.Workouts
import org.openstrap.app.data.db.ActivityExtendedMinute
import org.openstrap.app.data.db.ActivityMinute
import org.openstrap.app.data.db.BreathRate
import org.openstrap.app.data.db.DailyMaxHr
import org.openstrap.app.data.db.DeletedWorkout
import org.openstrap.app.data.db.DismissedWorkout
import org.openstrap.app.data.db.HealthDao
import org.openstrap.app.data.db.HeartRateSample
import org.openstrap.app.data.db.HrvSample
import org.openstrap.app.data.db.HrvSdnnSample
import org.openstrap.app.data.db.OsaEventRow
import org.openstrap.app.data.db.OsaResultRow
import org.openstrap.app.data.db.PaiSample
import org.openstrap.app.data.db.RawRecord
import org.openstrap.app.data.db.RecoveryHeartRateRow
import org.openstrap.app.data.db.RestingHeartRate
import org.openstrap.app.data.db.SkinTemperature
import org.openstrap.app.data.db.SleepSession
import org.openstrap.app.data.db.SleepSpo2Sample
import org.openstrap.app.data.db.SleepStage
import org.openstrap.app.data.db.Spo2Sample
import org.openstrap.app.data.db.SportEffectRow
import org.openstrap.app.data.db.Workout
import org.openstrap.app.data.db.WorkoutHeartRate
import org.openstrap.protocol.history.ActivitySample
import org.openstrap.protocol.history.DailyMaxHeartRate
import org.openstrap.protocol.history.HeartRateSentinel
import org.openstrap.protocol.history.HistoryDataType
import org.openstrap.protocol.history.HistoryRecord
import org.openstrap.protocol.history.HrvRmssd
import org.openstrap.protocol.history.HrvSdnn
import org.openstrap.protocol.history.OsaResult
import org.openstrap.protocol.history.PaiRecord
import org.openstrap.protocol.history.RecoveryHeartRate
import org.openstrap.protocol.history.RestHrRealtime
import org.openstrap.protocol.history.SecondHeartRate
import org.openstrap.protocol.history.SkinTemperatureSample
import org.openstrap.protocol.history.SleepBreathRate
import org.openstrap.protocol.history.SleepRespiratoryEvent
import org.openstrap.protocol.history.SleepResult
import org.openstrap.protocol.history.SleepSpO2Sample
import org.openstrap.protocol.history.SleepStageCodes
import org.openstrap.protocol.history.SleepStageType
import org.openstrap.protocol.history.SpO2OsaEvent
import org.openstrap.protocol.history.SpO2Reading
import org.openstrap.protocol.history.SpotHeartRate
import org.openstrap.protocol.history.SportEffect
import org.openstrap.protocol.history.TodayActivityExtended
import org.openstrap.protocol.history.WorkoutDetail
import org.openstrap.protocol.history.WorkoutSummary
import java.time.LocalDate
import java.time.ZoneId
import org.openstrap.app.data.db.StressSample as DbStress
import org.openstrap.protocol.history.RestingHeartRate as StrapRestingHr
import org.openstrap.protocol.history.StressSample as StrapStress

/**
 * Turns the records [HistorySync] fetched into rows and writes them. It holds no sync state: the caller runs
 * [store] inside the transaction it wants.
 */
internal class HistoryStore(
    private val dao: HealthDao,
    private val zone: ZoneId,
    private val log: (String) -> Unit,
) {
    /** The rows one [store] call collects from its records, written together once the loop is done. */
    private class Batch {
        val activity = mutableListOf<ActivityMinute>()
        val hr = mutableListOf<HeartRateSample>()
        val perSecond = mutableMapOf<Long, MutableList<Int>>()
        val spo2 = mutableListOf<Spo2Sample>()
        val stress = mutableListOf<DbStress>()
        val hrv = mutableListOf<HrvSample>()
        val resting = mutableListOf<RestingHeartRate>()
        val restingIfMissing = mutableListOf<RestingHeartRate>()
        val skin = mutableListOf<SkinTemperature>()
        val breath = mutableListOf<BreathRate>()
        val pai = mutableListOf<PaiSample>()
        val sdnn = mutableListOf<HrvSdnnSample>()
        val workouts = mutableListOf<Workout>()
        val effects = mutableListOf<SportEffectRow>()
        val sleepSpo2 = mutableListOf<SleepSpo2Sample>()
        val osaEvents = mutableListOf<OsaEventRow>()
        val osaResults = mutableListOf<OsaResultRow>()
        val maxHr = mutableMapOf<LocalDate, Int>()
        val recoveryHr = mutableListOf<RecoveryHeartRateRow>()
        val extended = mutableListOf<ActivityExtendedMinute>()
        val raw = mutableListOf<RawRecord>()
    }

    /**
     * The ends of the sport effects in [ends] that no workout owns. The strap sends an effect for a phone workout ended
     * under a minute, or one discarded, but no workout record, and the phone has already deleted that workout and
     * remembered its time ([DismissedWorkout]). Kept, the effect waits for a later strap workout with none of its own
     * to adopt it, which takes its end and recovery time. So an effect that ends inside a dismissed time, or up to
     * [EFFECT_GRACE] after it, goes, unless a strap workout or a phone workout runs to it.
     */
    internal suspend fun unownedEffects(ends: List<Long>, now: Long): Set<Long> {
        if (ends.isEmpty()) return emptySet()
        val dismissed = dao.dismissedWorkoutsAll()
        return ends.filter { inDismissedTime(it, dismissed) }.filterTo(HashSet()) { !ownedEffect(it, workoutsBefore(it, now)) }
    }

    /** The times of the strap and phone workouts that could own an effect ending at [end], each to its real end. */
    private suspend fun workoutsBefore(end: Long, now: Long): List<LongRange> {
        val from = end - Workouts.EFFECT_WINDOW_S
        val strap = dao.workoutsOnce(from, end).map { w ->
            w.start..Workouts.endOf(w, dao.workoutHeartRateOnce(w.start).lastOrNull()?.timestamp, null)
        }
        return strap + dao.appWorkoutsOnce(from, end).map { Workouts.phoneRange(it, now) }
    }

    internal suspend fun store(received: List<HistoryRecord>, partMinute: Long? = null) {
        val deleted = if (received.any { it is WorkoutSummary || it is WorkoutDetail || it is SportEffect || it is RecoveryHeartRate }) {
            dao.deletedWorkoutsAll()
        } else emptyList()
        val kept = withoutDeletedWorkouts(received, deleted)
        if (kept.size < received.size) log("history: skipped ${received.size - kept.size} records of workouts deleted in OpenStrap")
        val now = System.currentTimeMillis() / 1000
        val unowned = unownedEffects(kept.filterIsInstance<SportEffect>().map { it.timestamp }, now)
        if (unowned.isNotEmpty()) {
            log("history: skipped ${unowned.size} sport effects over no workout")
            dao.insertDeletedWorkouts(unowned.map { effectMarker(it, now) })
        }
        val records = if (unowned.isEmpty()) kept else kept.filter { it !is SportEffect || it.timestamp !in unowned }
        val b = Batch()
        for (r in records) when (r) {
            is ActivitySample -> collectActivity(r, b)
            is SecondHeartRate -> collectSecondHr(r, b)
            is SpotHeartRate -> collectSpotHr(r, b)
            is SpO2Reading -> collectSpo2(r, b)
            is StrapStress -> collectStress(r, b)
            is HrvRmssd -> collectHrv(r, b)
            is HrvSdnn -> collectHrvSdnn(r, b)
            is WorkoutSummary -> b.workouts += workoutRow(r)
            is WorkoutDetail -> replaceWorkoutDetail(r)
            is SportEffect -> collectSportEffect(r, b)
            is StrapRestingHr -> collectRestingHr(r, b)
            is RestHrRealtime -> collectRestHrRealtime(r, b)
            is SleepResult -> storeSleep(r)
            is SkinTemperatureSample -> collectSkin(r, b)
            is SleepBreathRate -> collectBreath(r, b)
            is PaiRecord -> collectPai(r, b)
            is SleepSpO2Sample -> collectSleepSpo2(r, b)
            is SpO2OsaEvent -> collectOsaEvent(r, b)
            is OsaResult -> collectOsaResult(r, b)
            is DailyMaxHeartRate -> collectDailyMaxHr(r, b)
            is RecoveryHeartRate -> collectRecoveryHr(r, b)
            is TodayActivityExtended -> collectActivityExtended(r, b)
            is SleepRespiratoryEvent -> b.raw += RawRecord(HistoryDataType.SLEEP_RESPIRATORY_RATE_EVENT.code, r.timestamp, r.raw)
            is org.openstrap.protocol.history.RawHistoryRecord -> b.raw += RawRecord(r.code, r.timestamp, r.raw)
            else -> Unit
        }
        write(b, partMinute)
    }

    private fun collectActivity(r: ActivitySample, b: Batch) {
        if (!r.isBlank) b.activity += ActivityMinute(r.timestamp, r.steps, r.intensity, r.mode, r.heartRate)
    }

    // Per-second HR is averaged per minute to keep the database small.
    private fun collectSecondHr(r: SecondHeartRate, b: Batch) {
        r.heartRate?.let { b.perSecond.getOrPut(r.timestamp / 60 * 60) { mutableListOf() } += it }
    }

    private fun collectSpotHr(r: SpotHeartRate, b: Batch) {
        r.heartRate?.let { b.hr += HeartRateSample(r.timestamp, it) }
    }

    private fun collectSpo2(r: SpO2Reading, b: Batch) {
        if (r.isPlausible) b.spo2 += Spo2Sample(r.timestamp, r.spo2)
    }

    private fun collectStress(r: StrapStress, b: Batch) {
        if (!r.isLikelyGap) b.stress += DbStress(r.timestamp, r.stress)
    }

    private fun collectHrv(r: HrvRmssd, b: Batch) {
        if (r.rmssd > 0) b.hrv += HrvSample(r.timestamp, r.rmssd)
    }

    private fun collectHrvSdnn(r: HrvSdnn, b: Batch) {
        if (r.sdnnMs in 1.0..400.0) b.sdnn += HrvSdnnSample(r.timestamp, r.sdnnMs.toFloat())
    }

    private suspend fun replaceWorkoutDetail(r: WorkoutDetail) {
        // One sample per second; the strap re-sends a workout whole, so replace it.
        val samples = r.heartRate.associate { (ms, bpm) -> ms / 1000 to bpm }
            .map { (t, bpm) -> WorkoutHeartRate(r.timestamp, t, bpm) }
        dao.replaceWorkoutDetail(r.timestamp, samples)
    }

    private fun collectSportEffect(r: SportEffect, b: Batch) {
        b.effects += SportEffectRow(
            r.timestamp, r.recoveryTimeMinutes, r.vo2max, r.epoc, r.trainingLoadWeekly, r.trainingLoadMonthly,
            r.optimalLoadMin, r.optimalLoadMax, r.maximalHeartRate,
        )
    }

    private fun collectRestingHr(r: StrapRestingHr, b: Batch) {
        if (r.heartRate in 30..120) b.resting += RestingHeartRate(dayOf(r.timestamp), r.heartRate)
    }

    // A realtime value (86) must not replace the strap's daily resting HR (58) for the same day.
    private fun collectRestHrRealtime(r: RestHrRealtime, b: Batch) {
        if (r.realtimeRestHr in 30..120) b.restingIfMissing += RestingHeartRate(dayOf(r.timestamp), r.realtimeRestHr)
    }

    private fun collectSkin(r: SkinTemperatureSample, b: Batch) {
        r.skinCelsius?.let { b.skin += SkinTemperature(r.timestamp, it) }
    }

    private fun collectBreath(r: SleepBreathRate, b: Batch) {
        if (r.breathRate in 4..40) b.breath += BreathRate(r.timestamp, r.breathRate)
    }

    private fun collectPai(r: PaiRecord, b: Batch) {
        b.pai += PaiSample(r.timestamp, r.dailyPai, r.totalPai, r.restHr, r.maxHr, r.nextActivityScores?.getOrNull(1))
        // The strap's resting-HR profile; used only for days without a real resting value.
        if (r.restHr in 30..120) b.restingIfMissing += RestingHeartRate(dayOf(r.timestamp), r.restHr)
    }

    // Every record as sent, extras and all, so they can be decoded later ([SleepSpo2Sample]).
    private fun collectSleepSpo2(r: SleepSpO2Sample, b: Batch) {
        b.sleepSpo2 += SleepSpo2Sample(
            r.timestamp, r.spo2, r.time, r.v2?.high, r.v2?.low, r.v2?.signalQuality, r.v2?.extend,
        )
    }

    private fun collectOsaEvent(r: SpO2OsaEvent, b: Batch) {
        b.osaEvents += OsaEventRow(
            r.timestamp, r.spo2Decrease, r.spo2?.map { it.toByte() }?.toByteArray(), r.heartRate?.map { it.toByte() }?.toByteArray(),
        )
    }

    private fun collectOsaResult(r: OsaResult, b: Batch) {
        b.osaResults += OsaResultRow(r.timestamp, r.odiValidTime, r.odiRefined, r.odiScore, r.odiDispCode, r.odNumRefined, r.version)
    }

    // The strap updates the day's value as it rises; keep the highest seen.
    private fun collectDailyMaxHr(r: DailyMaxHeartRate, b: Batch) {
        HeartRateSentinel.valid(r.maxHeartRate)?.let { bpm ->
            b.maxHr.merge(dayOf(r.timestamp), bpm, ::maxOf)
        }
    }

    private fun collectRecoveryHr(r: RecoveryHeartRate, b: Batch) {
        if (r.samples.isNotEmpty()) b.recoveryHr += RecoveryHeartRateRow(r.trackId, r.samples.map { it.toByte() }.toByteArray())
    }

    // A record of 0xFF bytes is buffer padding, not a minute (keepable drops it already).
    private fun collectActivityExtended(r: TodayActivityExtended, b: Batch) {
        if (!HistorySync.isBlank(r)) b.extended += ActivityExtendedMinute(
            r.timestamp, r.floorCount, r.runDuration, r.fatBurnDuration, r.standDuration, r.walkDuration, r.sitDuration,
            r.steps, r.calories, r.distanceCm,
        )
    }

    /** Writes the collected rows, one insert per kind, in a fixed order. */
    private suspend fun write(b: Batch, partMinute: Long?) {
        val partial = mutableListOf<HeartRateSample>()
        b.perSecond.forEach { (minute, values) ->
            val sample = HeartRateSample(minute, values.average().toInt())
            if (minute == partMinute) partial += sample else b.hr += sample
        }
        if (b.activity.isNotEmpty()) dao.insertActivity(b.activity)
        if (b.hr.isNotEmpty()) dao.insertHeartRate(b.hr)
        if (partial.isNotEmpty()) dao.insertHeartRateIfMissing(partial)
        if (b.spo2.isNotEmpty()) dao.insertSpo2(b.spo2)
        if (b.stress.isNotEmpty()) dao.insertStress(b.stress)
        if (b.hrv.isNotEmpty()) dao.insertHrv(b.hrv)
        if (b.resting.isNotEmpty()) dao.insertRestingHr(b.resting)
        if (b.restingIfMissing.isNotEmpty()) dao.insertRestingHrIfMissing(b.restingIfMissing)
        if (b.skin.isNotEmpty()) dao.insertSkinTemperature(b.skin)
        if (b.breath.isNotEmpty()) dao.insertBreathRate(b.breath)
        if (b.pai.isNotEmpty()) dao.insertPai(b.pai)
        if (b.sdnn.isNotEmpty()) dao.insertHrvSdnn(b.sdnn)
        if (b.workouts.isNotEmpty()) dao.insertWorkouts(b.workouts)
        if (b.effects.isNotEmpty()) dao.insertSportEffects(b.effects)
        if (b.sleepSpo2.isNotEmpty()) dao.insertSleepSpo2(b.sleepSpo2)
        if (b.osaEvents.isNotEmpty()) dao.insertOsaEvents(b.osaEvents)
        if (b.osaResults.isNotEmpty()) dao.insertOsaResults(b.osaResults)
        if (b.maxHr.isNotEmpty()) dao.insertDailyMaxHr(b.maxHr.map { (day, bpm) -> DailyMaxHr(day, bpm) })
        if (b.recoveryHr.isNotEmpty()) dao.insertRecoveryHeartRate(b.recoveryHr)
        if (b.extended.isNotEmpty()) dao.insertActivityExtended(b.extended)
        if (b.raw.isNotEmpty()) dao.insertRawRecords(b.raw)
    }

    /**
     * Stores a day's sleep result (02 §3.3): the main sleep with the strap's own score and totals, and each
     * nap. The strap re-sends a day as it updates it, so the day's earlier version is replaced.
     */
    private suspend fun storeSleep(r: SleepResult) {
        // The strap's day for the result (02 §3.3), stored as its date ([DayKey]). Its times stay moments from r.day.
        val day = Days.date(r.day(zone), zone)
        var mainWindow: Pair<Long, Long>? = null
        // Every stage the count covers is real; Zepp shows one with an unknown code as light sleep (04 §3.5).
        val main = r.mainStages.filter { it.stop >= it.start }
        main.filter { it.rawType !in SleepStageCodes.VALID }.takeIf { it.isNotEmpty() }
            ?.let { log("history: ${it.size} sleep stages with unknown codes ${it.map { s -> s.rawType }.toSet()}, counted as light") }
        if (main.isNotEmpty()) {
            val start = r.resolveTime(main.first().start, zone)
            val end = r.resolveTime(r.mainSleepEndFixed.takeIf { it > main.first().start } ?: main.last().stop + 1, zone)
            if (end <= start || end - start > 20 * 3600) {
                log("history: implausible sleep window $start..$end, skipped")
            } else {
                mainWindow = start to end
                val session = SleepSession(
                    start, end, DayKey.of(day), nap = false,
                    score = r.sleepScore.takeIf { it in 1..100 },
                    averageHeartRate = HeartRateSentinel.valid(r.averageHeartRate),
                    deepMinutes = r.deepSleepLength, lightMinutes = r.lightSleepLength,
                    remMinutes = r.remSleepLength.takeIf { r.isRemSupported }, awakeMinutes = r.wakeLength,
                    wakeCount = r.wakeCount,
                )
                dao.replaceSleepDay(day, nap = false, listOf(session), main.map { stage(it, start, r) })
            }
        }
        // The newest copy of a day replaces its naps, including when it has none: the strap can report a stretch
        // of broken night sleep as a nap and later fold it into the main sleep. The empty record the strap writes
        // at midnight doesn't claim nap support, so it leaves them alone.
        if (!r.isShortSleepSupported) return
        val stages = r.shortStages.map { stage(it, 0, r) }.filter { it.end > it.start }.sortedBy { it.start }
        val naps = mutableListOf<SleepSession>()
        val napStages = mutableListOf<SleepStage>()
        for ((start, end) in napWindows(r, stages)) {
            if (mainWindow != null && start < mainWindow.second && end > mainWindow.first) continue
            naps += SleepSession(start, end, DayKey.of(day), nap = true)
            napStages += stages.filter { it.start >= start && it.end <= end }.map { it.copy(sessionStart = start) }
        }
        dao.replaceSleepDay(day, nap = true, naps, napStages)
    }

    /** One window per nap: the strap's nap list when it gives one, otherwise runs of back-to-back nap stages. */
    private fun napWindows(r: SleepResult, stages: List<SleepStage>): List<Pair<Long, Long>> {
        val listed = r.shortSleeps.map { r.resolveTime(it.start, zone) to r.resolveTime(it.stop + 1, zone) }.filter { it.second > it.first }
        if (listed.isNotEmpty()) return listed
        val runs = mutableListOf<Pair<Long, Long>>()
        for (s in stages) {
            val last = runs.lastOrNull()
            if (last != null && s.start <= last.second) runs[runs.size - 1] = last.first to maxOf(last.second, s.end)
            else runs += s.start to s.end
        }
        return runs
    }

    /** A stage's stop is the last minute it covers (the next stage starts at stop + 1), so the end is a minute later. */
    private fun stage(s: org.openstrap.protocol.history.SleepStage, sessionStart: Long, r: SleepResult) = SleepStage(
        start = r.resolveTime(s.start, zone),
        end = r.resolveTime(s.stop + 1, zone),
        sessionStart = sessionStart,
        stage = when (s.type) {
            SleepStageType.AWAKE -> SleepStage.AWAKE
            SleepStageType.DEEP -> SleepStage.DEEP
            SleepStageType.REM -> SleepStage.REM
            SleepStageType.LIGHT, SleepStageType.UNKNOWN -> SleepStage.LIGHT
        },
    )

    /** The day a record's moment falls on in the phone's zone, the day its row is stored under. */
    private fun dayOf(epoch: Long) = DayKey.dayOf(epoch, zone)
}

/**
 * [records] less those of strap workouts deleted in OpenStrap ([deleted]), which the strap keeps and re-sends: the
 * summary, HR stream and recovery HR by the workout's start (all keyed by its trackId), and the sport effect deleted
 * with it by its end.
 */
internal fun withoutDeletedWorkouts(records: List<HistoryRecord>, deleted: Collection<DeletedWorkout>): List<HistoryRecord> {
    if (deleted.isEmpty()) return records
    val starts = deleted.mapTo(HashSet()) { it.start }
    val effectEnds = deleted.mapNotNullTo(HashSet()) { it.effectEnd }
    return records.filter { r ->
        when (r) {
            is WorkoutSummary, is WorkoutDetail, is RecoveryHeartRate -> r.timestamp !in starts
            is SportEffect -> r.timestamp !in effectEnds
            else -> true
        }
    }
}

/** How long after a dismissed time the strap's effect for it may end: it writes the effect as the session closes. */
internal const val EFFECT_GRACE = 120L

/** Whether a sport effect ending at [end] falls inside one of the [dismissed] times, or up to [EFFECT_GRACE] after it. */
internal fun inDismissedTime(end: Long, dismissed: Collection<DismissedWorkout>): Boolean =
    dismissed.any { end >= it.start && end <= it.end + EFFECT_GRACE }

/** Whether one of the [workouts] (start to real end) runs to a sport effect ending at [end], so it owns it. */
internal fun ownedEffect(end: Long, workouts: Collection<LongRange>): Boolean =
    workouts.any { end > it.first && end <= it.last + EFFECT_GRACE }

/**
 * The deleted marker for a sport effect no workout owns, so a re-send is skipped ([withoutDeletedWorkouts]) and a
 * restore leaves it out. It has no workout, so its effect's end stands for the start: no strap workout starts the
 * second an effect ends.
 */
internal fun effectMarker(end: Long, now: Long) = DeletedWorkout(end, end, now)

/** A strap workout summary (type 5) as stored. The subtype is kept so auto-detected workouts can be told apart (codemap 05 §8). */
internal fun workoutRow(r: WorkoutSummary): Workout = Workout(
    r.trackId, r.trackId + (r.exerciseTime ?: r.totalTime ?: 0), r.sportType, r.exerciseTime ?: r.totalTime,
    r.calories, r.averageHeartRate, r.maxHeartRate, r.minHeartRate, r.aerobicTrainingEffect,
    r.anaerobicTrainingEffect, r.trainingLoad, r.vo2max, r.steps, subtype = r.subtype,
)
