package org.openstrap.app.halo

import org.openstrap.app.data.db.ActivityMinute
import org.openstrap.app.data.db.SleepStage
import org.openstrap.protocol.services.Alarm
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The smart alarm. [Mode.Clock] wakes in the [windowMinutes] before [hour]:[minute]; [Mode.SleepLength] wakes in the
 * [windowMinutes] after falling asleep plus [sleepMinutes]. With [latestOn], never after [latestHour]:[latestMinute].
 * [days] is the strap's bitmask of wake days, Monday = 0x01.
 */
data class SmartAlarmConfig(
    val enabled: Boolean = false,
    val mode: Mode = Mode.Clock,
    val hour: Int = 7,
    val minute: Int = 0,
    val sleepMinutes: Int = 480,
    val windowMinutes: Int = 30,
    val days: Int = Alarm.EVERY_DAY,
    val latestOn: Boolean = false,
    val latestHour: Int = 8,
    val latestMinute: Int = 0,
) {
    enum class Mode { Clock, SleepLength }
}

/** The user's own median heart rate in deep and in light sleep, from the strap's staging of past nights. */
data class Baseline(val deepHr: Int, val lightHr: Int)

/** When to wake: the window, when sleep began, and whether the last minutes look like light sleep. Pure Kotlin. */
object SmartWake {
    /** Activity kinds the strap writes while asleep (02 §3.1): REM, NREM, dream, user sleep. */
    private val SLEEP_KINDS = setOf(4, 5, 8, 9)

    /** Kinds that aren't deep sleep however still: silent, walking, running, REM, on-bed. */
    private val NOT_DEEP_KINDS = setOf(0, 1, 2, 4, 7)

    private const val ONSET_MINUTES = 15
    private const val MIN_NIGHTS = 3
    private const val MINUTE = 60L

    /** Minutes in a row that must all look light before waking, so one restless minute in deep sleep doesn't. */
    private const val WAKE_MINUTES = 5

    /** Seconds the strap needs to take a new alarm before its minute starts. */
    private const val RING_LEAD_S = 10L

    /**
     * When the strap's own alarm should ring to wake now ([now] in epoch seconds): the start of the next minute, or the one
     * after when the next is too close to write the alarm in time. Its own alarm, as it stops when its front is tapped.
     */
    fun ringAt(now: Long): Long = ((now + RING_LEAD_S) / MINUTE + 1) * MINUTE

    /** Whether the strap wrote [m] as a sleeping minute. */
    fun asleep(m: ActivityMinute): Boolean = m.kind in SLEEP_KINDS

    /** The first minute of the first run of [ONSET_MINUTES] back-to-back sleep minutes, epoch seconds. */
    fun sleepOnset(minutes: List<ActivityMinute>): Long? {
        var runStart: Long? = null
        var runLength = 0
        var previous: Long? = null
        for (m in minutes.sortedBy { it.timestamp }) {
            val follows = previous != null && m.timestamp - previous == MINUTE
            previous = m.timestamp
            if (m.kind !in SLEEP_KINDS) { runStart = null; runLength = 0; continue }
            if (runStart == null || !follows) { runStart = m.timestamp; runLength = 0 }
            if (++runLength >= ONSET_MINUTES) return runStart
        }
        return null
    }

    /** The wake window on [date] (the morning woken on), epoch seconds; null when it can't be known (no onset, no latest). */
    fun window(c: SmartAlarmConfig, date: LocalDate, zone: ZoneId, onset: Long?): LongRange? {
        val length = c.windowMinutes * MINUTE
        fun on(hour: Int, minute: Int) = ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toEpochSecond()
        if (c.mode == SmartAlarmConfig.Mode.Clock) return on(c.hour, c.minute).let { (it - length)..it }
        val latest = if (c.latestOn) on(c.latestHour, c.latestMinute) else null
        val start = onset?.plus(c.sleepMinutes * MINUTE)
        return when {
            start == null -> latest?.let { (it - length)..it }
            latest == null -> start..(start + length)
            start < latest -> start..minOf(start + length, latest)
            else -> (latest - length)..latest
        }
    }


    /** In [Mode.SleepLength] the onset search runs until noon of the wake day, so that is when it is over. */
    const val GIVE_UP_HOUR = 12

    /**
     * The first day, from today, the alarm rings on whose window (or onset search) isn't over yet, skipping [woken]: the
     * day Halo already woke on, whose onset search would otherwise find the same night again and wake twice.
     */
    fun nextWakeDay(c: SmartAlarmConfig, now: ZonedDateTime, woken: LocalDate? = null): LocalDate {
        val zone = now.zone
        return generateSequence(now.toLocalDate()) { it.plusDays(1) }.take(DAYS_AHEAD).first { d ->
            val onDay = c.days == 0 || c.days == Alarm.WORKDAYS || c.days and (1 shl (d.dayOfWeek.value - 1)) != 0
            val done = woken != null && !d.isAfter(woken)
            val over = done || if (c.mode == SmartAlarmConfig.Mode.Clock) {
                (window(c, d, zone, null)?.last ?: 0L) <= now.toEpochSecond()
            } else {
                ZonedDateTime.of(d, LocalTime.of(GIVE_UP_HOUR, 0), zone).toEpochSecond() <= now.toEpochSecond()
            }
            onDay && !over
        }
    }

    private const val DAYS_AHEAD = 8
    /** Median heart rate in DEEP and LIGHT stages; null until [MIN_NIGHTS] nights have both. */
    fun baseline(stages: List<SleepStage>, minutes: List<ActivityMinute>): Baseline? {
        fun medianIn(stage: Int): Int? = stages.filter { it.stage == stage }.let { ranges ->
            minutes.filter { m -> ranges.any { m.timestamp >= it.start && m.timestamp < it.end } }.mapNotNull { it.heartRate }.sorted()
        }.let { rates -> rates.getOrNull(rates.size / 2) }
        val enough = stages.map { it.sessionStart }.distinct().size >= MIN_NIGHTS
        val deep = medianIn(SleepStage.DEEP)
        val light = medianIn(SleepStage.LIGHT)
        return if (enough && deep != null && light != null) Baseline(deep, light) else null
    }

    /**
     * True when the last [WAKE_MINUTES] minutes, back to back, all look lighter than deep sleep: an awake or REM kind, any
     * movement, or (with a [baseline]) a heart rate at or over the middle between deep and light.
     */
    // shortcut: intensity > 0 is taken as movement and sleepProbDeep is ignored (scale unverified, 02 §3.1); calibrate on the strap.
    fun shouldWake(recent: List<ActivityMinute>, baseline: Baseline?): Boolean {
        val last = recent.sortedBy { it.timestamp }.takeLast(WAKE_MINUTES)
        if (last.size < WAKE_MINUTES || last.zipWithNext().any { (a, b) -> b.timestamp - a.timestamp != MINUTE }) return false
        return last.all { m ->
            m.kind in NOT_DEEP_KINDS || m.intensity > 0 ||
                (baseline != null && m.heartRate != null && m.heartRate * 2 >= baseline.deepHr + baseline.lightHr)
        }
    }
}
