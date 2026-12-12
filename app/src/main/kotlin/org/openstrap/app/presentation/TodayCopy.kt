package org.openstrap.app.presentation

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import org.openstrap.app.R
import org.openstrap.app.data.Recovery
import org.openstrap.app.data.Weeks
import org.openstrap.app.i18n.Strings

/*
 * The words on Today's hero and its small facts (spec 4.2 and 7). Built only from numbers the app already has: where
 * a number is missing the sentence says what it waits for, and nothing is guessed. The text is in
 * res/values/strings_core_today.xml.
 */
object TodayCopy {
    /** A value against your normal, from [org.openstrap.app.data.History.status]: null is no normal yet. */
    fun normalWord(direction: Int?, strings: Strings = Strings.app): String = strings.get(
        when {
            direction == null -> R.string.core_today_normal_learning
            direction > 0 -> R.string.core_today_normal_above
            direction < 0 -> R.string.core_today_normal_below
            else -> R.string.core_today_normal_usual
        },
    )

    /** What a Recovery score means for the day, in a sentence. */
    fun recoveryMeaning(score: Int, alert: Boolean, strings: Strings = Strings.app): String = strings.get(
        when {
            alert -> R.string.core_today_meaning_alert
            score >= RecoveryBands.READY_FOR_MORE_FROM -> R.string.core_today_meaning_ready_for_more
            score >= RecoveryBands.READY_FROM -> R.string.core_today_meaning_ready
            score >= RecoveryBands.MODERATE_FROM -> R.string.core_today_meaning_moderate
            else -> R.string.core_today_meaning_low
        },
    )

    /** The status word beside the score. */
    fun recoveryWord(score: Int, alert: Boolean): String = RecoveryBands.word(score, alert)

    /**
     * Why there's no Recovery score yet. [Learning] counts the nights OpenStrap has toward its first score ([nights] of
     * [of]); [NoHeartData] is a night without the HRV or resting heart rate a score needs.
     */
    sealed interface NoScore {
        data class Learning(val nights: Int, val of: Int) : NoScore
        data object NoHeartData : NoScore
    }

    /** "unstrap is still learning your nights, 5 of 7." and the like. */
    fun noScoreLine(why: NoScore, strings: Strings = Strings.app): String = when (why) {
        is NoScore.Learning -> strings.format(R.string.core_today_no_score_learning, why.nights, why.of)
        NoScore.NoHeartData -> strings.get(R.string.core_today_no_score_heart)
    }

    /**
     * The waking hero (spec 4.2, 4.3): how long you slept, then what Recovery says, or why there's no score yet and the
     * strap's own [estimate] when there is one. [firstNights] is before the strap has seen any sleep. [deleted] is a
     * night the user deleted, which never asks whether the strap was on.
     */
    fun waking(
        asleepSeconds: Long?, score: Int?, alert: Boolean, noScore: NoScore?, firstNights: Boolean, isToday: Boolean,
        deleted: Boolean = false, strings: Strings = Strings.app,
    ): String {
        if (firstNights) return strings.get(R.string.core_today_recovery_first_night)
        if (asleepSeconds == null && deleted) return deletedNight(isToday, strings)
        if (asleepSeconds == null) {
            return strings.get(if (isToday) R.string.core_today_no_sleep else R.string.core_today_no_sleep_that_night)
        }
        val slept = strings.format(R.string.core_today_slept, Units.duration(asleepSeconds))
        return when {
            score != null -> "$slept ${recoveryMeaning(score, alert, strings)}"
            // The strap's estimate stands under the sentence with its label, so the sentence doesn't repeat it.
            noScore != null -> "$slept ${noScoreLine(noScore, strings)}"
            else -> slept
        }
    }

    /** The Recovery heroes before the strap has seen a night (spec 4.3). */
    val RECOVERY_FIRST_NIGHT: String get() = Strings.app.get(R.string.core_today_recovery_first_night)

    /** Today's waking hero with no sleep recorded last night, and the Sleep tab's night (spec 4.3). */
    val NO_SLEEP: String get() = Strings.app.get(R.string.core_today_no_sleep)

    /** In [NO_SLEEP]'s place when the user deleted the night themselves (sleep edit spec 4.3). */
    fun deletedNight(isToday: Boolean, strings: Strings = Strings.app): String =
        strings.get(if (isToday) R.string.core_today_deleted_last_night else R.string.core_today_deleted_that_night)

    /** What a Recovery card shows: the number (null for a dash), the word beside it and the line under it. */
    data class RecoveryShown(val value: Int?, val word: String?, val line: String, val estimate: Boolean = false)

