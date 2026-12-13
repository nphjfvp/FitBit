package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The gym log: workouts of exercises of sets (warm-up, normal or to failure, kg by reps), the records a set sets, the
 * next weight to try, and each exercise's progress. Warm-ups never count towards records, advice or progress.
 */
@Suppress("TooManyFunctions") // The log's model, its reading and its format, small and kept together.
object Lifts {
    enum class Kind { Warmup, Normal, Failure }

    /** One set: [kg] by [reps], done [at] (epoch second, 0 when not known, as for an import). */
    data class Lift(val kind: Kind, val kg: Double, val reps: Int, val at: Long = 0)

    data class Exercise(val name: String, val lifts: List<Lift>)

    /** A workout begun at [start] (epoch second; for an import, its date's), [end] once it's done. */
    data class Workout(val start: Long, val date: LocalDate, val exercises: List<Exercise>, val end: Long? = null)

    enum class Record { Volume, OneRm, Weight }

    enum class Move { Up, Reps, Same, Down }

    /** Why the advice is what it is: the top of the reps reached, still in range, too few, a short night before, tired today. */
    enum class Why { TopReps, InRange, Failed, OffDay, Tired }

    /** Next time: [kg] for [reps] in the first working set. */
    data class Advice(val move: Move, val kg: Double, val reps: Int, val why: Why)

    /** One workout's best estimated one-rep max, heaviest working weight and working volume (kg times reps) of an exercise. */
    data class Point(val date: LocalDate, val oneRm: Double, val topKg: Double, val volume: Double)

    /** [exercises] with [e] added: its sets after those of the same name, else as the last exercise. */
    fun add(exercises: List<Exercise>, e: Exercise): List<Exercise> {
        val i = exercises.indexOfLast { key(it.name) == key(e.name) }
        return if (i < 0) exercises + e else exercises.toMutableList().also { it[i] = it[i].copy(lifts = it[i].lifts + e.lifts) }
    }

    /** Epley's estimate of the one-rep max. */
    fun oneRm(kg: Double, reps: Int): Double = if (reps <= 1) kg else kg * (1 + reps / EPLEY)

    private fun working(e: Exercise) = e.lifts.filter { it.kind != Kind.Warmup }

    private fun key(name: String) = name.trim().lowercase()

    private fun ordered(h: List<Workout>) = h.sortedWith(compareBy({ it.date }, { it.start }))

    private fun before(a: Workout, b: Workout) = a.date < b.date || a.date == b.date && a.start < b.start

    /**
     * The records each set of [w] sets, by (exercise, set) index: more weight, a higher estimated max or more kg times
     * reps than any working set of that exercise before, in [history] or earlier in [w]. An exercise's first time sets none.
     */
    fun records(history: List<Workout>, w: Workout): Map<Pair<Int, Int>, Set<Record>> {
        val earlier = history.filter { before(it, w) }
        val out = mutableMapOf<Pair<Int, Int>, Set<Record>>()
        w.exercises.forEachIndexed { i, e ->
            val past = earlier.flatMap { h -> h.exercises.filter { key(it.name) == key(e.name) }.flatMap(::working) }
            if (past.isEmpty()) return@forEachIndexed
            var weight = past.maxOf { it.kg }
            var max = past.maxOf { oneRm(it.kg, it.reps) }
            var volume = past.maxOf { it.kg * it.reps }
            e.lifts.forEachIndexed { j, l ->
                if (l.kind == Kind.Warmup) return@forEachIndexed
                val set = buildSet {
                    if (l.kg > weight) add(Record.Weight)
                    if (oneRm(l.kg, l.reps) > max) add(Record.OneRm)
                    if (l.kg * l.reps > volume) add(Record.Volume)
                }
                if (set.isNotEmpty()) out[i to j] = set
                weight = maxOf(weight, l.kg)
                max = maxOf(max, oneRm(l.kg, l.reps))
                volume = maxOf(volume, l.kg * l.reps)
            }
        }
        return out
    }

