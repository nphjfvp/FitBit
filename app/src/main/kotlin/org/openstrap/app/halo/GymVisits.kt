package org.openstrap.app.halo

/** Workouts found in time spent at the gym. Pure Kotlin. */
object GymVisits {
    const val MIN_MINUTES = 10
    private const val MINUTE = 60L

    /**
     * For each visit ([visits], epoch seconds; an open one ends at Long.MAX_VALUE), the stretch from its first to its last
     * minute at or over [threshold] in [minuteHr], when at least [MIN_MINUTES] minutes are. Minutes in [busy] (sleep,
     * saved workouts) don't count, and a stretch that would overlap one is dropped, since it can't be saved over it.
     */
    fun workouts(visits: List<LongRange>, minuteHr: List<Pair<Long, Int>>, threshold: Int, busy: List<LongRange>): List<LongRange> =
        visits.mapNotNull { visit ->
            val high = minuteHr.filter { (t, bpm) -> t in visit && bpm >= threshold && busy.none { t in it } }.map { it.first }.sorted()
            if (high.size < MIN_MINUTES) return@mapNotNull null
            val span = high.first()..(high.last() + MINUTE)
            span.takeIf { busy.none { b -> b.first <= span.last && span.first <= b.last } }
        }
}