    /**
     * Recovery as Today shows it everywhere (spec 4.3): OpenStrap's score, else the strap's [estimate] labelled as its
     * own, else why there's none, else [waiting].
     */
    fun recoveryShown(
        score: Int?, alert: Boolean, noScore: NoScore?, estimate: Int?, waiting: String, strings: Strings = Strings.app,
    ): RecoveryShown = when {
        score != null -> RecoveryShown(score, recoveryWord(score, alert), recoveryMeaning(score, alert, strings))
        estimate != null -> RecoveryShown(
            estimate,
            strings.get(R.string.core_today_strap_estimate),
            noScore?.let { noScoreLine(it, strings) } ?: strings.get(R.string.core_today_own_score_not_ready),
            estimate = true,
        )
        noScore != null -> RecoveryShown(null, null, noScoreLine(noScore, strings))
        else -> RecoveryShown(null, null, waiting)
    }

    /** Why OpenStrap has no score: still learning comes first, since a learning night has no baseline to score against. */
    fun noScore(r: Recovery.Readiness?): NoScore? = when {
        r == null || r.score != null -> null
        r.phase == Recovery.Phase.Withheld -> NoScore.Learning(r.baselineNights, Recovery.SCORED_NIGHTS)
        r.withheld -> NoScore.NoHeartData
        else -> null
    }

    /**
     * [recoveryShown] from the day's [r], so Today, the Recovery tab and All metrics show the same value: the strap's
     * [strapScore] stands in, as its estimate, while OpenStrap's own score is withheld.
     */
    fun recoveryShown(r: Recovery.Readiness?, strapScore: Int?, waiting: String, strings: Strings = Strings.app): RecoveryShown {
        val estimate = r?.takeIf { it.score == null && it.showStrapEstimate }?.let { strapScore }
        return recoveryShown(r?.score, r?.strainAlert == true, noScore(r), estimate, waiting, strings)
    }

    /**
     * The Charge hero at midday: what the day has [drained] since waking (all of it, as Drained says on the card and
     * the Recovery tab, not just the drop since waking) and what's left for the evening. [hour] is the clock's hour,
     * so the morning is called the morning.
     */
    fun charge(now: Int?, drained: Int?, anchored: Boolean, hour: Int, strings: Strings = Strings.app): String {
        if (now == null || !anchored) return strings.get(R.string.core_today_energy_first_night)
        val level = energyLevel(now)
        // Each pair of sentences is one string, so a translator sees the whole line.
        val whole = when {
            drained == null -> null
            drained >= 1 -> if (hour < 12) MORNING_DRAINED[level] else DAY_DRAINED[level]
            else -> NOTHING_DRAINED[level]
        }
        return if (whole != null) strings.format(whole, drained ?: 0) else strings.get(ENERGY_LEFT[level])
    }

    private val MORNING_DRAINED = intArrayOf(
        R.string.core_today_energy_morning_plenty, R.string.core_today_energy_morning_enough, R.string.core_today_energy_morning_low,
    )
    private val DAY_DRAINED = intArrayOf(
        R.string.core_today_energy_day_plenty, R.string.core_today_energy_day_enough, R.string.core_today_energy_day_low,
    )
    private val NOTHING_DRAINED = intArrayOf(
        R.string.core_today_energy_nothing_plenty, R.string.core_today_energy_nothing_enough, R.string.core_today_energy_nothing_low,
    )
    private val ENERGY_LEFT = intArrayOf(
        R.string.core_today_energy_plenty, R.string.core_today_energy_enough, R.string.core_today_energy_low,
    )

    /** The workout window hero's title: what Recovery says about effort now. */
    fun windowTitle(score: Int?, strings: Strings = Strings.app): String = strings.get(
        when {
            score == null -> R.string.core_today_window_title_usual
            score >= RecoveryBands.READY_FROM -> R.string.core_today_window_title_ready
            score >= RecoveryBands.MODERATE_FROM -> R.string.core_today_window_title_steady
            else -> R.string.core_today_window_title_easy
        },
    )

    /**
     * The workout window hero's title once there is a usual time: "Your usual run", "Your usual workout" for a sport
     * with no short name ([sportNoun]).
     */
    fun windowUsualTitle(sportType: Int?, strings: Strings = Strings.app): String =
        strings.format(
            R.string.core_today_window_title_sport,
            sportType?.let { sportNoun(it, strings) } ?: strings.get(R.string.core_today_window_noun_workout),
        )

    /** "Usually around 17:30", beside the title. */
    fun windowAround(usual: LocalTime, strings: Strings = Strings.app): String =
        strings.format(R.string.core_today_window_around, TimeOfDay.format(usual))

