package org.openstrap.app.halo

import org.json.JSONObject
import java.time.LocalDate

/**
 * Which muscles an exercise trains, read from its name (German or English) unless the user picked one, and how many
 * working sets each muscle got. A set counts one for its main muscle and half for one that helps, as reviews of weekly
 * volume count them (Pelland 2024). About [WEEKLY_SETS] a week and muscle build more than fewer do (Schoenfeld 2017).
 */
object Muscles {
    enum class Muscle { Chest, Back, Shoulders, Biceps, Triceps, Quads, Hamstrings, Glutes, Calves, Core }

    data class Trained(val main: Muscle, val also: Set<Muscle> = emptySet())

    const val WEEKLY_SETS = 10
    private const val WEEK_DAYS = 7L
    private const val HELPS = 0.5

    /** The first one found in a name decides, so the special names stand before the ordinary ones they contain. */
    private val RULES: List<Pair<Regex, Trained>> = listOf(
        "beinbeug|beincurl|leg curl|nordic" to Trained(Muscle.Hamstrings),
        "rumän|romanian|gestrecktes kreuz|\\brdl\\b" to Trained(Muscle.Hamstrings, setOf(Muscle.Glutes, Muscle.Back)),
        "kreuzheb|deadlift|rückenstreck|hyperext|good ?morning" to Trained(Muscle.Back, setOf(Muscle.Glutes, Muscle.Hamstrings)),
        "hip.?thrust|glute|gesäß|adduk|abduk|adduct|abduct" to Trained(Muscle.Glutes),
        "waden|calf|calves" to Trained(Muscle.Calves),
        "beinstreck|leg extension" to Trained(Muscle.Quads),
        "beinpresse|leg press|kniebeug|squat|ausfallschritt|lunge|hackenschmidt|step.?up" to Trained(Muscle.Quads, setOf(Muscle.Glutes)),
        "enges bank|close.grip" to Trained(Muscle.Triceps, setOf(Muscle.Chest)),
        "trizeps|triceps|french press|skull|pushdown" to Trained(Muscle.Triceps),
        "curl|bizeps|biceps" to Trained(Muscle.Biceps),
        "reverse.(butterfly|fl)|face.?pull|hintere schulter|rear delt|aufrechtes rud|upright row" to
            Trained(Muscle.Shoulders, setOf(Muscle.Back)),
        "schulterdr|schulterpresse|overhead press|shoulder press|military|arnold" to Trained(Muscle.Shoulders, setOf(Muscle.Triceps)),
        "seitheb|frontheb|lateral raise|front raise|schulter" to Trained(Muscle.Shoulders),
        "klimmz|pull.?up|chin.?up|lat.?zug|latzieh|lat pull|ruder|\\brow" to Trained(Muscle.Back, setOf(Muscle.Biceps)),
        "überz|pull.?over|shrug|nacken" to Trained(Muscle.Back),
        "butterfly|fliegende|\\bfly|cable cross" to Trained(Muscle.Chest),
        "dips|bankdr|schrägbank|brust|liegest|push.?up|bench|chest" to Trained(Muscle.Chest, setOf(Muscle.Triceps, Muscle.Shoulders)),
        "crunch|sit.?up|beinheb|leg raise|twist|plank|unterarmst|bauch|ab wheel|\\bcore" to Trained(Muscle.Core),
    ).map { (words, t) -> Regex(words) to t }

    /** What [name] trains: the muscle the user picked for it ([own], by name in lower case), else by its words, else null. */
    fun trained(name: String, own: Map<String, Muscle> = emptyMap()): Trained? {
        val key = name.trim().lowercase()
        val read = RULES.firstOrNull { it.first.containsMatchIn(key) }?.second
        val picked = own[key] ?: return read
        return if (read?.main == picked) read else Trained(picked)
    }

    /** What a week is counted in: an exercise's working sets, or their effective reps ([Lifts.effective]) as far as known. */
    val SETS: (Lifts.Exercise) -> Int = { Lifts.working(it).size }
    val EFFECTIVE: (Lifts.Exercise) -> Int = { e -> e.lifts.sumOf { Lifts.effective(it) ?: 0 } }

    /** What each muscle got in the workouts of [days], by [count]. */
    fun sets(
        history: List<Lifts.Workout>, days: ClosedRange<LocalDate>, own: Map<String, Muscle> = emptyMap(),
        count: (Lifts.Exercise) -> Int = SETS,
    ): Map<Muscle, Double> {
        val sums = Muscle.entries.associateWith { 0.0 }.toMutableMap()
        for (e in history.filter { it.date in days }.flatMap { it.exercises }) {
            val t = trained(e.name, own) ?: continue
            val sets = count(e)
            sums.merge(t.main, sets.toDouble(), Double::plus)
            t.also.forEach { sums.merge(it, sets * HELPS, Double::plus) }
        }
        return sums
    }

    /** [sets] a week, over the [weeks] up to [today]. */
    fun weekly(
        history: List<Lifts.Workout>, today: LocalDate, weeks: Int, own: Map<String, Muscle> = emptyMap(),
        count: (Lifts.Exercise) -> Int = SETS,
    ): Map<Muscle, Double> =
        sets(history, today.minusDays(weeks * WEEK_DAYS - 1)..today, own, count).mapValues { it.value / weeks }

    /** The muscles with under half of [WEEKLY_SETS] in [weekly], the fewest sets first. */
    fun short(weekly: Map<Muscle, Double>): List<Muscle> =
        weekly.entries.filter { it.value < WEEKLY_SETS / 2.0 }.sortedBy { it.value }.map { it.key }

    /** The picks as stored: the exercise's name in lower case to the muscle's. */
    fun format(own: Map<String, Muscle>): String = JSONObject(own.mapValues { it.value.name }).toString()

    fun parse(raw: String?): Map<String, Muscle> {
        val o = runCatching { JSONObject(raw.orEmpty()) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().mapNotNull { k -> Muscle.entries.firstOrNull { it.name == o.optString(k) }?.let { k to it } }.toMap()
    }
}
