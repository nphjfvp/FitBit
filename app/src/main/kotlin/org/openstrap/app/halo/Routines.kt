package org.openstrap.app.halo

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** The routines: workouts planned ahead, each exercise with its sets, reps and rest ([Lifts.Plan]). */
object Routines {
    /** A routine made at [id] (epoch second), its exercises without sets. */
    data class Routine(val id: Long, val name: String, val exercises: List<Lifts.Exercise>)

    private const val SETS = 3
    private const val REPS = 10
    private const val REST_ROUND = 15
    /** Longer than this between two sets is a chat, no rest. */
    private const val REST_MOST = 600L

    /** [e]'s plan, or one like its sets: as many, the first one's reps and their middle rest, else [rest] seconds. */
    fun plan(e: Lifts.Exercise?, rest: Int): Lifts.Plan {
        val sets = e?.let(Lifts::working).orEmpty()
        val pauses = sets.zipWithNext { a, b -> if (a.at > 0) b.at - a.at else 0 }.filter { it in 1..REST_MOST }.sorted()
        val usual = pauses.getOrNull(pauses.size / 2)?.let { (it / REST_ROUND.toDouble()).roundToInt() * REST_ROUND }
        return e?.plan ?: if (sets.isEmpty()) Lifts.Plan(SETS, REPS, rest) else Lifts.Plan(sets.size, sets.first().reps, usual ?: rest)
    }

    /** The exercises of [w] as a routine's. */
    fun of(w: Lifts.Workout, rest: Int): List<Lifts.Exercise> = w.exercises.map { Lifts.Exercise(it.name, emptyList(), plan(it, rest)) }

    /** The exercise of [w] trained last, before the first set the one at the top. */
    fun last(w: Lifts.Workout): Lifts.Exercise? =
        w.exercises.filter { it.lifts.isNotEmpty() }.maxByOrNull { e -> e.lifts.maxOf { it.at } } ?: w.exercises.firstOrNull()

    /** The exercise of [w] to do next: the last one trained while it has sets left, then the next one that has. */
    fun current(w: Lifts.Workout): Lifts.Exercise? {
        val last = last(w)
        val at = w.exercises.indexOf(last).coerceAtLeast(0)
        return (w.exercises.drop(at) + w.exercises.take(at)).firstOrNull(::open) ?: last
    }

    /** Whether [e] has sets left; without a plan nobody knows, so yes. */
    fun open(e: Lifts.Exercise): Boolean = e.plan == null || Lifts.working(e).size < e.plan.sets

    /** Seconds of rest after a set of [e]: its own, else the [usual] ones. */
    fun rest(e: Lifts.Exercise?, usual: Int): Int = e?.plan?.rest ?: usual

    /** [w] with [seconds] of rest after the exercise trained last; null when that has no plan. */
    fun rested(w: Lifts.Workout, seconds: Int): Lifts.Workout? {
        val e = last(w)
        val plan = e?.plan ?: return null
        return w.copy(exercises = w.exercises.map { if (it == e) it.copy(plan = plan.copy(rest = seconds)) else it })
    }

    /** [r] with the exercise [name] one place further up. */
    fun up(r: Routine, name: String): Routine {
        val i = r.exercises.indexOfFirst { it.name.equals(name, ignoreCase = true) }
        return if (i < 1) r else r.copy(exercises = r.exercises.toMutableList().apply { add(i - 1, removeAt(i)) })
    }

    fun format(all: List<Routine>): String = JSONArray(
        all.map { r -> JSONObject().put("id", r.id).put("name", r.name).put("exercises", JSONArray(r.exercises.map(Lifts::exerciseJson))) },
    ).toString()

    /** The routines as stored; one that can't be read is left out alone. */
    fun parse(raw: String?): List<Routine> =
        Lifts.objects(runCatching { JSONArray(raw.orEmpty()) }.getOrDefault(JSONArray())).mapNotNull { o ->
            runCatching {
                Routine(
                    o.getLong("id"), o.getString("name"),
                    Lifts.objects(o.getJSONArray("exercises")).mapNotNull(Lifts::named).fold(emptyList(), Lifts::add),
                )
            }.getOrNull()
        }
}
