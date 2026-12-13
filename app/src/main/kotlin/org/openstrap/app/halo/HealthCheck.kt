package org.openstrap.app.halo

import org.openstrap.app.data.BodySignals
import org.openstrap.app.data.Recovery
import kotlin.math.max

/**
 * Halo's health check: last night and the last week against your own normal, and which pattern the changes fit.
 * Infection-like is skin temperature or breathing rate up (Smarr 2020, Miller 2020), on top of the resting heart rate
 * [BodySignals] already watches. Overload-like is the week's HRV below its smallest worthwhile change (half a standard
 * deviation of the normal, Plews 2012 and the AIS HRV guide) after a week of training well above the month before.
 * Alcohol, heat, travel, stress and the menstrual cycle move the same signals, so this only says what a pattern fits.
 */
object HealthCheck {
    /** One night's overnight values, null where the strap had none. [hrvLn] is ln(RMSSD). */
    data class Night(
        val day: Long,
        val rhr: Float?,
        val temp: Float?,
        val breath: Float?,
        val hrvLn: Float?,
        val spo2: Float?,
    )

    enum class Kind { RestingHr, Temperature, Breathing, Hrv, Spo2 }

    /** [last] night, the [normal] it's judged against and the mean of the last [WEEK] nights ([week]), in the kind's unit. */
    data class Signal(val kind: Kind, val last: Float?, val normal: Float, val week: Float?)

    enum class Pattern { Normal, Infection, Overload, Both, Unclear }

    /** What the user said a warning was. A [Sick] mark keeps that morning's week out of every normal ([skipped]). */
    enum class Mark { Sick, Training, Other, Nothing }

    data class Report(
        val pattern: Pattern,
        val signals: List<Signal>,
        val hrvTrendDown: Boolean,
        val loadHigh: Boolean,
        /** Nights in the resting heart rate's normal. */
        val nights: Int,
    )

    /** Nights before the last week the normal is read from, and the fewest it needs (as [BodySignals]). */
    const val NORMAL_NIGHTS = BodySignals.ALERT_BASELINE_NIGHTS
    const val MIN_NIGHTS = BodySignals.MIN_ALERT_NIGHTS
    const val WEEK = 7
    private const val MIN_WEEK = 4
    /** The smallest worthwhile change, in standard deviations of the normal. */
    private const val SWC = 0.5f
    /** Last week's mean load over the month's before it that counts as a lot more training. */
    const val LOAD_RATIO = 1.3f
    private const val MIN_LOAD_DAYS = 14

    private const val DAY = 86_400L
    /** Three hours of slack for a daylight saving hour between local midnights. */
    private const val SLACK = 3 * 3_600L

    /** The days of [nights] in the week up to a morning marked [Mark.Sick]: [report]'s skip. */
    fun skipped(nights: List<Night>, marks: Map<Long, Mark>): Set<Long> {
        val sick = marks.filterValues { it == Mark.Sick }.keys
        return nights.map { it.day }.filter { d -> sick.any { d in it - WEEK * DAY + SLACK..it } }.toSet()
    }

    /** The values [report] reads from one of the model's nights: its own on a valid night, else the strap's. */
    fun of(n: Recovery.Night) = Night(
        n.day,
        rhr = n.rhrMeanSleep?.takeIf { n.valid } ?: n.strapRestingHr,
        temp = n.skinTemperature,
        breath = n.breathRate,
        hrvLn = n.hrvLn ?: n.strapHrv?.takeIf { it > 0 }?.let { kotlin.math.ln(it) },
        spo2 = n.spo2,
    )

    /**
     * The check over [nights] (one a morning, oldest first) and the daily [loads] (oldest first). Nights on the days in
     * [skip] (marked as sick) stay out of every normal. Null until the resting heart rate has [MIN_NIGHTS] nights.
     */
    fun report(nights: List<Night>, loads: List<Float>, skip: Set<Long> = emptySet()): Report? {
        val sorted = nights.sortedBy { it.day }
        val week = sorted.takeLast(WEEK)
        val pool = sorted.dropLast(WEEK).filter { it.day !in skip }.takeLast(NORMAL_NIGHTS)
        val last = sorted.lastOrNull() ?: return null
        val recent = sorted.takeLast(2)

        fun signal(kind: Kind, floor: Float, value: (Night) -> Float?): Pair<Signal, Recovery.Baseline>? {
            val base = Recovery.baseline(pool.mapNotNull(value), floor, MIN_NIGHTS) ?: return null
            val w = week.mapNotNull(value).takeIf { it.size >= MIN_WEEK }?.average()?.toFloat()
            return Signal(kind, value(last), base.centre, w) to base
        }
        val rhr = signal(Kind.RestingHr, Recovery.RHR_SD_FLOOR) { it.rhr } ?: return null
        val temp = signal(Kind.Temperature, Recovery.TEMP_SD_FLOOR) { it.temp }
        val breath = signal(Kind.Breathing, Recovery.BREATH_SD_FLOOR) { it.breath }
        val hrv = signal(Kind.Hrv, Recovery.HRV_LN_SD_FLOOR) { it.hrvLn }
        val spo2 = signal(Kind.Spo2, Recovery.SPO2_SD_FLOOR) { it.spo2 }

        // Up by the body-signal alert's own margins on either of the last two nights.
        fun up(s: Pair<Signal, Recovery.Baseline>?, min: Float, value: (Night) -> Float?) = s != null &&
            recent.any { n -> value(n)?.let { it - s.second.centre >= max(min, BodySignals.FLAG_SCALES * s.second.scale) } == true }
        val feverish = up(temp, BodySignals.TEMP_FLAG_C) { it.temp } || up(breath, BodySignals.RR_FLAG_PER_MIN) { it.breath }
        val rhrUp = up(rhr, BodySignals.RHR_FLAG_BPM) { it.rhr }
        val hrvTrendDown = hrv?.let { (s, b) -> s.week != null && s.week < b.centre - SWC * b.scale } == true
        val loadHigh = loads.size >= MIN_LOAD_DAYS && loads.takeLast(WEEK).average() >= LOAD_RATIO * loads.dropLast(WEEK).average()
        val overload = hrvTrendDown && loadHigh

        val pattern = when {
            feverish && overload -> Pattern.Both
            feverish -> Pattern.Infection
            overload -> Pattern.Overload
            rhrUp || hrvTrendDown -> Pattern.Unclear
            else -> Pattern.Normal
        }
        val signals = listOfNotNull(rhr, temp, breath, hrv, spo2).map { it.first }
        return Report(pattern, signals, hrvTrendDown, loadHigh, pool.count { it.rhr != null })
    }
}