    /**
     * The weight to try next for [name], by double progression on the last time's first set at its top weight: at
     * [REP_TOP] reps or more, about 5 % more; from [REP_LOW], one more rep; under it, 10 % less, unless the night before
     * that workout ([sleptBefore], hours by date) was short, when it was an off day. A short night ([sleptToday], hours)
     * or a low [readiness] today holds the weight instead of adding. Null when [name] was never done.
     */
    fun advice(history: List<Workout>, name: String, sleptBefore: Map<LocalDate, Double>, sleptToday: Double?, readiness: Int?): Advice? {
        val last = ordered(history).lastOrNull { w -> w.exercises.any { key(it.name) == key(name) && working(it).isNotEmpty() } }
            ?: return null
        val sets = last.exercises.filter { key(it.name) == key(name) }.flatMap(::working)
        val top = sets.maxOf { it.kg }
        val reps = sets.first { it.kg == top }.reps
        val tired = (sleptToday != null && sleptToday < SHORT_NIGHT_H) || (readiness != null && readiness < LOW_READINESS)
        return when {
            reps >= REP_TOP && tired -> Advice(Move.Same, top, reps, Why.Tired)
            reps >= REP_TOP -> {
                val kg = maxOf(plates(top * UP), top + STEP_KG)
                Advice(Move.Up, kg, (reps - UP_REPS_DROP).coerceAtLeast(REP_LOW), Why.TopReps)
            }
            reps >= REP_LOW -> Advice(Move.Reps, top, reps + 1, Why.InRange)
            (sleptBefore[last.date] ?: Double.MAX_VALUE) < SHORT_NIGHT_H -> Advice(Move.Same, top, REP_LOW, Why.OffDay)
            else -> Advice(Move.Down, plates(top * DOWN), DOWN_REPS, Why.Failed)
        }
    }

    /** To the nearest [STEP_KG]. */
    private fun plates(kg: Double) = (kg / STEP_KG).roundToInt() * STEP_KG

    /** [name]'s progress, a point a workout, oldest first. */
    fun progress(history: List<Workout>, name: String): List<Point> = ordered(history).mapNotNull { w ->
        val sets = w.exercises.filter { key(it.name) == key(name) }.flatMap(::working)
        if (sets.isEmpty()) null
        else Point(w.date, sets.maxOf { oneRm(it.kg, it.reps) }, sets.maxOf { it.kg }, sets.sumOf { it.kg * it.reps })
    }

    /** Every exercise's name, the most recently done first, once each. */
    fun names(history: List<Workout>): List<String> =
        ordered(history).asReversed().flatMap { w -> w.exercises.map { it.name } }.distinctBy(::key)

    /** The workout in a model's answer about screenshots, its date when it has one (else [today]); null when none. */
    fun read(answer: String, today: LocalDate): Workout? {
        val o = Blood.objectIn(answer) ?: return null
        val date = Blood.dateOf(o.optString("date"), today) ?: today
        val a = o.optJSONArray("exercises") ?: JSONArray()
        val exercises = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::exerciseOf) }
        return if (exercises.isEmpty()) null else Workout(date.toEpochDay() * DAY_S, date, exercises)
    }

    /** An exercise as the model writes one: its name and sets, each with a type (W, F or a number), kg and reps. */
    fun exerciseOf(o: JSONObject): Exercise? {
        val name = o.optString("name").trim()
        val a = o.optJSONArray("sets") ?: JSONArray()
        val lifts = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::liftOf) }
        return if (name.isEmpty() || lifts.isEmpty()) null else Exercise(name, lifts)
    }

    private fun liftOf(o: JSONObject): Lift? {
        val kg = Blood.number(o.opt("kg"))?.takeIf { it >= 0 }
        val reps = Blood.number(o.opt("reps"))?.roundToInt()?.takeIf { it > 0 }
        if (kg == null || reps == null) return null
        val kind = when (o.optString("type").trim().uppercase().take(1)) {
            "W" -> Kind.Warmup
            "F" -> Kind.Failure
            else -> Kind.Normal
        }
        return Lift(kind, kg, reps, o.optLong("at"))
    }

    fun format(workouts: List<Workout>): String = JSONArray(
        workouts.map { w ->
            JSONObject().put("start", w.start).put("date", w.date.toString()).put("end", w.end ?: JSONObject.NULL).put(
                "exercises",
                JSONArray(
                    w.exercises.map { e ->
                        JSONObject().put("name", e.name).put(
                            "sets",
                            JSONArray(e.lifts.map(::liftJson)),
                        )
                    },
                ),
            )
        },
    ).toString()

    private fun liftJson(l: Lift) = JSONObject().put("type", l.kind.name).put("kg", l.kg).put("reps", l.reps).put("at", l.at)

    fun parse(raw: String?): List<Workout> = runCatching {
        val a = JSONArray(raw.orEmpty())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ex = o.getJSONArray("exercises")
            Workout(
                o.getLong("start"), LocalDate.parse(o.getString("date")),
                (0 until ex.length()).mapNotNull { exerciseOf(ex.getJSONObject(it)) },
                if (o.isNull("end")) null else o.getLong("end"),
            )
        }
    }.getOrDefault(emptyList())

    const val REP_TOP = 12
    const val REP_LOW = 6
    private const val DOWN_REPS = 8
    private const val UP_REPS_DROP = 3
    private const val STEP_KG = 2.5
    private const val UP = 1.05
    private const val DOWN = 0.9
    private const val SHORT_NIGHT_H = 6.0
    private const val LOW_READINESS = 35
    private const val EPLEY = 30.0
    private const val DAY_S = 86_400L
}
