package org.openstrap.app.halo

import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.data.catching
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * What the coach is told about the user with each question, as JSON: the notepad, the last nights, readiness, today's
 * activity, the health check, the Elvanse log and today's modelled curve, and what isn't logged yet. Numbers only,
 * no name, no place: the user can read all of it on the coach page before anything is sent.
 */
object CoachContext {
    private const val NIGHTS = 7
    private const val LOG_DAYS = 7L
    private const val ASK_FROM_HOUR = 7
    private const val CAFFEINE_FROM_HOUR = 10
    private const val PERCENT = 100
    private const val BLOOD_SHOWN = 4
    private const val GYM_SHOWN = 6
    private const val DIARY_SHOWN = 14
    private const val GYM_DAYS = 60L
    private const val MINUTES_AN_HOUR = 60.0
    private const val ONE_DECIMAL = 10f
    private val FALLBACK_BED: LocalTime = LocalTime.of(23, 0)

    /** The JSON for now, from Halo's [settings] and today's [recovery] model (null when it couldn't be worked out). */
    suspend fun load(settings: HaloSettings, recovery: suspend () -> RecoveryResult?, zone: ZoneId = ZoneId.systemDefault()): String {
        val now = LocalDateTime.now(zone)
        val r = catching { recovery() }.getOrNull()
        val o = JSONObject().put("now", now.truncatedTo(ChronoUnit.MINUTES).toString()).put("weekday", now.dayOfWeek.name)
        o.put("notepad", settings.coachNotes.first())
        r?.let { recovery(o, it, settings.healthMarks.first(), zone) }
        med(o, now, zone, settings.medLog.first(), settings.medDose.first(), settings.medMax.first(), r?.usualBedtime ?: FALLBACK_BED)
        o.put("blood_values", blood(settings.blood.first()))
        o.put("diary", JSONArray(settings.diary.first().takeLast(DIARY_SHOWN).map(::diary)))
        o.put("gym", gym(settings.lifts.first(), r, now.toLocalDate(), zone))
        return o.toString(2)
    }

    private fun recovery(o: JSONObject, r: RecoveryResult, marks: Map<Long, HealthCheck.Mark>, zone: ZoneId) {
        o.put("readiness_score", r.readiness.score ?: JSONObject.NULL)
        val trend = r.readinessTrend.takeLast(NIGHTS).map { (d, s) ->
            JSONObject().put("date", d.toString()).put("score", s ?: JSONObject.NULL)
        }
        o.put("readiness_last_days", JSONArray(trend))
        o.put("resting_hr_baseline", round(r.restingHr))
        o.put("training_load_today", round(r.load))
        r.chronicLoad?.let { o.put("training_load_chronic", round(it)) }
        r.activity?.let { o.put("steps_today", it.steps).put("step_goal", it.stepGoal) }
        r.usualBedtime?.let { o.put("usual_bedtime", it.toString()) }
        o.put(
            "nights",
            JSONArray(
                r.nights.takeLast(NIGHTS).map { n ->
                    JSONObject().put("start", clock(n.start, zone)).put("end", clock(n.end, zone)).put("asleep_min", n.asleepMinutes)
                        .put("deep_min", n.deepMinutes).put("rem_min", n.remMinutes).put("awake_min", n.awakeMinutes)
                        .put("strap_score", n.strapScore).put("hrv_ms", n.hrv?.let(::round)).put("resting_hr", n.restingHr?.let(::round))
                        .put("breath_rate", n.breathRate?.let(::round)).put("skin_temp_c", n.skinTemperature?.let(::round))
                },
            ),
        )
        val nights = r.nights.map(HealthCheck::of)
        HealthCheck.report(nights, r.dailyLoads.map { it.second }, HealthCheck.skipped(nights, marks))?.let { h ->
            o.put(
                "health_check",
                JSONObject().put("pattern", h.pattern.name).put("hrv_trend_down", h.hrvTrendDown).put("load_high", h.loadHigh)
                    .put(
                        "signals",
                        JSONArray(
                            h.signals.map { s ->
                                JSONObject().put("kind", s.kind.name).put("last", s.last).put("normal", s.normal).put("week", s.week)
                            },
                        ),
                    ),
            )
        }
    }