    /** "Last run 2 days ago": [lastStart] is when the last workout of the sport began, [now] both in epoch seconds. */
    fun windowLast(sportType: Int?, lastStart: Long, now: Long, zone: ZoneId, strings: Strings = Strings.app): String {
        val days = ChronoUnit.DAYS.between(
            Instant.ofEpochSecond(lastStart).atZone(zone).toLocalDate(), Instant.ofEpochSecond(now).atZone(zone).toLocalDate(),
        ).toInt().coerceAtLeast(0)
        val ago = when (days) {
            0 -> strings.get(R.string.core_day_today_in_sentence)
            1 -> strings.get(R.string.core_day_yesterday_in_sentence)
            else -> strings.plural(R.plurals.core_today_window_days_ago, days, days)
        }
        val noun = sportType?.let { sportNoun(it, strings) } ?: strings.get(R.string.core_today_window_noun_workout)
        return strings.format(R.string.core_today_window_last, noun, ago)
    }

    /** The workout window hero's sentence: what Recovery says about effort, then Energy left ([window]'s second half). */
    fun windowSentence(score: Int?, charge: Int?, strings: Strings = Strings.app): String {
        val say = when {
            score == null -> -1
            score >= RecoveryBands.READY_FROM -> 0
            score >= RecoveryBands.MODERATE_FROM -> 1
            else -> 2
        }
        // Each pair of sentences is one string, so a translator sees the whole line.
        if (charge != null) {
            val level = energyLevel(charge)
            return strings.format(if (say >= 0) WINDOW_SAY_LEFT[say][level] else WINDOW_ENERGY[level], charge)
        }
        // Before a first night there is neither: the hero still says why it has no figure.
        return if (say >= 0) strings.get(WINDOW_SAY[say]) else strings.get(R.string.core_today_window_first_night)
    }

    private fun energyLevel(energy: Int): Int = when {
        energy >= ENERGY_PLENTY_FROM -> 0
        energy >= ENERGY_ENOUGH_FROM -> 1
        else -> 2
    }

    private const val ENERGY_PLENTY_FROM = 50
    private const val ENERGY_ENOUGH_FROM = 25

    private val WINDOW_SAY = intArrayOf(
        R.string.core_today_window_say_ready, R.string.core_today_window_say_steady, R.string.core_today_window_say_easy,
    )
    private val WINDOW_ENERGY = intArrayOf(
        R.string.core_today_window_energy_plenty, R.string.core_today_window_energy_enough, R.string.core_today_window_energy_low,
    )
    private val WINDOW_SAY_LEFT = arrayOf(
        intArrayOf(
            R.string.core_today_window_say_ready_plenty, R.string.core_today_window_say_ready_enough,
            R.string.core_today_window_say_ready_low,
        ),
        intArrayOf(
            R.string.core_today_window_say_steady_plenty, R.string.core_today_window_say_steady_enough,
            R.string.core_today_window_say_steady_low,
        ),
        intArrayOf(
            R.string.core_today_window_say_easy_plenty, R.string.core_today_window_say_easy_enough,
            R.string.core_today_window_say_easy_low,
        ),
    )
    private val WINDOW_USUALLY_ENERGY = intArrayOf(
        R.string.core_today_window_usually_energy_plenty, R.string.core_today_window_usually_energy_enough,
        R.string.core_today_window_usually_energy_low,
    )

    /** "You usually run around now. Energy is 58, plenty left." [sportType] is the usual sport, null for none. */
    fun window(sportType: Int?, charge: Int?, strings: Strings = Strings.app): String {
        charge ?: return sportUsually(sportType, strings)
        return strings.format(WINDOW_USUALLY_ENERGY[energyLevel(charge)], sportVerb(sportType, strings), charge)
    }

    /** After a workout: how the heart is coming down, from the latest reading against resting. */
    fun after(nowHr: Int?, resting: Int?, strings: Strings = Strings.app): String = when {
        nowHr == null -> strings.get(R.string.core_today_after_waiting)
        resting == null -> strings.format(R.string.core_today_after_now, nowHr)
        nowHr <= resting + SETTLED_BPM -> strings.get(R.string.core_today_after_settled)
        else -> strings.get(R.string.core_today_after_settling)
    }

    /** Within this many bpm of resting, the heart has settled. */
    const val SETTLED_BPM = 10

    /**
     * [load] against your [usual] daily Load by [LoadBands]. Before the evening a low Load is only "so far today":
     * compared with a whole usual day it would always look low (spec 2.7, compare by pace). Null before there's a usual.
     */
    fun loadStatus(load: Float, usual: Float?, endOfDay: Boolean): LoadBand? = LoadBands.of(load, usual, endOfDay)

