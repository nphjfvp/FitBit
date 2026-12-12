package org.openstrap.app.ui.glow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.openstrap.app.R
import org.openstrap.app.data.Rewards
import org.openstrap.app.ui.theme.SportColors

/** The badge art table has a row for every badge, and the rows say what the five old maps said. */
class BadgeArtTest {
    @Test fun `every badge has a row`() {
        val missing = Rewards.BADGES.map { it.id }.filter { badgeArt(it) == null }
        assertEquals("badges with no BadgeArt row", emptyList<String>(), missing)
    }

    @Test fun `labels are the numbers and distances under the picture`() {
        val labelled = Rewards.BADGES.filter { badgeArt(it.id)?.labelled == true }.map { it.id }.toSet()
        assertEquals(
            setOf(
                "first_10k_steps", "workouts_10", "workouts_50", "workouts_100", "workouts_500", "km_100", "km_500", "km_1000",
                "steps_1m", "goal_4", "goal_12", "goal_26", "goal_52", "first_5k", "first_10k",
            ),
            labelled,
        )
    }

    @Test fun `only the weekly runs have no emblem`() {
        val bare = Rewards.BADGES.filter { badgeArt(it.id)?.emblem == null }.map { it.id }.toSet()
        assertEquals(setOf("goal_4", "goal_12", "goal_26", "goal_52"), bare)
        assertSame(Emblems.Road, badgeArt("km_500")?.emblem)
        assertSame(Emblems.Check, badgeArt(GOAL_FIRST)?.emblem)
    }

    @Test fun `a sport's first takes the sport's colour and the rest are lime`() {
        val coloured = mapOf(
            "first_indoor" to SportColors.indoorCardio,
            "first_log" to SportColors.strength,
            "first_tabata" to SportColors.intervals,
            "first_mind" to SportColors.mindBody,
            "first_game" to SportColors.games,
        )
        Rewards.BADGES.forEach { b -> assertEquals(b.id, coloured[b.id] ?: RewardLime, badgeInk(b)) }
    }

    @Test fun `one-thing badges have a sentence and the counted ones build theirs`() {
        val withHow = Rewards.BADGES.filter { badgeArt(it.id)?.how != null }.map { it.id }.toSet()
        assertEquals(
            setOf(
                "first_workout", "first_10k_steps", "steps_1m", "goal_first", "first_run", "first_5k", "first_10k", "first_indoor",
                "first_log", "first_tabata", "first_reps", "first_mind", "first_game",
            ),
            withHow,
        )
        assertEquals(R.string.core_badge_how_goal_first, badgeArt(GOAL_FIRST)?.how)
    }

    @Test fun `steps badges are the two counted from the strap`() {
        val steps = Rewards.BADGES.filter { badgeArt(it.id)?.steps == true }.map { it.id }.toSet()
        assertEquals(setOf("first_10k_steps", "steps_1m"), steps)
        assertNull(badgeArt("no_such_badge"))
        assertNotNull(badgeArt("first_workout"))
    }
}
