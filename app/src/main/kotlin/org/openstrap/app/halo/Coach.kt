package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The coach's side of an OpenAI-style chat with tools: the request body, the reply, the history as stored, the models
 * a provider offers, and an intake from a tool call. Venice runs without its own system prompt on its private models
 * (nothing kept); OpenRouter is asked for providers that keep nothing (zdr) and don't train on the data.
 */
@Suppress("TooManyFunctions") // One API's requests and replies, small and kept together.
object Coach {
    enum class Provider(val base: String) { Venice("https://api.venice.ai/api/v1"), OpenRouter("https://openrouter.ai/api/v1") }

    /** A tool call the model asked for: its [id], the tool's [name] and its [args] as JSON text. */
    data class Call(val id: String, val name: String, val args: String)

    /** One message: [role] user, assistant or tool; a tool's answer carries the [callId] it answers. */
    data class Msg(
        val role: String,
        val text: String?,
        val calls: List<Call> = emptyList(),
        val callId: String? = null,
        val error: String? = null,
    )

    /** A model the coach can use: it takes tools; [vision] when it reads pictures too. */
    data class Model(val id: String, val vision: Boolean)

    fun body(provider: Provider, model: String, system: String, history: List<Msg>, toolsJson: String): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach { messages.put(json(it)) }
        return keepNothing(provider, JSONObject().put("model", model).put("messages", messages).put("tools", JSONArray(toolsJson)))
    }

    /** A request with [prompt] and the JPEG pictures in [images] (base64), no tools: the model reads what they show. */
    fun lookBody(provider: Provider, model: String, prompt: String, images: List<String>): String {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        images.forEach {
            content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$it")))
        }
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        return keepNothing(provider, JSONObject().put("model", model).put("messages", messages))
    }

    private fun keepNothing(provider: Provider, o: JSONObject): String {
        when (provider) {
            Provider.Venice -> o.put("venice_parameters", JSONObject().put("include_venice_system_prompt", false))
            Provider.OpenRouter -> o.put("provider", JSONObject().put("zdr", true).put("data_collection", "deny"))
        }
        return o.toString()
    }

    private fun json(m: Msg): JSONObject {
        val o = JSONObject().put("role", m.role).put("content", m.text ?: JSONObject.NULL)
        if (m.calls.isNotEmpty()) {
            o.put(
                "tool_calls",
                JSONArray(
                    m.calls.map { c ->
                        JSONObject().put("id", c.id).put("type", "function")
                            .put("function", JSONObject().put("name", c.name).put("arguments", c.args))
                    },
                ),
            )
        }
        m.callId?.let { o.put("tool_call_id", it) }
        return o
    }

    private fun msgOf(o: JSONObject): Msg {
        val calls = o.optJSONArray("tool_calls")?.let { a ->
            (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                val f = c.optJSONObject("function") ?: JSONObject()
                Call(c.optString("id"), f.optString("name"), f.optString("arguments", "{}"))
            }
        }.orEmpty()
        val text = if (o.isNull("content")) null else o.optString("content")
        return Msg(o.optString("role", "assistant"), text, calls, o.optString("tool_call_id").ifEmpty { null })
    }

    /** The model's message in a chat completion, or one carrying the [Msg.error] the provider gave. */
    fun reply(raw: String): Msg {
        val o = runCatching { JSONObject(raw) }.getOrNull()
        val m = o?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        val error = o?.optJSONObject("error")?.optString("message")?.ifEmpty { null } ?: raw.take(ERROR_CHARS)
        return if (m != null) msgOf(m) else Msg("assistant", null, error = error)
    }

    /** What went wrong with the messages [added] by an ask: the last one's error, [EMPTY] when no words came, or null. */
    fun problem(added: List<Msg>): String? {
        val last = added.lastOrNull()
        return last?.error ?: EMPTY.takeIf { last?.role != "assistant" || last.text.isNullOrBlank() }
    }

    fun historyJson(h: List<Msg>): String = JSONArray(h.map(::json)).toString()

    fun historyOf(raw: String?): List<Msg> = runCatching {
        val a = JSONArray(raw.orEmpty())
        (0 until a.length()).map { msgOf(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    /** The models in a provider's model list that take tools; on Venice only the private ones. */
    fun models(provider: Provider, raw: String): List<Model> {
        val a = runCatching { JSONObject(raw).getJSONArray("data") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val m = a.getJSONObject(i)
            when (provider) {
                Provider.Venice -> {
                    val spec = m.optJSONObject("model_spec") ?: JSONObject()
                    val caps = spec.optJSONObject("capabilities") ?: JSONObject()
                    val ok = caps.optBoolean("supportsFunctionCalling") && spec.optString("privacy") == "private"
                    if (ok) Model(m.getString("id"), caps.optBoolean("supportsVision")) else null
                }
                Provider.OpenRouter -> {
                    val tools = has(m.optJSONArray("supported_parameters"), "tools")
                    val vision = has(m.optJSONObject("architecture")?.optJSONArray("input_modalities"), "image")
                    if (tools) Model(m.getString("id"), vision) else null
                }
            }
        }
    }

    private fun has(a: JSONArray?, value: String) = a != null && (0 until a.length()).any { a.optString(it) == value }

    /**
     * The intake a log_intake call names: its kind, its mg ([dose] for Elvanse when none is given, 0 otherwise), at
     * its time on its date (today when none). Null for an unknown kind, a bad time or one still to come after [now].
     */
    fun intakeOf(args: JSONObject, dose: Int, zone: ZoneId, now: Long): MedPlan.Intake? {
        val kind = MedPlan.Kind.entries.firstOrNull { it.name.equals(args.optString("kind"), ignoreCase = true) }
        val time = runCatching { LocalTime.parse(args.optString("time").padStart(TIME_CHARS, '0')) }.getOrNull()
        val date = args.optString("date").ifEmpty { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: java.time.Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        val at = time?.let { date.atTime(it).atZone(zone).toEpochSecond() }
        if (kind == null || at == null || at > now) return null
        val mg = when (kind) {
            MedPlan.Kind.Elvanse -> args.optInt("mg", dose).takeIf { it > 0 } ?: dose
            MedPlan.Kind.Caffeine -> args.optInt("mg", 0).coerceAtLeast(0)
            else -> 0
        }
        return MedPlan.Intake(at, kind, mg)
    }

    private const val ERROR_CHARS = 300

    /** The [Msg.error] of an answer when no model or key is set. */
    const val SETUP = "setup"

    /** The [problem] of an answer without words. */
    const val EMPTY = "empty"
    private const val TIME_CHARS = 5
}