    // One parameter each for what the Elvanse part needs.
    @Suppress("LongParameterList")
    private fun med(o: JSONObject, now: LocalDateTime, zone: ZoneId, log: List<MedPlan.Intake>, dose: Int, max: Int?, bed: LocalTime) {
        val today = now.toLocalDate()
        val days = (0 until LOG_DAYS).map { today.minusDays(it) }
        val byDay = log.groupBy { Instant.ofEpochSecond(it.at).atZone(zone).toLocalDate() }
        val entries = { d: LocalDate ->
            JSONArray(byDay[d].orEmpty().map { JSONObject().put("kind", it.kind.name).put("mg", it.mg).put("time", clock(it.at, zone)) })
        }
        val e = JSONObject().put("dose_mg", dose).put("daily_max_mg", max ?: JSONObject.NULL)
            .put("log_last_days", JSONArray(days.map { d -> JSONObject().put("date", d.toString()).put("entries", entries(d)) }))
        val bedtime = MedPlan.bedtime(today, bed, zone)
        val before = byDay.filterKeys { it < today }.values.flatten()
        MedPlan.day(byDay[today].orEmpty(), dose, bedtime, before)?.let { d ->
            e.put(
                "curve_today_modelled",
                JSONObject().put("onset", d.onset?.let { clock(it, zone) } ?: JSONObject.NULL)
                    .put("peak", clock(d.peak, zone)).put("fading", clock(d.fading, zone))
                    .put("bedtime", clock(bedtime, zone)).put("level_at_bed_pct", (d.bedLevel * PERCENT).toInt())
                    .put("normal_day_level_at_bed_pct", (d.usualBedLevel * PERCENT).toInt()),
            )
        }
        e.put("caffeine_until", clock(bedtime - MedPlan.CAFFEINE_STOP_S, zone))
        o.put("elvanse", e)
        val missing = JSONArray()
        val has = { d: LocalDate, k: MedPlan.Kind -> byDay[d].orEmpty().any { it.kind == k } }
        if (now.hour >= ASK_FROM_HOUR && !has(today, MedPlan.Kind.Elvanse)) missing.put("elvanse_today")
        if (now.hour >= CAFFEINE_FROM_HOUR && !has(today, MedPlan.Kind.Caffeine)) missing.put("caffeine_today")
        days.drop(1).filter { !has(it, MedPlan.Kind.Elvanse) }.forEach { missing.put("elvanse_$it") }
        o.put("not_logged_yet", missing)
    }

    /** Hours asleep each night, by the date of the morning it ended. */
    fun slept(r: RecoveryResult?, zone: ZoneId): Map<LocalDate, Double> =
        r?.nights.orEmpty().associate { n -> Instant.ofEpochSecond(n.day).atZone(zone).toLocalDate() to n.asleepMinutes / MINUTES_AN_HOUR }

    /** The last workouts, set by set, and the next weight for each exercise done lately ([Lifts.advice]). */
    private fun gym(log: List<Lifts.Workout>, r: RecoveryResult?, today: LocalDate, zone: ZoneId): JSONObject {
        val slept = slept(r, zone)
        val recent = log.filter { it.date >= today.minusDays(GYM_DAYS) }
        val next = Lifts.names(recent).mapNotNull { name ->
            Lifts.advice(log, name, slept, slept[today], r?.readiness?.score)?.let { a ->
                JSONObject().put("exercise", name).put("move", a.move.name).put("kg", a.kg).put("reps", a.reps).put("why", a.why.name)
            }
        }
        val workouts = log.takeLast(GYM_SHOWN).map { w ->
            JSONObject().put("date", w.date.toString()).put(
                "exercises",
                JSONArray(w.exercises.map { e -> JSONObject().put("name", e.name).put("sets", e.lifts.joinToString { setText(it) }) }),
            )
        }
        return JSONObject().put("last_workouts", JSONArray(workouts)).put("next_weights", JSONArray(next))
    }

    private fun setText(l: Lifts.Lift): String {
        val mark = when (l.kind) {
            Lifts.Kind.Warmup -> "W "
            Lifts.Kind.Failure -> "F "
            Lifts.Kind.Normal -> ""
        }
        return "$mark${l.kg}x${l.reps}${l.rir?.let { " ($it RIR)" }.orEmpty()}"
    }

    private fun diary(e: Diary.Entry) =
        JSONObject().put("date", e.day.toString()).put("mood_1_to_5", e.mood ?: JSONObject.NULL)
            .put("happened", if (e.answers.isEmpty()) JSONObject.NULL else JSONArray(e.yes))

    /** Each blood value's last few readings, with its unit and the lab's range. */
    private fun blood(values: List<Blood.Value>) = JSONArray(
        Blood.byName(values).map { g ->
            val last = g.last()
            JSONObject().put("name", last.name).put("unit", last.unit).put("ref_low", last.low ?: JSONObject.NULL)
                .put("ref_high", last.high ?: JSONObject.NULL)
                .put("readings", JSONArray(g.takeLast(BLOOD_SHOWN).map { r -> reading(r) }))
        },
    )

    private fun reading(v: Blood.Value) = JSONObject().put("date", v.date.toString()).put("value", v.value)

    private fun clock(at: Long, zone: ZoneId) =
        Instant.ofEpochSecond(at).atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString()

    private fun round(v: Float) = kotlin.math.round(v * ONE_DECIMAL) / ONE_DECIMAL
}
