package org.openstrap.app.halo

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.ln

/**
 * The Elvanse planner's arithmetic: a log of what was taken, the modelled d-amphetamine curve it gives, the caffeine
 * stop before bed, and what the heart rate and the nights so far show. It never suggests a dose: the daily maximum is
 * the user's own setting, from their doctor.
 *
 * The curve is one compartment with first-order absorption: lisdexamfetamine turns into d-amphetamine in the blood, which
 * peaks about 4 h after a dose (Tmax 3.8 h fasted, 4.7 h fed) and halves in about 10 h (Ermer 2016, Krishnan 2010).
 * Levels are relative to one full dose's peak. The caffeine stop is 8.8 h before bed (Gardiner 2023).
 */
// The model, the learning and the log's format, small and kept together.
@Suppress("TooManyFunctions")
object MedPlan {
    enum class Kind { Elvanse, Caffeine, Tyrosine }

    /** How long before bed the last caffeine: 8.8 h. */
    const val CAFFEINE_STOP_S = 31_680L

    /** Something taken at [at] (epoch seconds), [mg] of it (0 when the amount doesn't matter). */
    data class Intake(val at: Long, val kind: Kind, val mg: Int)

    /**
     * Today's modelled curve: when today's doses start to work ([onset], null when they never get that high), its [peak]
     * and [peakLevel], when it starts [fading] (below 80 % of the peak), its level at bedtime against a day with one
     * full dose at the same first time ([usualBedLevel]), and the [caffeineStop].
     */
    data class Day(
        val onset: Long?,
        val peak: Long,
        val peakLevel: Float,
        val fading: Long,
        val bedLevel: Float,
        val usualBedLevel: Float,
        val caffeineStop: Long,
        val lateCaffeine: Boolean,
    )

    /** One minute of heart rate, with its steps. */
    data class Beat(val at: Long, val hr: Int, val steps: Int)

    /** What the heart rate shows: it rises most [peakHours] after the first dose, by [rise] bpm, and is back by [endHours]. */
    data class Felt(val peakHours: Float, val rise: Float, val endHours: Float?, val days: Int)

    /** A night after a top-up (or late caffeine): the time it was taken (minutes after midnight), and how late sleep came. */
    data class Night(val takenMinute: Int, val lateMinutes: Int)

    /** The latest time of day it was taken without sleep coming late on any night up to then, over [nights] nights. */
    data class Lesson(val latestOk: Int?, val nights: Int)

    /** A cup of coffee, in mg of caffeine. */
    const val CUP_MG = 80
    private const val CAF_KA = 4.0 // absorption, per hour
    private const val CAF_KE = 0.1386 // elimination, per hour: ln 2 / 5 h
    private const val KA = 0.6 // absorption, per hour
    private const val KE = 0.0693 // elimination, per hour: ln 2 / 10 h
    private const val ONSET = 0.6f
    private const val FADING = 0.8f
    private const val STEP_S = 300L
    private const val SPAN_H = 24
    private const val HOUR_S = 3_600L
    private const val STILL_STEPS = 20
    private const val BEFORE_H = 3
    private const val AFTER_H = 14
    private const val MIN_BASE = 20
    private const val MIN_HOUR = 10
    private const val MIN_DAYS = 5
    private const val MIN_RISE = 2f
    private const val END_SHARE = 3f
    private const val LATE_MINUTES = 30
    private const val MIN_NIGHTS = 3
    private const val MID_HOUR = 0.5f
    private const val NOON = 12
    private const val MINUTES = 60
    private const val MINUTE_S = 60L

    private val TMAX_H = ln(KA / KE) / (KA - KE)
    private val PEAK = curve(TMAX_H)

    private fun curve(hours: Double): Double = if (hours <= 0) 0.0 else exp(-KE * hours) - exp(-KA * hours)

    /** The d-amphetamine level at [at] from [intakes], relative to one [dose]'s peak. */
    fun level(intakes: List<Intake>, dose: Int, at: Long): Float = intakes.filter { it.kind == Kind.Elvanse }
        .sumOf { it.mg.toDouble() / dose * curve((at - it.at) / HOUR_S.toDouble()) / PEAK }.toFloat()

    /**
     * Caffeine in the body at [at] in mg, from [intakes] (one without mg is a [CUP_MG] cup): absorbed in about 45
     * minutes, halved every 5 hours, the usual adult figures.
     */
    fun caffeine(intakes: List<Intake>, at: Long): Float = intakes.filter { it.kind == Kind.Caffeine }.sumOf { i ->
        val h = (at - i.at) / HOUR_S.toDouble()
        if (h <= 0) 0.0 else (if (i.mg > 0) i.mg else CUP_MG) * CAF_KA / (CAF_KA - CAF_KE) * (exp(-CAF_KE * h) - exp(-CAF_KA * h))
    }.toFloat()

    /**
     * Today's curve from today's [intakes] on top of what is left of those [before]; null without Elvanse today.
     * [bedtime] is tonight's, in epoch seconds.
     */
    fun day(intakes: List<Intake>, dose: Int, bedtime: Long, before: List<Intake> = emptyList()): Day? {
        val doses = intakes.filter { it.kind == Kind.Elvanse }.takeIf { it.isNotEmpty() && dose > 0 } ?: return null
        val first = doses.minOf { it.at }
        val times = (first..first + SPAN_H * HOUR_S step STEP_S).toList()
        val levels = times.map { level(before + doses, dose, it) }
        val top = levels.indices.maxBy { levels[it] }
        val stop = bedtime - CAFFEINE_STOP_S
        return Day(
            onset = times.firstOrNull { level(doses, dose, it) >= ONSET },
            peak = times[top],
            peakLevel = levels[top],
            fading = times[(top until times.size).firstOrNull { levels[it] < levels[top] * FADING } ?: times.lastIndex],
            bedLevel = level(before + doses, dose, bedtime),
            usualBedLevel = level(before + Intake(first, Kind.Elvanse, dose), dose, bedtime),
            caffeineStop = stop,
            lateCaffeine = intakes.any { it.kind == Kind.Caffeine && it.at > stop },
        )
    }

