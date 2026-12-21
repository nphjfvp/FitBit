package org.openstrap.app.halo

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What could go better, each morning: at most one thing about the last day, one about the last two weeks and one about
 * the last month against the two before it. Each rule has a limit it speaks up from, and in each span the one furthest
 * past its own limit is told; a topic comes up once. It says nothing where nothing stands out, and nothing about doses.
 */
@Suppress("TooManyFunctions") // One small function a rule.
object Morning {
    enum class Span { Day, Weeks, Months }

    enum class Topic { Sleep, Bedtime, Steps, Caffeine, Gym, Muscles, Recovery }

    enum class Tip(val topic: Topic) {
        /** Asleep and needed minutes, and the bedtime to aim for. */
        SleepShort(Topic.Sleep),
        /** Minutes less asleep than before. */
        SleepLess(Topic.Sleep),
        /** Minutes later than usual, and the usual bedtime. */
        BedLate(Topic.Bedtime),
        /** The spread in minutes, and the usual bedtime. */
        BedVaries(Topic.Bedtime),
        /** Minutes later than before, and the bedtime before. */
        BedLater(Topic.Bedtime),
        /** Steps, the goal and the minutes of walking between them. */
        StepsLow(Topic.Steps),
        /** Steps a day now and before. */
        StepsLess(Topic.Steps),
        /** The last coffee's time, minutes from it to sleep, and when to have the last one. */
        CaffeineLate(Topic.Caffeine),
        /** Days with a late coffee, of so many, and when to have the last one. */
        CaffeineOften(Topic.Caffeine),
        /** The short muscles, by ordinal. */
        MusclesShort(Topic.Muscles),
        /** Workouts in the last month, and in a usual month before. */
        GymLess(Topic.Gym),
        /** Beats up, and the resting heart rate now. */
        PulseUp(Topic.Recovery),
        /** Percent down, and the HRV now. */
        HrvDown(Topic.Recovery),
    }

    /** One thing to do better, with its numbers as [Tip] lists them; times of day are minutes past midnight. */
    data class Hint(val span: Span, val tip: Tip, val args: List<Int>)

    /** The night that ended on [date], from [start] to [end] (epoch seconds). */
    data class Night(val date: LocalDate, val start: Long, val end: Long, val asleep: Int, val rhr: Float?, val hrv: Float?)

    data class Facts(
        val today: LocalDate,
        /** Oldest first. */
        val nights: List<Night>,
        val steps: Map<LocalDate, Int>,
        val stepGoal: Int,
        /** Minutes of sleep needed a night. */
        val need: Int,
        /** As the planner has it; by the nights when null. */
        val usualBed: LocalTime?,
        val intakes: List<MedPlan.Intake>,
        val gym: List<Lifts.Workout>,
        val muscles: Map<String, Muscles.Muscle>,
        val zone: ZoneId,
    )

    /** A rule's outcome: how far past its limit it is (1 is at it), and what it says. */
    private data class Found(val weight: Double, val hint: Hint)

    private const val WEEKS_DAYS = 14L
    private const val MONTH_DAYS = 30L
    private const val WEEK = 7
    /** Fewest nights or days a span is judged by. */
    private const val MIN_WEEKS = 7
    private const val MIN_MONTH = 14
    private const val SHORT_NIGHT_MIN = 45
    private const val SHORT_WEEKS_MIN = 30
    private const val LESS_SLEEP_MIN = 20
    private const val LATE_BED_MIN = 60
    private const val SPREAD_MIN = 60
    private const val LATER_BED_MIN = 30
    private const val STEPS_DAY = 0.4
    private const val STEPS_WEEKS = 0.2
    private const val STEPS_LESS = 0.15
    private const val STEPS_A_MINUTE = 100
    private const val STEPS_ROUND = 100
    /** So many minutes past the limit count as twice the limit, to weigh a coffee against a short night. */
    private const val CAFFEINE_DOUBLE_MIN = 180
    private const val CAFFEINE_DAYS = 4
    private const val GYM_LESS = 0.3
    private const val MIN_GYM = 4
    private const val MUSCLES_FEW = 3
    private const val PULSE_UP = 3.0
    private const val HRV_DOWN = 0.1
    private const val PERCENT = 100
    private const val MINUTE_S = 60L
    private const val DAY_MIN = 1_440
    private const val NOON_MIN = 720
    private const val QUARTER = 15

