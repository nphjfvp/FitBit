package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The diary: how a day was and what happened on it, a few taps a day, and what tends to go with it. A day's sleep and
 * night values are those of the night after it. It compares days, which never shows a cause.
 */
object Diary {
    /** One [day]: how it was (1 to 5) and each question answered with yes or no; no answers when none was given. */
    data class Entry(val day: LocalDate, val mood: Int? = null, val answers: Map<String, Boolean> = emptyMap()) {
        val yes: List<String> get() = answers.filterValues { it }.keys.toList()

        /** Every question was answered with no. */
        val nothing: Boolean get() = answers.isNotEmpty() && yes.isEmpty()
    }

    /** What the app knows without being told. */
    enum class Known { Training, Steps, LateCoffee }

    enum class Measure { Mood, Sleep, Pulse, Hrv }

    /** A measure's mean on the days [with] something and [without] it; [clear] when they differ by more than they scatter. */
    data class Effect(val measure: Measure, val with: Double, val without: Double, val clear: Boolean, val weight: Double)

    /** What goes with [tag], from so many days with ([yes]) and without it ([no]); no effects while either is too few. */
    data class Finding(val tag: String, val yes: Int, val no: Int, val effects: List<Effect>)

    /** Fewest days with something and without it to compare. */
    const val LEAST = 5

    /** So many standard errors apart count as clear: strict, as a dozen things and four measures are compared at once. */
    private const val CLEAR = 3.0

    /** The [log] with [day]'s mood set, or taken back with null. */
    fun mood(log: List<Entry>, day: LocalDate, mood: Int?): List<Entry> = edit(log, day) { it.copy(mood = mood) }

    /**
     * The [log] with [day]'s answer to [tag] turned round. With one yes the other [tags] shown are a no; without any
     * the day is unanswered again, as a slip isn't a day without.
     */
    fun toggle(log: List<Entry>, day: LocalDate, tags: List<String>, tag: String): List<Entry> = edit(log, day) { e ->
        val answers = tags.associateWith { false } + e.answers + (tag to (e.answers[tag] != true))
        e.copy(answers = if (answers.values.any { it }) answers else emptyMap())
    }

    /** The [log] with none of the [tags] on [day], or with that taken back. */
    fun nothing(log: List<Entry>, day: LocalDate, tags: List<String>): List<Entry> = edit(log, day) { e ->
        e.copy(answers = if (e.nothing) emptyMap() else (tags + e.answers.keys).associateWith { false })
    }

    private fun edit(log: List<Entry>, day: LocalDate, change: (Entry) -> Entry): List<Entry> {
        val new = change(log.firstOrNull { it.day == day } ?: Entry(day))
        val kept = new.takeIf { it.mood != null || it.answers.isNotEmpty() }
        return (log.filter { it.day != day } + listOfNotNull(kept)).sortedBy { it.day }
    }

    /**
     * What is known of each day up to [today]: whether it's among the [trained] ones, from the first of them on; whether
     * its [steps] reached the [goal]; and, on days with a coffee logged, whether one came too late for the night after.
     * Today is no "no" yet.
     */
    // One parameter for each place it's known from.
    @Suppress("LongParameterList")
    fun known(
        today: LocalDate,
        trained: Set<LocalDate>,
        steps: Map<LocalDate, Int>,
        goal: Int,
        intakes: List<MedPlan.Intake>,
        nights: List<Morning.Night>,
    ): Map<Known, Map<LocalDate, Boolean>> {
        val training = generateSequence(trained.minOrNull()) { it.plusDays(1) }.takeWhile { it <= today }.associateWith { it in trained }
        val coffee = intakes.filter { it.kind == MedPlan.Kind.Caffeine }.map { it.at }
        val late = nights.mapNotNull { n ->
            val last = coffee.filter { it < n.start && it > n.start - DAY_S }.maxOrNull()
            last?.let { n.date.minusDays(1) to (it > n.start - MedPlan.CAFFEINE_STOP_S) }
        }.toMap()
        return mapOf(Known.Training to training, Known.Steps to steps.mapValues { it.value >= goal }, Known.LateCoffee to late)
            .mapValues { (_, days) -> days.filter { it.value || it.key < today } }
    }

    /** Each measure by the day it belongs to. */
    fun values(log: List<Entry>, nights: List<Morning.Night>): Map<Measure, Map<LocalDate, Double>> {
        fun after(value: (Morning.Night) -> Double?) = nights.mapNotNull { n -> value(n)?.let { n.date.minusDays(1) to it } }.toMap()
        return mapOf(
            Measure.Mood to log.mapNotNull { e -> e.mood?.let { e.day to it.toDouble() } }.toMap(),
            Measure.Sleep to after { it.asleep.toDouble() },
            Measure.Pulse to after { it.rhr?.toDouble() },
            Measure.Hrv to after { it.hrv?.toDouble() },
        )
    }

    /** What goes with each of the [answers], the clearest first. */
    fun findings(answers: Map<String, Map<LocalDate, Boolean>>, values: Map<Measure, Map<LocalDate, Double>>): List<Finding> =
        answers.map { (tag, days) ->
            val split = values.mapValues { (_, of) ->
                val (yes, no) = days.filterKeys { it in of }.entries.partition { it.value }
                yes.map { of.getValue(it.key) } to no.map { of.getValue(it.key) }
            }
            val most = split.values.maxByOrNull { (yes, no) -> minOf(yes.size, no.size) * days.size + yes.size + no.size }
            val effects = split.filterValues { (yes, no) -> minOf(yes.size, no.size) >= LEAST }
                .map { (m, s) -> effect(m, s.first, s.second) }
            Finding(tag, most?.first?.size ?: 0, most?.second?.size ?: 0, effects)
        }.sortedWith(
            compareByDescending<Finding> { f -> f.effects.maxOfOrNull { if (it.clear) it.weight else 0.0 } ?: -1.0 }
                .thenByDescending { minOf(it.yes, it.no) },
        )

    private fun effect(measure: Measure, yes: List<Double>, no: List<Double>): Effect {
        val apart = abs(yes.average() - no.average())
        val error = sqrt(variance(yes) / yes.size + variance(no) / no.size)
        return Effect(measure, yes.average(), no.average(), apart > CLEAR * error, if (error > 0) apart / error else apart)
    }

    private fun variance(v: List<Double>): Double = v.average().let { mean -> v.sumOf { (it - mean) * (it - mean) } / (v.size - 1) }

    fun format(log: List<Entry>): String = JSONArray(
        log.map { e ->
            JSONObject().put("day", e.day.toString()).put("mood", e.mood).put("answers", JSONObject(e.answers))
        },
    ).toString()

    /** The entries as stored; one that can't be read is left out alone. */
    fun parse(raw: String?): List<Entry> =
        Lifts.objects(runCatching { JSONArray(raw.orEmpty()) }.getOrDefault(JSONArray())).mapNotNull { o ->
            runCatching {
                val answers = o.getJSONObject("answers")
                Entry(
                    LocalDate.parse(o.getString("day")), o.optInt("mood").takeIf { it > 0 },
                    answers.keys().asSequence().associateWith(answers::getBoolean),
                )
            }.getOrNull()
        }

    private const val DAY_S = 86_400L
}
