package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** One day's curves to lay over each other: heart rate, the modelled Elvanse level and caffeine, in five-minute steps. */
object Curves {
    /** [heart] in bpm (null where none was measured), [elvanse] relative to one dose's peak, [caffeine] in mg; a step each. */
    data class Day(
        val date: LocalDate,
        val from: Long,
        val heart: List<Float?>,
        val elvanse: List<Float>,
        val caffeine: List<Float>,
        val taken: List<MedPlan.Intake>,
    )

    const val STEP_S = 300L
    const val STEPS = 288

    fun day(date: LocalDate, zone: ZoneId, beats: List<MedPlan.Beat>, intakes: List<MedPlan.Intake>, dose: Int): Day {
        val from = date.atStartOfDay(zone).toEpochSecond()
        val bins = beats.filter { it.at in from until from + STEPS * STEP_S }.groupBy { ((it.at - from) / STEP_S).toInt() }
        val times = (0 until STEPS).map { from + it * STEP_S }
        return Day(
            date, from,
            (0 until STEPS).map { i -> bins[i]?.map { it.hr }?.average()?.toFloat() },
            times.map { MedPlan.level(intakes, dose, it) },
            times.map { MedPlan.caffeine(intakes, it) },
            intakes.filter { it.at in from until from + STEPS * STEP_S }.sortedBy { it.at },
        )
    }

    /** The day for the coach: by the hour, the mean heart rate, the Elvanse level in % and caffeine in mg, and what was taken when. */
    fun json(d: Day, zone: ZoneId = ZoneId.systemDefault()): String {
        val perHour = (STEPS / HOURS)
        val hours = (0 until HOURS).map { h ->
            val r = h * perHour until (h + 1) * perHour
            val heart = r.mapNotNull { d.heart[it] }
            JSONObject().put("hour", h).put("heart_avg", if (heart.isEmpty()) JSONObject.NULL else heart.average().roundToInt())
                .put("elvanse_pct", (d.elvanse[r.first + perHour / 2] * PERCENT).roundToInt())
                .put("caffeine_mg", d.caffeine[r.first + perHour / 2].roundToInt())
        }
        val taken = d.taken.map { i ->
            val time = Instant.ofEpochSecond(i.at).atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
            JSONObject().put("kind", i.kind.name).put("mg", i.mg).put("time", time.toString())
        }
        return JSONObject().put("date", d.date.toString()).put("hours", JSONArray(hours)).put("taken", JSONArray(taken)).toString()
    }

    private const val HOURS = 24
    private const val PERCENT = 100
}
