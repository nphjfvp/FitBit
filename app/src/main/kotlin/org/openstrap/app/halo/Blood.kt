package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Blood values from lab reports: what the coach's model reads off a photo, how they are kept, and their history by
 * name. A value is one number on one day; read again for the same day and name, the newer reading wins.
 */
object Blood {
    enum class Flag { Low, High }

    /** One value from a report: [low] and [high] are the lab's own range, when it gives one. */
    data class Value(
        val date: LocalDate,
        val name: String,
        val value: Double,
        val unit: String,
        val low: Double? = null,
        val high: Double? = null,
    ) {
        val flag: Flag?
            get() = when {
                low != null && value < low -> Flag.Low
                high != null && value > high -> Flag.High
                else -> null
            }
    }

    /** The values in a model's answer: the JSON object in it, fenced or not. Its date when it has one, else [today]. */
    fun read(answer: String, today: LocalDate): List<Value> {
        val o = objectIn(answer) ?: return emptyList()
        val date = dateOf(o.optString("date"), today) ?: today
        val a = o.optJSONArray("values") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { valueOf(it, date, today) } }
    }

    /** The JSON object in a model's answer, from its first brace to its last; null when there is none. */
    internal fun objectIn(answer: String): JSONObject? {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        return if (end > start && start >= 0) runCatching { JSONObject(answer.substring(start, end + 1)) }.getOrNull() else null
    }

    /** The value a log_blood call names, on its date (today when none); null without a name, a number or for a day to come. */
    fun valueOf(args: JSONObject, today: LocalDate): Value? {
        val raw = args.optString("date").ifEmpty { null }
        val date = if (raw == null) today else dateOf(raw, today) ?: return null
        return valueOf(args, date, today)
    }

    private fun valueOf(o: JSONObject, date: LocalDate, today: LocalDate): Value? {
        val name = o.optString("name").trim()
        val value = number(o.opt("value"))
        if (name.isEmpty() || value == null || date.isAfter(today)) return null
        return Value(date, name, value, o.optString("unit").trim(), number(o.opt("ref_low")), number(o.opt("ref_high")))
    }

    /** A number as a lab writes it: "45,5", "<0,5" or 4; null for "n.b." and the like. */
    internal fun number(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.replace(',', '.').trim().trimStart('<', '>', '=', ' ').toDoubleOrNull()
        else -> null
    }

    private val german = DateTimeFormatter.ofPattern("d.M.uuuu")

    internal fun dateOf(raw: String, today: LocalDate): LocalDate? {
        val d = runCatching { LocalDate.parse(raw.trim()) }.getOrNull() ?: runCatching { LocalDate.parse(raw.trim(), german) }.getOrNull()
        return d?.takeUnless { it.isAfter(today) }
    }

    /** [old] with [new] added, a new value replacing one of the same day and name; oldest first. */
    fun merge(old: List<Value>, new: List<Value>): List<Value> {
        fun key(v: Value) = v.date to v.name.lowercase()
        val replaced = new.map(::key).toSet()
        return (old.filter { key(it) !in replaced } + new).sortedWith(compareBy({ it.date }, { it.name.lowercase() }))
    }

    /** The values by name, case aside, each oldest first, the names in alphabetical order. */
    fun byName(values: List<Value>): List<List<Value>> =
        values.groupBy { it.name.lowercase() }.toSortedMap().values.map { g -> g.sortedBy { it.date } }

    fun format(values: List<Value>): String = JSONArray(
        values.map { v ->
            JSONObject().put("date", v.date.toString()).put("name", v.name).put("value", v.value).put("unit", v.unit)
                .put("ref_low", v.low ?: JSONObject.NULL).put("ref_high", v.high ?: JSONObject.NULL)
        },
    ).toString()

    fun parse(raw: String?): List<Value> = runCatching {
        val a = JSONArray(raw.orEmpty())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val date = LocalDate.parse(o.getString("date"))
            val value = number(o.opt("value")) ?: return@mapNotNull null
            Value(date, o.getString("name"), value, o.optString("unit"), number(o.opt("ref_low")), number(o.opt("ref_high")))
        }
    }.getOrDefault(emptyList())
}