    /**
     * How [evening] reads the day: [counted] of the workouts count toward the kind of day (a session under
     * [SHORT_SESSION_S] is listed but doesn't make it "steady"), and at [night] the verdict leads into winding down in
     * one sentence ("Time to wind down after a full day.").
     */
    data class DayRead(val counted: Int, val night: Boolean = false)

    /**
     * The evening hero: what kind of day it was, then what made it. [workouts] are the sport types of the day's
     * workouts. Without [stepCount] the steps are said against the goal ([stepsAgainstGoal]), for
     * the app's hero, which shows the count in dots under the sentence; the widget keeps the count.
     */
    fun evening(
        workouts: List<Int>, steps: Int, stepGoal: Int, load: LoadBand?, locale: Locale = Locale.getDefault(), stepCount: Boolean = true,
        strings: Strings = Strings.app,
        /** How the day is read; the workouts all count and it is the evening unless said. */
        read: DayRead = DayRead(workouts.size),
    ): String {
        val head = when {
            read.counted > 0 && (steps >= stepGoal || load == LoadBand.Above) ->
                if (read.night) R.string.core_today_night_full else R.string.core_today_evening_full
            read.counted == 0 && steps < stepGoal / 2 ->
                if (read.night) R.string.core_today_night_quiet else R.string.core_today_evening_quiet
            else -> if (read.night) R.string.core_today_night_steady else R.string.core_today_evening_steady
        }
        val parts = listOfNotNull(
            when (workouts.size) {
                0 -> null
                1 -> sportOne(workouts[0], strings)
                else -> strings.plural(R.plurals.core_today_evening_workouts, workouts.size, workouts.size)
            },
            if (stepCount || stepGoal <= 0) {
                strings.plural(R.plurals.core_today_evening_steps, steps, Units.count(steps.toLong(), locale))
            } else {
                stepsAgainstGoal(steps, stepGoal, strings)
            },
            when (load) {
                LoadBand.Above -> strings.get(R.string.core_today_evening_load_above)
                LoadBand.Below -> strings.get(R.string.core_today_evening_load_below)
                LoadBand.Usual -> strings.get(R.string.core_today_evening_load_usual)
                LoadBand.SoFar, null -> null
            },
        )
        val list = if (parts.size == 1) {
            parts[0]
        } else {
            val lead = parts.dropLast(1).reduce { a, b -> strings.format(R.string.core_today_list_comma, a, b) }
            strings.format(R.string.core_today_list_and, lead, parts.last())
        }
        return strings.format(head, list.replaceFirstChar { it.uppercase() })
    }

    /** A workout shorter than this is in the day's list but doesn't count toward what kind of day it was. */
    const val SHORT_SESSION_S = 15 * 60

    /** The day's [steps] against the [goal] in words: under half is well short, from 80% close, the goal itself past. */
    fun stepsAgainstGoal(steps: Int, goal: Int, strings: Strings = Strings.app): String = strings.get(
        when {
            steps >= goal -> R.string.core_today_goal_past
            steps >= goal * 0.8 -> R.string.core_today_goal_close
            steps >= goal / 2 -> R.string.core_today_goal_short
            else -> R.string.core_today_goal_well_short
        },
    )

    /** "Bedtime in 1 h 10" until your usual [bedtime], read on a clock that starts at noon; null once it's passed. */
    fun bedtimeIn(now: LocalTime, bedtime: LocalTime?, strings: Strings = Strings.app): String? {
        bedtime ?: return null
        val minutes = afterNoon(bedtime) - afterNoon(now)
        return if (minutes <= 0) null else strings.format(R.string.core_today_bedtime_in, Units.duration(minutes * 60L))
    }

    private fun afterNoon(t: LocalTime): Int = Math.floorMod(t.toSecondOfDay() / 60 - 720, 1440)

    /** Seconds still to recover from a workout that ended at [end] and needs [minutes], at [now]. */
    fun recoverLeft(end: Long, minutes: Int, now: Long): Long = (end + minutes * 60L - now).coerceAtLeast(0)

    /**
     * Time to recover as a value and a status: "14" and "Hours left, ready tomorrow", "2" and "Hours left, ready by
     * 20:30". Recovered has no number, only the word (null value).
     */
    fun recoverText(
        left: Long, now: Long, zone: ZoneId, locale: Locale = Locale.getDefault(), strings: Strings = Strings.app,
    ): Pair<String?, String> = recover(left, now, zone, locale, short = false, strings)