    /** The day's advice first, then the weeks', then the months'. The weeks choose first: a pattern says more than one day. */
    fun tips(f: Facts): List<Hint> {
        val told = mutableSetOf<Topic>()
        return listOf(weeks(f), day(f), months(f)).mapNotNull { found ->
            found.filter { it.weight >= 1 && it.hint.tip.topic !in told }.maxByOrNull { it.weight }?.hint?.also { told += it.tip.topic }
        }.sortedBy { it.span }
    }

    private fun day(f: Facts): List<Found> {
        val last = f.nights.lastOrNull()?.takeIf { it.date == f.today }
        val usual = f.nights.filter { it.date < f.today }.takeLast(WEEKS_DAYS.toInt()).takeIf { it.size >= MIN_WEEKS }
        val out = mutableListOf<Found>()
        if (last != null) {
            val missing = f.need - last.asleep
            out += found(missing, SHORT_NIGHT_MIN, Span.Day, Tip.SleepShort, last.asleep, f.need, bedFor(f, usual ?: listOf(last)))
            usual?.let { u ->
                val late = bed(last, f.zone) - median(u.map { bed(it, f.zone) })
                out += found(late, LATE_BED_MIN, Span.Day, Tip.BedLate, late, clock(median(u.map { bed(it, f.zone) })))
            }
            lateCoffee(f, last)?.let { at ->
                val to = ((last.start - at) / MINUTE_S).toInt()
                val past = (MedPlan.CAFFEINE_STOP_S / MINUTE_S - to).toDouble() / CAFFEINE_DOUBLE_MIN
                val stop = lastCoffee(f, usual ?: listOf(last))
                out += Found(1 + past, Hint(Span.Day, Tip.CaffeineLate, listOf(minuteOf(at, f.zone), to, stop)))
            }
        }
        f.steps[f.today.minusDays(1)]?.let { out += fewSteps(it, f, STEPS_DAY, Span.Day) }
        return out
    }

    private fun weeks(f: Facts): List<Found> {
        val nights = f.nights.filter { it.date > f.today.minusDays(WEEKS_DAYS) }
        val out = mutableListOf<Found>()
        if (nights.size >= MIN_WEEKS) {
            val asleep = nights.map { it.asleep }.average().roundToInt()
            out += found(f.need - asleep, SHORT_WEEKS_MIN, Span.Weeks, Tip.SleepShort, asleep, f.need, bedFor(f, nights))
            val beds = nights.map { bed(it, f.zone) }
            val mean = beds.average()
            val spread = sqrt(beds.sumOf { (it - mean) * (it - mean) } / beds.size).roundToInt()
            out += found(spread, SPREAD_MIN, Span.Weeks, Tip.BedVaries, spread, clock(median(beds)))
            val late = nights.count { lateCoffee(f, it) != null }
            out += found(late, CAFFEINE_DAYS, Span.Weeks, Tip.CaffeineOften, late, nights.size, lastCoffee(f, nights))
        }
        val steps = f.steps.filterKeys { it < f.today && it >= f.today.minusDays(WEEKS_DAYS) }.values
        if (steps.size >= MIN_WEEKS) out += fewSteps(steps.average().roundToInt(), f, STEPS_WEEKS, Span.Weeks)
        // Only for who trains at all: a log left alone for two weeks is no reason to list muscles.
        if (f.gym.any { it.date > f.today.minusDays(WEEKS_DAYS) }) {
            val short = Muscles.short(Muscles.weekly(f.gym, f.today, (WEEKS_DAYS / WEEK).toInt(), f.muscles))
            if (short.isNotEmpty()) out += Found(1.0, Hint(Span.Weeks, Tip.MusclesShort, short.take(MUSCLES_FEW).map { it.ordinal }))
        }
        return out
    }

    private fun months(f: Facts): List<Found> {
        val split = f.today.minusDays(MONTH_DAYS)
        val (now, before) = f.nights.partition { it.date > split }
        val out = mutableListOf<Found>()
        if (now.size >= MIN_MONTH && before.size >= MIN_MONTH) {
            val less = (before.map { it.asleep }.average() - now.map { it.asleep }.average()).roundToInt()
            out += found(less, LESS_SLEEP_MIN, Span.Months, Tip.SleepLess, less)
            val then = median(before.map { bed(it, f.zone) })
            val later = median(now.map { bed(it, f.zone) }) - then
            out += found(later, LATER_BED_MIN, Span.Months, Tip.BedLater, later, clock(then))
            out += recovery(now, before)
        }
        val (stepsNow, stepsBefore) = f.steps.filterKeys { it < f.today }.entries.partition { it.key > split }
        if (stepsNow.size >= MIN_MONTH && stepsBefore.size >= MIN_MONTH) {
            val a = stepsNow.map { it.value }.average()
            val b = stepsBefore.map { it.value }.average()
            out += Found((1 - a / b) / STEPS_LESS, Hint(Span.Months, Tip.StepsLess, listOf(rounded(a), rounded(b))))
        }
        gymLess(f, split)?.let { out += it }
        return out
    }

