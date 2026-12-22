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

    /**
     * One set: [kg] by [reps], done [at] (epoch second, 0 when not known, as for an import), with [rir] reps still left in
     * it (reps in reserve), null when not said.
     */
    data class Lift(val kind: Kind, val kg: Double, val reps: Int, val at: Long = 0, val rir: Int? = null)

    /** What a routine asks of an exercise: working [sets] of up to [reps], with [rest] seconds after each. */
    data class Plan(val sets: Int, val reps: Int, val rest: Int)

    data class Exercise(val name: String, val lifts: List<Lift>, val plan: Plan? = null)

    /** A workout begun at [start] (epoch second; for an import, its date's), [end] once it's done, with the user's [note]. */
    data class Workout(
        val start: Long,
        val date: LocalDate,
        val exercises: List<Exercise>,
        val end: Long? = null,
        val note: String = "",
    )

    /** How much was done: the [workouts] with a working set, their working [sets] and the [kg] moved (kg times reps). */
    data class Tally(val workouts: Int, val sets: Int, val kg: Double)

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

    /**
     * [all] with the import [w] added. An import only knows its day, so one of a day that has one already begins a second
     * later rather than replace it; the very same workout read again changes nothing.
     */
    fun place(all: List<Workout>, w: Workout): List<Workout> {
        if (all.any { it.date == w.date && it.exercises == w.exercises }) return all
        val taken = all.map { it.start }.toSet()
        val start = generateSequence(w.start) { it + 1 }.first { it !in taken }
        return (all + w.copy(start = start, end = w.end?.plus(start - w.start))).sortedBy { it.start }
    }

    /** [history] with [from] called [to] everywhere, its sets joined to an exercise already called so. */
    fun rename(history: List<Workout>, from: String, to: String): List<Workout> {
        val name = to.trim()
        if (name.isEmpty()) return history
        return history.map { w ->
            if (w.exercises.none { key(it.name) == key(from) }) return@map w
            val named = w.exercises.map { if (key(it.name) == key(from)) it.copy(name = name) else it }
            w.copy(exercises = named.fold(emptyList(), ::add))
        }
    }

    /** The newest workout with a working set of [name], from those begun before [before]. */
    fun lastTime(history: List<Workout>, name: String, before: Workout): Workout? =
        ordered(history).lastOrNull { w -> before(w, before) && w.exercises.any { key(it.name) == key(name) && working(it).isNotEmpty() } }

    /** The finished workouts to do again: the newest of each different set of exercises, newest first. */
    fun again(history: List<Workout>): List<Workout> = ordered(history).asReversed()
        .filter { it.end != null && it.exercises.isNotEmpty() }
        .distinctBy { w -> w.exercises.map { key(it.name) }.toSet() }

    /**
     * [w] as it's kept once done [now] (epoch second): without exercises that got no set, null when none did. One nobody
     * ended for [FORGOTTEN_S] after its last set ended with that set.
     */
    fun finished(w: Workout, now: Long): Workout? {
        val done = w.exercises.filter { it.lifts.isNotEmpty() }
        val last = done.flatMap { it.lifts }.maxOfOrNull { it.at } ?: return null
        return w.copy(exercises = done, end = if (last > 0 && now - last > FORGOTTEN_S) last else now)
    }

    /** What was done on [days]. */
    fun tally(history: List<Workout>, days: ClosedRange<LocalDate>): Tally {
        val sets = history.filter { it.date in days }.map { w -> w.exercises.flatMap(::working) }.filter { it.isNotEmpty() }
        return Tally(sets.size, sets.sumOf { it.size }, sets.sumOf { s -> s.sumOf { it.kg * it.reps } })
    }

    /** Epley's estimate of the one-rep max. */
    fun oneRm(kg: Double, reps: Int): Double = if (reps <= 1) kg else kg * (1 + reps / EPLEY)

    /**
     * The effective reps of a set: how many of its reps were among the last [EFFECTIVE] before failure, the ones thought
     * to build the most muscle. Null when the reps left weren't said.
     */
    // shortcut: a model, not a measurement, and sets under about a third of the one-rep max count like any other.
    fun effective(l: Lift): Int? = when (l.kind) {
        Kind.Warmup -> 0
        Kind.Failure -> minOf(l.reps, EFFECTIVE)
        Kind.Normal -> l.rir?.let { minOf(l.reps, (EFFECTIVE - it).coerceAtLeast(0)) }
    }

    internal fun working(e: Exercise) = e.lifts.filter { it.kind != Kind.Warmup }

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
     * or a low [readiness] today holds the weight instead of adding. The workout under way isn't the last time. A plan for
     * [name] in its newest workout puts its own reps in place of [REP_TOP], and [REP_LOW] two thirds of them. Null when
     * [name] was never done.
     */
    fun advice(history: List<Workout>, name: String, sleptBefore: Map<LocalDate, Double>, sleptToday: Double?, readiness: Int?): Advice? {
        val last = ordered(history)
            .lastOrNull { w -> w.end != null && w.exercises.any { key(it.name) == key(name) && working(it).isNotEmpty() } } ?: return null
        val sets = last.exercises.filter { key(it.name) == key(name) }.flatMap(::working)
        val top = sets.maxOf { it.kg }
        val reps = sets.first { it.kg == top }.reps
        val plan = ordered(history).asReversed().firstNotNullOfOrNull { w -> w.exercises.firstOrNull { key(it.name) == key(name) } }?.plan
        val high = plan?.reps ?: REP_TOP
        val low = if (plan == null) REP_LOW else high - high / LOW_SHARE
        val tired = (sleptToday != null && sleptToday < SHORT_NIGHT_H) || (readiness != null && readiness < LOW_READINESS)
        return when {
            reps >= high && tired -> Advice(Move.Same, top, reps, Why.Tired)
            reps >= high -> {
                val kg = maxOf(plates(top * UP), top + STEP_KG)
                Advice(Move.Up, kg, (reps - UP_REPS_DROP).coerceAtLeast(low).coerceAtMost(plan?.reps ?: reps), Why.TopReps)
            }
            reps >= low -> Advice(Move.Reps, top, reps + 1, Why.InRange)
            (sleptBefore[last.date] ?: Double.MAX_VALUE) < SHORT_NIGHT_H -> Advice(Move.Same, top, low, Why.OffDay)
            else -> Advice(Move.Down, plates(top * DOWN), plan?.reps ?: DOWN_REPS, Why.Failed)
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
        val exercises = objects(a).mapNotNull(::exerciseOf).fold(emptyList(), ::add)
        return if (exercises.isEmpty()) null else Workout(date.toEpochDay() * DAY_S, date, exercises)
    }

    /** An exercise as the model writes one: its name and sets, each with a type (W, F or a number), kg and reps. */
    fun exerciseOf(o: JSONObject): Exercise? = named(o)?.takeIf { it.lifts.isNotEmpty() }

    /** As [exerciseOf], but one just added to a workout or a routine has no set yet. */
    internal fun named(o: JSONObject): Exercise? {
        val name = o.optString("name").trim()
        val plan = o.optJSONObject("plan")?.let { p ->
            val sets = p.optInt("sets")
            val reps = p.optInt("reps")
            if (sets > 0 && reps > 0) Plan(sets, reps, p.optInt("rest").coerceAtLeast(0)) else null
        }
        return if (name.isEmpty()) null
        else Exercise(name, objects(o.optJSONArray("sets") ?: JSONArray()).mapNotNull(::liftOf), plan)
    }

    internal fun objects(a: JSONArray): List<JSONObject> = (0 until a.length()).mapNotNull(a::optJSONObject)

    private fun liftOf(o: JSONObject): Lift? {
        val kg = Blood.number(o.opt("kg"))?.takeIf { it >= 0 }
        val reps = Blood.number(o.opt("reps"))?.roundToInt()?.takeIf { it > 0 }
        if (kg == null || reps == null) return null
        val kind = when (o.optString("type").trim().uppercase().take(1)) {
            "W" -> Kind.Warmup
            "F" -> Kind.Failure
            else -> Kind.Normal
        }
        return Lift(kind, kg, reps, o.optLong("at"), Blood.number(o.opt("rir"))?.roundToInt()?.takeIf { it >= 0 })
    }

    fun format(workouts: List<Workout>): String = JSONArray(
        workouts.map { w ->
            JSONObject().put("start", w.start).put("date", w.date.toString()).put("end", w.end ?: JSONObject.NULL).put("note", w.note).put(
                "exercises",
                JSONArray(w.exercises.map(::exerciseJson)),
            )
        },
    ).toString()

    internal fun exerciseJson(e: Exercise): JSONObject = JSONObject().put("name", e.name).put("sets", JSONArray(e.lifts.map(::liftJson)))
        .putOpt("plan", e.plan?.let { JSONObject().put("sets", it.sets).put("reps", it.reps).put("rest", it.rest) })

    private fun liftJson(l: Lift) =
        JSONObject().put("type", l.kind.name).put("kg", l.kg).put("reps", l.reps).put("at", l.at).putOpt("rir", l.rir)

    /** The log as stored. A workout that can't be read is left out alone, so it never empties the rest. */
    fun parse(raw: String?): List<Workout> =
        objects(runCatching { JSONArray(raw.orEmpty()) }.getOrDefault(JSONArray())).mapNotNull { o ->
            runCatching {
                Workout(
                    o.getLong("start"), LocalDate.parse(o.getString("date")),
                    // One entry a name: the page and its actions go by it.
                    objects(o.getJSONArray("exercises")).mapNotNull(::named).fold(emptyList(), ::add),
                    if (o.isNull("end")) null else o.getLong("end"), o.optString("note"),
                )
            }.getOrNull()
        }

    const val REP_TOP = 12
    const val REP_LOW = 6
    /** The reps before failure that count as effective. */
    const val EFFECTIVE = 5
    private const val LOW_SHARE = 3
    private const val DOWN_REPS = 8
    private const val UP_REPS_DROP = 3
    private const val STEP_KG = 2.5
    private const val UP = 1.05
    private const val DOWN = 0.9
    private const val SHORT_NIGHT_H = 6.0
    private const val LOW_READINESS = 35
    private const val EPLEY = 30.0
    private const val DAY_S = 86_400L
    private const val FORGOTTEN_S = 3_600L
}
