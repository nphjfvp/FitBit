package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.Space
import androidx.compose.runtime.ReadOnlyComposable
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import org.openstrap.app.presentation.Ranges
import org.openstrap.app.presentation.Units
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import org.openstrap.app.ui.theme.Corner
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.openstrap.app.presentation.AFTER_FIRST_NIGHT
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.WAITING_LAST_NIGHT
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.dashboard.OffWords
import org.openstrap.app.ui.dashboard.offTag
import org.openstrap.app.ui.glow.draw.level
import org.openstrap.app.ui.glow.pictures.PictureSize

/*
 * Today's sleep card: Last night.
 */

/** Waiting, still on the strap, or no sleep recorded: what Last night says without a night. */
@Composable
@ReadOnlyComposable
private fun noNight(firstNights: Boolean, stuck: Boolean): String =
    if (firstNights) AFTER_FIRST_NIGHT else if (stuck) WAITING_LAST_NIGHT else stringResource(R.string.glow_today_no_sleep)

/** The word a Small says in a number's place without a night: waiting for the first, still on the strap, or none. */
@Composable
@ReadOnlyComposable
private fun noNightWord(firstNights: Boolean, stuck: Boolean): String = stringResource(
    if (firstNights) {
        R.string.glow_today_word_after_night
    } else if (stuck) {
        R.string.glow_today_word_waiting
    } else {
        R.string.glow_today_word_no_sleep
    },
)

/**
 * Last night (spec 4.2): its stage bar in the stage colours, and Short or Long as its tag when the time asleep is off
 * your usual. A Small has the sleep score in dots and the time asleep under it, as the page
 * it opens leads, or the time asleep in dots for a night without a score. A Wide, the card the morning is about,
 * has the sleep score in dots with its word and the time asleep under it, as the Sleep tab's hero does, then the
 * stage bar. [stuck]: it's still on the strap, so it waits rather than saying there was none.
 */
@Composable
internal fun LastNightCard(
    state: DayUiState, firstNights: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, stuck: Boolean = false,
    size: PictureSize = PictureSize.Wide,
    /**
     * A Small lit in Sleep blue to its score, as the plan gives it ([org.openstrap.app.ui.dashboard.Tier.Glow]); grey
     * when it stands next to another lit card.
     */
    lit: Boolean = false,
) {
    // One time asleep for the night, from its stage rows, as the Sleep tab and its detail read it ([ShownNight]).
    val night = remember(state.sleep, state.sleepStages) { state.shownNight() }
    val s = night?.session
    val asleep = night?.asleep
    val score = s?.score
    val off = org.openstrap.app.ui.dashboard.offStatus(asleep?.toFloat(), state.sleepLengthNormal)
    val tag = offTag(OffWords.Length, off)
    val totals = night?.breakdown?.let { org.openstrap.app.ui.glow.draw.stageTotals(it.byStage) }.orEmpty()
    val picture: (@Composable (Modifier) -> Unit)? = if (totals.isEmpty()) null else { m ->
        // A Wide names each stage with its length under the bar, so the colours never carry the meaning alone. A Small has
        // no room for the names, and its bar is its picture.
        Column(m, verticalArrangement = if (size == PictureSize.Small) Arrangement.Center else Arrangement.spacedBy(Space.S12)) {
            SegmentBar(
                totals.map { (stage, seconds) -> Segment(seconds.toFloat(), org.openstrap.app.ui.glow.draw.stageColor(stage)) },
                height = org.openstrap.app.ui.glow.draw.StageBarLook.HEIGHT_DP.dp, gap = org.openstrap.app.ui.glow.draw.StageBarLook.GAP_DP.dp,
                corner = org.openstrap.app.ui.glow.draw.StageBarLook.CORNER_DP.dp,
            )
            if (size != PictureSize.Small) Legend(
                totals.map { (stage, seconds) ->
                    org.openstrap.app.presentation.TabCopy.stageTotal(stage, seconds) to org.openstrap.app.ui.glow.draw.stageColor(stage)
                },
                swatch = Corner.Pip, layout = LegendLayout.Flow,
            )
        }
    }
    val title = stringResource(R.string.glow_today_last_night)
    if (size == PictureSize.Small) {
        TodayPictureCard(
            title, size, score?.toString() ?: asleep?.let(::clockDuration),
            stringResource(R.string.glow_today_score_unit).takeIf { score != null }, tag,
            when {
                asleep == null -> if (stuck && !firstNights) stringResource(R.string.glow_today_for_last_night) else null
                score != null -> Units.duration(asleep)
                else -> null
            },
            modifier, onClick = onClick, picture = picture,
            word = if (asleep != null) null else noNightWord(firstNights, stuck),
            lit = if (lit) {
                GlowStyle.level(MetricColors.sleepDeep, (score ?: LAST_NIGHT_LEVEL_DEFAULT_PCT) / 100f).copy(second = true)
            } else {
                null
            },
        )
        return
    }
    // A night the strap gave no score shows the time asleep in its place, so its tag still has a number to sit by.
    TodayPictureCard(
        title, size, score?.toString() ?: asleep?.let(::clockDuration),
        stringResource(R.string.glow_today_score_unit).takeIf { score != null }, tag,
        when {
            asleep == null -> noNight(firstNights, stuck)
            score != null -> stringResource(
                R.string.glow_today_last_night_scored, org.openstrap.app.presentation.TabCopy.sleepScoreWord(score), Units.duration(asleep),
            )
            else -> null
        },
        modifier, note = s?.let { Ranges.times(it.start, it.end) }, onClick = onClick, pictureLast = true,
        dash = asleep == null, picture = picture,
    )
}

/** The level a lit Last night Small draws at when the night has no score. */
private const val LAST_NIGHT_LEVEL_DEFAULT_PCT = 50