    /** The resting heart rate and HRV of a month against those before. */
    private fun recovery(now: List<Night>, before: List<Night>): List<Found> {
        fun means(value: (Night) -> Float?) = listOf(now, before).map { n -> n.mapNotNull(value) }
            .takeIf { m -> m.all { it.size >= MIN_MONTH } }?.map { it.average() }
        return listOfNotNull(
            means { it.rhr }?.let { (a, b) ->
                Found((a - b) / PULSE_UP, Hint(Span.Months, Tip.PulseUp, listOf((a - b).roundToInt(), a.roundToInt())))
            },
            means { it.hrv }?.let { (a, b) ->
                Found((1 - a / b) / HRV_DOWN, Hint(Span.Months, Tip.HrvDown, listOf(((1 - a / b) * PERCENT).roundToInt(), a.roundToInt())))
            },
        )
    }

    private fun gymLess(f: Facts, split: LocalDate): Found? {
        val done = f.gym.map { it.date }.distinct()
        val first = done.minOrNull() ?: f.today
        val days = split.toEpochDay() - maxOf(first, split.minusDays(2 * MONTH_DAYS)).toEpochDay() + 1
        val now = done.count { it > split }
        // A month of log before this one, with enough in it to call usual.
        val before = (done.count { it <= split && it > split.minusDays(2 * MONTH_DAYS) } * MONTH_DAYS.toDouble() / days).roundToInt()
        return if (days < MONTH_DAYS || before < MIN_GYM) null
        else Found((1 - now.toDouble() / before) / GYM_LESS, Hint(Span.Months, Tip.GymLess, listOf(now, before)))
    }

    private fun found(value: Int, limit: Int, span: Span, tip: Tip, vararg args: Int) =
        Found(value.toDouble() / limit, Hint(span, tip, args.toList()))

    private fun fewSteps(steps: Int, f: Facts, share: Double, span: Span): Found {
        val walk = ((f.stepGoal - steps) / STEPS_A_MINUTE.toDouble()).roundToInt()
        val args = listOf(rounded(steps.toDouble()), f.stepGoal, walk)
        return Found((1 - steps.toDouble() / f.stepGoal) / share, Hint(span, Tip.StepsLow, args))
    }

    /** When the last coffee before [n] was, if it was later than [MedPlan.CAFFEINE_STOP_S] before falling asleep. */
    private fun lateCoffee(f: Facts, n: Night): Long? = f.intakes
        .filter { it.kind == MedPlan.Kind.Caffeine && it.at < n.start && it.at > n.start - MedPlan.CAFFEINE_STOP_S }.maxOfOrNull { it.at }

    /** When to have the day's last coffee, by the usual bedtime. */
    private fun lastCoffee(f: Facts, nights: List<Night>): Int {
        val bed = f.usualBed?.let { it.toSecondOfDay() / MINUTE_S.toInt() } ?: median(nights.map { bed(it, f.zone) })
        return clock(bed - (MedPlan.CAFFEINE_STOP_S / MINUTE_S).toInt())
    }

    /** The bedtime that gives [Facts.need] by the usual getting up of [nights], as much awake as usual, to the quarter hour. */
    private fun bedFor(f: Facts, nights: List<Night>): Int {
        val up = median(nights.map { bed(it, f.zone) + ((it.end - it.start) / MINUTE_S).toInt() })
        val awake = median(nights.map { ((it.end - it.start) / MINUTE_S).toInt() - it.asleep })
        return clock((up - f.need - awake).floorDiv(QUARTER) * QUARTER)
    }

    /** Falling asleep in minutes from midnight, negative before it, so 23:00 and 1:00 are two hours apart. */
    private fun bed(n: Night, zone: ZoneId): Int = minuteOf(n.start, zone).let { if (it >= NOON_MIN) it - DAY_MIN else it }

    private fun minuteOf(at: Long, zone: ZoneId) =
        Instant.ofEpochSecond(at).atZone(zone).toLocalTime().toSecondOfDay() / MINUTE_S.toInt()

    private fun clock(minutes: Int) = Math.floorMod(minutes, DAY_MIN)

    private fun median(v: List<Int>): Int = v.sorted().let { s -> (s[(s.size - 1) / 2] + s[s.size / 2]) / 2 }

    private fun rounded(steps: Double) = (steps / STEPS_ROUND).roundToInt() * STEPS_ROUND
}