    /** Whether [add] mg more keeps today's [taken] within the user's [max] (none set: always). */
    fun allowed(taken: Int, add: Int, max: Int?): Boolean = max == null || taken + add <= max

    /**
     * How the heart rate moves after each day's first dose ([doses]), sitting still and awake: each hour's median
     * against the 3 h before, averaged over the days. Null with fewer than [MIN_DAYS] days or no rise of [MIN_RISE].
     */
    // shortcut: the day's own rhythm (the morning's rising heart rate) is in the rise too; subtract undosed days once logged.
    fun felt(doses: List<Long>, beats: List<Beat>, asleep: List<LongRange>): Felt? {
        val still = beats.filter { b -> b.steps < STILL_STEPS && b.hr > 0 && asleep.none { b.at in it } }.sortedBy { it.at }
        val first: (Long) -> Int = { t -> still.binarySearch { it.at.compareTo(t) }.let { i -> if (i >= 0) i else -i - 1 } }
        val window: (Long, Long) -> List<Beat> = { from, until -> still.subList(first(from), first(until)) }
        val rises = doses.mapNotNull { t0 ->
            median(window(t0 - BEFORE_H * HOUR_S, t0))?.let { b ->
                (0 until AFTER_H).map { h -> median(window(t0 + h * HOUR_S, t0 + (h + 1) * HOUR_S), MIN_HOUR)?.minus(b) }
            }
        }
        val mean = (0 until AFTER_H).map { h -> rises.mapNotNull { it[h] }.takeIf { it.isNotEmpty() }?.average()?.toFloat() }
        val top = mean.indices.filter { mean[it] != null }.maxByOrNull { mean[it] ?: 0f }
        val rise = top?.let { mean[it] }?.takeIf { it >= MIN_RISE && rises.size >= MIN_DAYS } ?: return null
        val end = (top + 1 until AFTER_H).firstOrNull { (mean[it] ?: 0f) < rise / END_SHARE }
        return Felt(top + MID_HOUR, rise, end?.let { it + MID_HOUR }, rises.size)
    }

    private fun median(beats: List<Beat>, min: Int = MIN_BASE): Float? =
        beats.takeIf { it.size >= min }?.map { it.hr }?.sorted()?.let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2f }

    /** The latest time taken that no night up to it slept late after; null [Lesson.latestOk] if the earliest did. */
    fun lesson(nights: List<Night>): Lesson? {
        if (nights.size < MIN_NIGHTS) return null
        val ok = nights.sortedBy { it.takenMinute }.takeWhile { it.lateMinutes <= LATE_MINUTES }
        return Lesson(ok.lastOrNull()?.takenMinute, nights.size)
    }

    /** [date]'s bedtime at [usual], the next day's for a time before noon, in epoch seconds. */
    fun bedtime(date: LocalDate, usual: LocalTime, zone: ZoneId): Long =
        (if (usual.hour < NOON) date.plusDays(1) else date).atTime(usual).atZone(zone).toEpochSecond()

    /** Each day's first Elvanse in [log]. */
    fun firstDoses(log: List<Intake>, zone: ZoneId): List<Long> =
        log.filter { it.kind == Kind.Elvanse }.groupBy { dateOf(it.at, zone) }.values.map { d -> d.minOf { it.at } }

    /**
     * The nights after a top-up ([Kind.Elvanse] taken twice or more) or after [Kind.Caffeine]: the last one's time of
     * day, and how long after the [usual] bedtime that evening's sleep ([sleepStarts], by its evening's date) began.
     */
    fun nights(log: List<Intake>, kind: Kind, sleepStarts: Map<LocalDate, Long>, usual: LocalTime, zone: ZoneId): List<Night> =
        log.filter { it.kind == kind }.groupBy { dateOf(it.at, zone) }
            .filterValues { it.size >= if (kind == Kind.Elvanse) 2 else 1 }
            .mapNotNull { (date, taken) ->
                val last = Instant.ofEpochSecond(taken.maxOf { it.at }).atZone(zone).toLocalTime()
                sleepStarts[date]?.let { Night(last.hour * MINUTES + last.minute, ((it - bedtime(date, usual, zone)) / MINUTE_S).toInt()) }
            }

    private fun dateOf(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochSecond(at).atZone(zone).toLocalDate()

    /** The log as stored: "at:Kind:mg" joined by semicolons. */
    fun format(log: List<Intake>): String = log.joinToString(";") { "${it.at}:${it.kind.name}:${it.mg}" }

    fun parse(raw: String?): List<Intake> = raw.orEmpty().split(';').mapNotNull { e ->
        val p = e.split(':')
        val kind = Kind.entries.firstOrNull { it.name == p.getOrNull(1) }
        val at = p.getOrNull(0)?.toLongOrNull()
        val mg = p.getOrNull(2)?.toIntOrNull()
        if (kind == null || at == null || mg == null) null else Intake(at, kind, mg)
    }
}