    /**
     * When you're ready, written whole either way, so each language words both forms: with the hours left as the
     * status of [recoverText] ("Hours left, ready by 20:30"), or alone as [recoverShort] says it ("Ready by 20:30").
     */
    private fun recover(left: Long, now: Long, zone: ZoneId, locale: Locale, short: Boolean, strings: Strings): Pair<String?, String> {
        if (left <= 0) return null to strings.get(R.string.core_today_recovered)
        val hours = (left + 3599) / 3600
        val ready = Instant.ofEpochSecond(now + left).atZone(zone)
        val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        val n = hours.toInt()
        val status = when (ready.toLocalDate()) {
            today -> TimeOfDay.format(now + left, zone, locale = locale).let {
                if (short) {
                    strings.format(R.string.core_today_recover_short_by, it)
                } else {
                    strings.plural(R.plurals.core_today_recover_by, n, it)
                }
            }
            today.plusDays(1) -> if (short) {
                strings.get(R.string.core_today_recover_short_tomorrow)
            } else {
                strings.plural(R.plurals.core_today_recover_tomorrow, n)
            }
            else -> ready.dayOfWeek.getDisplayName(TextStyle.FULL, locale).let {
                if (short) {
                    strings.format(R.string.core_today_recover_short_day, it)
                } else {
                    strings.plural(R.plurals.core_today_recover_day, n, it)
                }
            }
        }
        return "$hours" to status
    }

    /** Under Your week before there's a week before it to compare with: the week starts on the locale's first day. */
    val WEEK_FIRST: String get() = weekFirst()

    /** [WEEK_FIRST] in [locale]: "Week on week comparisons start next Monday." */
    fun weekFirst(locale: Locale = Locale.getDefault(), strings: Strings = Strings.app): String =
        strings.format(R.string.core_today_week_first, Weeks.firstDay(locale).getDisplayName(TextStyle.FULL, locale))

    /** [date]'s own week, the phone's first day to its last: the week Your week shows, on its card and its page. */
    fun thisWeek(date: LocalDate, firstDay: java.time.DayOfWeek = Weeks.firstDay()): ClosedRange<LocalDate> {
        val start = Weeks.start(date, firstDay)
        return start..Weeks.end(start, firstDay)
    }

    /** The week's steps against the week before, in whole percent (12 up, -3 down, 0 the same); null without both. */
    fun stepsPercent(now: Double?, before: Double?): Int? {
        if (now == null || before == null || before <= 0) return null
        val pct = Math.round((now - before) / before * 100).toInt()
        return pct
    }

    /** "Steps up 12%" and the like, comparing two weeks; null without both. */
    fun stepsChange(now: Double?, before: Double?, strings: Strings = Strings.app): String? {
        val pct = stepsPercent(now, before) ?: return null
        return when {
            pct == 0 -> strings.get(R.string.core_today_steps_steady)
            pct > 0 -> strings.format(R.string.core_today_steps_up, abs(pct))
            else -> strings.format(R.string.core_today_steps_down, abs(pct))
        }
    }

    /** The Last night strip: "Score 83, 7 h 40", the score first as on the page it opens. */
    fun lastNight(asleepSeconds: Long?, score: Int?, strings: Strings = Strings.app): String? = asleepSeconds?.let {
        val d = Units.duration(it)
        score?.let { s -> strings.format(R.string.core_today_last_night_score, d, s) } ?: d
    }

    /** A Small's word for Load against your usual: the [LoadBand]'s, or that the usual is still being learned. */
    fun loadWord(status: LoadBand?, strings: Strings = Strings.app): String =
        status?.text ?: strings.get(R.string.core_today_load_word_learning)

    /**
     * Time to recover as a Small says it: the hours as the value and when you're ready as the word. "14" and "Ready
     * tomorrow", "2" and "Ready by 20:30". Recovered has no number, only the word.
     */
    fun recoverShort(left: Long, now: Long, zone: ZoneId, strings: Strings = Strings.app): Pair<String?, String> =
        recover(left, now, zone, Locale.getDefault(), short = true, strings)

    /** How to read the heart rate line, with [band] when your resting range is drawn behind it. */
    fun heartLineNote(band: Boolean, strings: Strings = Strings.app): String =
        strings.get(if (band) R.string.core_today_heart_note_band else R.string.core_today_heart_note)

    /** The heart rate card's line under its number: live, or when the reading shown was taken. */
    fun heartAt(live: Boolean, at: String?, strings: Strings = Strings.app): String = when {
        live -> strings.get(R.string.core_today_heart_live)
        at != null -> strings.format(R.string.core_today_heart_at, at)
        else -> strings.get(R.string.core_today_heart_waiting)
    }
}
