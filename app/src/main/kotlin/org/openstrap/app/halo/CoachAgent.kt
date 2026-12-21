package org.openstrap.app.halo

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.openstrap.app.halo.Coach.Msg
import org.openstrap.app.net.Http
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import kotlin.math.abs

/**
 * Talks to the coach's model and runs the tools it calls ([toolsJson], res/raw/coach_tools.json) on Halo's own data:
 * log or remove an intake (never past the daily maximum), log a blood value or an exercise and add a line to the notepad.
 */
@Suppress("TooManyFunctions") // A tool a function, kept beside the loop that calls them.
class CoachAgent(
    private val settings: HaloSettings,
    private val toolsJson: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The models [provider] offers that take tools, private ones only on Venice. */
    suspend fun models(provider: Coach.Provider, key: String): List<Coach.Model> = withContext(io) {
        val query = if (provider == Coach.Provider.Venice) "?type=text" else ""
        val conn = Http.open("${provider.base}/models$query", READ_MS)
        conn.setRequestProperty("Authorization", "Bearer $key")
        try {
            val code = conn.responseCode
            val text = Http.replyText(conn, code)
            if (code !in OK) throw IOException(code.toString())
            Coach.models(provider, text)
        } finally {
            conn.disconnect()
        }
    }

    /** What the model says to [history] with [system] in front: its messages and the tools' answers, in order. */
    suspend fun ask(system: String, history: List<Msg>): List<Msg> {
        val provider = settings.coachProvider.first()
        val model = settings.coachModel.first()
        val key = settings.coachKey.first()
        if (model == null || key == null) return listOf(Msg("assistant", null, error = Coach.SETUP))
        val added = mutableListOf<Msg>()
        var rounds = 0
        while (rounds++ < MAX_ROUNDS) {
            val m = Coach.reply(post(provider, key, Coach.body(provider, model, system, history + added, toolsJson)))
            added += m
            if (m.error != null || m.calls.isEmpty()) break
            m.calls.forEach { added += Msg("tool", run(it), callId = it.id) }
        }
        return added
    }

    /** What the model reads in the JPEG [pictures] when asked [prompt]: its answer, or one carrying the error. */
    suspend fun look(prompt: String, pictures: List<ByteArray>): Msg {
        val provider = settings.coachProvider.first()
        val model = settings.coachModel.first()
        val key = settings.coachKey.first()
        if (model == null || key == null) return Msg("assistant", null, error = Coach.SETUP)
        val images = pictures.map { Base64.getEncoder().encodeToString(it) }
        return Coach.reply(post(provider, key, Coach.lookBody(provider, model, prompt, images)))
    }

    private suspend fun post(provider: Coach.Provider, key: String, body: String): String = withContext(io) {
        val conn = Http.open("${provider.base}/chat/completions", READ_MS)
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.setRequestProperty("Content-Type", "application/json")
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray()) }
            Http.replyText(conn, conn.responseCode)
        } catch (e: IOException) {
            JSONObject().put("error", JSONObject().put("message", e.message ?: e.javaClass.simpleName)).toString()
        } finally {
            conn.disconnect()
        }
    }

    /** Runs one tool call; its answer, as JSON, says what was done ("action") or why not ("refused"). */
    private suspend fun run(call: Coach.Call): String {
        val args = runCatching { JSONObject(call.args) }.getOrDefault(JSONObject())
        val now = Instant.now().epochSecond
        val result = when (call.name) {
            "log_intake" -> log(args, now)
            "remove_intake" -> remove(args, now)
            "add_note" -> note(args.optString("text"))
            "log_blood" -> blood(args)
            "log_exercise" -> exercise(args)
            else -> refused("unknown_tool")
        }
        return result.toString()
    }

    private suspend fun note(text: String): JSONObject {
        if (text.isBlank()) return refused("empty_note")
        settings.addCoachNote(text)
        return JSONObject().put("action", "noted").put("text", text)
    }

    private suspend fun blood(args: JSONObject): JSONObject {
        val v = Blood.valueOf(args, Instant.now().atZone(zone).toLocalDate()) ?: return refused("bad_name_value_or_date")
        settings.addBlood(listOf(v))
        return JSONObject().put("action", "logged_blood").put("name", v.name).put("value", v.value).put("unit", v.unit)
            .put("date", v.date.toString())
    }

    /** Adds the exercise to that day's latest workout, or to a new one, finished, when there is none. */
    private suspend fun exercise(args: JSONObject): JSONObject {
        val e = Lifts.exerciseOf(args)
        val now = Instant.now()
        val today = now.atZone(zone).toLocalDate()
        val date = args.optString("date").ifEmpty { null }.let { if (it == null) today else Blood.dateOf(it, today) }
        if (e == null || date == null) return refused("bad_name_sets_or_date")
        val start = if (date == today) now.epochSecond else date.atStartOfDay(zone).toEpochSecond()
        val w = settings.lifts.first().lastOrNull { it.date == date }
        if (w == null) settings.importWorkout(Lifts.Workout(start, date, listOf(e), start))
        else settings.editWorkout(w.start) { it.copy(exercises = Lifts.add(it.exercises, e)) }
        return JSONObject().put("action", "logged_exercise").put("name", e.name).put("sets", e.lifts.size).put("date", date.toString())
    }

    private suspend fun log(args: JSONObject, now: Long): JSONObject {
        val i = Coach.intakeOf(args, settings.medDose.first(), zone, now) ?: return refused("bad_kind_or_time")
        val day = Instant.ofEpochSecond(i.at).atZone(zone).toLocalDate()
        val taken = settings.medLog.first()
            .filter { it.kind == MedPlan.Kind.Elvanse && Instant.ofEpochSecond(it.at).atZone(zone).toLocalDate() == day }.sumOf { it.mg }
        val max = settings.medMax.first()
        val over = i.kind == MedPlan.Kind.Elvanse && !MedPlan.allowed(taken, i.mg, max)
        if (!over) settings.addIntake(i)
        return if (over) refused("over_daily_max").put("daily_max_mg", max).put("taken_mg", taken) else entry("logged", i)
    }

    private suspend fun remove(args: JSONObject, now: Long): JSONObject {
        val target = Coach.intakeOf(args, 0, zone, now)
        val hit = target?.let { t ->
            settings.medLog.first().filter { it.kind == t.kind && abs(it.at - t.at) <= REMOVE_SLACK_S }.minByOrNull { abs(it.at - t.at) }
        }
        hit?.let { settings.removeIntake(it) }
        return hit?.let { entry("removed", it) } ?: refused("no_such_entry")
    }

    private fun entry(action: String, i: MedPlan.Intake) =
        JSONObject().put("action", action).put("kind", i.kind.name).put("mg", i.mg).put("at", stamp(i.at))

    private fun refused(why: String) = JSONObject().put("action", "refused").put("reason", why)

    private fun stamp(at: Long) = Instant.ofEpochSecond(at).atZone(zone).toLocalDateTime().toString()

    private companion object {
        const val READ_MS = 90_000
        const val MAX_ROUNDS = 4
        const val REMOVE_SLACK_S = 3_600L
        val OK = 200..299
    }
}
