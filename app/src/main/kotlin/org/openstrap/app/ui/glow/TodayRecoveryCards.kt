package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.Space
import androidx.compose.runtime.ReadOnlyComposable
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlin.math.roundToInt
import org.openstrap.app.ui.dashboard.RECOVERY_FAILED
import org.openstrap.app.ui.dashboard.RecoveryFailure
import org.openstrap.app.ui.dashboard.TRY_AGAIN
import org.openstrap.app.presentation.TodayCopy
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.glow.draw.LightAngle
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.draw.DotSize
import org.openstrap.app.ui.glow.pictures.EnergyRuler
import org.openstrap.app.ui.dashboard.OffWords
import org.openstrap.app.ui.dashboard.offTag
import androidx.compose.ui.geometry.Offset
import org.openstrap.app.ui.glow.pictures.LevelFill
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.glow.pictures.WeekOfDots

/*
 * Today's recovery cards: Recovery, Load, To recover and Charge.
 */

/**
 * This morning's Recovery, later in the day (spec 4.2): a week of dots through the band of your usual
 * ([org.openstrap.app.data.RecoveryResult.readinessTrend], [org.openstrap.app.data.RecoveryResult.readinessUsual]),
 * the score in dots, and Above or Below usual when it's off. The same score the waking
 * hero shows: OpenStrap's, the strap's estimate labelled as such, or why there's none yet.
 */
@Composable
internal fun RecoveryEarlierCard(
    shown: TodayCopy.RecoveryShown, onClick: () -> Unit, modifier: Modifier = Modifier,
    /** Today's score failed to work out: yesterday's stays, dimmed, with a way to try again (spec 4.3). */
    failure: RecoveryFailure? = null, onRetry: () -> Unit = {},
    size: PictureSize = PictureSize.Wide,
    /** The day's Recovery, for its week of dots and its usual. Null draws the score alone. */
    recovery: org.openstrap.app.data.RecoveryResult? = null,
    /** Why there is no score ([TodayCopy.noScore]); a Small says it as a word and a count, a Wide as a phrase. */
    noScore: TodayCopy.NoScore? = null,
    /** What a Small without a score or a reason says in a number's place: the card is waiting ([waitingWord]). */
    waitingWord: String = "",
) {
    val title = stringResource(R.string.glow_today_recovery_title)
    if (failure != null) {
        // A Small has no room for Try again: it says it failed and opens Recovery, where Try again is.
        if (size == PictureSize.Small) TodayPictureCard(
            title, size, null, null, null, null, modifier, onClick = onClick, dash = false,
            word = stringResource(R.string.glow_today_word_unavailable),
        )
        else HaloCard(modifier, size = HaloCardSize.Wide, onClick = onClick) {
            HaloTitle(title, note = stringResource(R.string.glow_today_this_morning))
            RecoveryFailed(failure, onRetry)
        }
        return
    }
    val week = remember(recovery) { recovery?.readinessTrend?.map { it.second?.toFloat() }.orEmpty() }
    // The Small is its score over the last seven nights in dots, the latest big and full (board HaloTodayMidday).
    if (size == PictureSize.Small && shown.value != null) {
        TodayPictureCard(
            title, size, shown.value.toString(), null, null, shown.word ?: shown.line, modifier,
            onClick = onClick, picture = { m -> NightDots(week, MetricColors.readiness, m) },
        )
        return
    }
    val usual = recovery?.readinessUsual?.let { it.low..it.high }
    val off = org.openstrap.app.ui.dashboard.recoveryOffStatus(recovery)
    val small = size == PictureSize.Small
    // A Small without a number says the state as a word where the number would be, and a count under it (T3, T7). The
    // sentence form stays on the hero and the detail.
    val word = if (small && shown.value == null) noScoreWord(noScore, waitingWord) else null
    val smallLine = noScoreSmallLine(noScore)
    // A Wide's status is one phrase: what the score means for the day, or why there isn't one.
    val phrase = recoveryPhrase(shown, noScore, recovery)
    TodayPictureCard(
        title, size, shown.value?.toString(), shown.word.takeIf { size == PictureSize.Wide },
        // The strap's estimate isn't OpenStrap's score, so it's never said against your usual.
        offTag(OffWords.Usual, off).takeIf { !shown.estimate },
        if (small) { if (shown.value != null) shown.word else smallLine } else phrase,
        word = word,
        modifier = modifier, note = stringResource(R.string.glow_today_this_morning),
        onClick = onClick,
        picture = if (week.none { it != null }) null else { m -> WeekOfDots(week, usual, MetricColors.readiness, size, m) },
    )
}

/** What a Small without a score says in a number's place: the state as a word, or [waitingWord] while it is only waiting. */
@Composable
@ReadOnlyComposable
private fun noScoreWord(noScore: TodayCopy.NoScore?, waitingWord: String): String = when (noScore) {
    is TodayCopy.NoScore.Learning -> stringResource(R.string.glow_today_word_learning)
    TodayCopy.NoScore.NoHeartData -> stringResource(R.string.glow_today_word_no_score)
    null -> waitingWord
}

/** The count a Small without a score says under its word, or null when it has no reason to give. */
@Composable
@ReadOnlyComposable
private fun noScoreSmallLine(noScore: TodayCopy.NoScore?): String? = when (noScore) {
    is TodayCopy.NoScore.Learning ->
        pluralStringResource(R.plurals.core_today_no_score_learning_small, noScore.of, noScore.nights, noScore.of)
    TodayCopy.NoScore.NoHeartData -> stringResource(R.string.glow_today_few_readings)
    null -> null
}

/** A Wide's status phrase: what the score means for the day, or why there isn't one. */
@Composable
@ReadOnlyComposable
private fun recoveryPhrase(
    shown: TodayCopy.RecoveryShown, noScore: TodayCopy.NoScore?, recovery: org.openstrap.app.data.RecoveryResult?,
): String = when {
    shown.estimate -> noScorePhrase(noScore) ?: stringResource(R.string.core_today_own_score_not_ready_phrase)
    shown.value != null -> stringResource(meaningPhrase(shown.value, recovery?.readiness?.strainAlert == true))
    else -> noScorePhrase(noScore) ?: shown.line
}

/** Why there is no Recovery score, as a phrase for a Wide's status ("Learning, 5 of 7 nights"). */
@Composable
@ReadOnlyComposable
private fun noScorePhrase(why: TodayCopy.NoScore?): String? = when (why) {
    is TodayCopy.NoScore.Learning -> pluralStringResource(R.plurals.core_today_no_score_learning_phrase, why.of, why.nights, why.of)
    TodayCopy.NoScore.NoHeartData -> stringResource(R.string.core_today_no_score_heart_phrase)
    null -> null
}

/** What a Recovery score means for the day, as a phrase, by the same bands as [TodayCopy.recoveryMeaning]. */
private fun meaningPhrase(score: Int, alert: Boolean): Int = when {
    alert -> R.string.core_today_meaning_alert_phrase
    score >= org.openstrap.app.presentation.RecoveryBands.READY_FOR_MORE_FROM -> R.string.core_today_meaning_ready_for_more_phrase
    score >= org.openstrap.app.presentation.RecoveryBands.READY_FROM -> R.string.core_today_meaning_ready_phrase
    score >= org.openstrap.app.presentation.RecoveryBands.MODERATE_FROM -> R.string.core_today_meaning_moderate_phrase
    else -> R.string.core_today_meaning_low_phrase
}

/**
 * Load on Today (spec 4.2): a level filling to today's Load over a dim band of your usual ([LoadBands.usualRange]),
 * the Load in dots, and Above or Below usual when it's off. A low Load is only so far until
 * the day is over ([org.openstrap.app.ui.dashboard.loadOffStatus]), so it's never news before then.
 */
/**
 * Recovery's last seven nights as dots (board HaloTodayMidday): each night's score sets how high its dot sits in a 24 dp
 * band, half bright, and the latest is bigger and full. A night with no score leaves its place empty.
 */
// The list arrives whole with each update and never changes in place.
@Composable
private fun NightDots(scores: List<Float?>, ink: Color, modifier: Modifier = Modifier) {
    val nights = scores.takeLast(NIGHTS)
    androidx.compose.foundation.Canvas(modifier) {
        val band = 24.dp.toPx()
        val bottom = (size.height + band) / 2
        val small = 3.5.dp.toPx()
        val big = 6.dp.toPx()
        val gap = 8.dp.toPx()
        val known = nights.filterNotNull()
        val low = known.minOrNull() ?: 0f
        val span = ((known.maxOrNull() ?: 0f) - low).takeIf { it > 0f }
        var x = 0f
        nights.forEachIndexed { i, s ->
            val last = i == nights.lastIndex
            val r = if (last) big else small
            if (s != null) {
                val lift = span?.let { (s - low) / it * (band - 2 * big) } ?: 0f
                drawCircle(ink.copy(alpha = if (last) 1f else 0.5f), r, Offset(x + r, bottom - r - lift))
            }
            x += 2 * r + gap
        }
    }
}

private const val NIGHTS = 7

/**
 * Load: a grey picture card with its level filling over your usual (boards HaloTodayWorkoutTime, HaloTodayAfter). Never
 * lit: it sits beside To recover under a lit hero and Energy, and no two lit cards touch.
 */
@Composable
internal fun LoadCard(
    load: Float?, usual: Float?, endOfDay: Boolean, status: String, size: PictureSize, onClick: () -> Unit, modifier: Modifier = Modifier,
    /** What a Small says in a number's place while there is no [load]: a state word (Unavailable, No reading yet). */
    word: String? = null,
) {
    val off = org.openstrap.app.ui.dashboard.loadOffStatus(load, usual, endOfDay)
    val band = org.openstrap.app.presentation.LoadBands.usualRange(usual)
    TodayPictureCard(
        stringResource(R.string.glow_today_load), size, load?.roundToInt()?.toString(), null, offTag(OffWords.Usual, off),
        status.takeIf { load != null || word == null || size != PictureSize.Small },
        modifier, onClick = onClick,
        word = word,
        picture = if (load == null) null else { m -> LevelFill(load, band, MetricColors.load, size, m) },
    )
}

/**
 * Time to recover on Today (spec 4.2): a ring filling toward Ready from the end of the [workout] that says how long it
 * needs, full once you're clear. The hours left in dots and when you're ready under them. A countdown, not a reading,
 * so never a tag.
 */
@Composable
internal fun RecoverCard(
    workout: org.openstrap.app.data.WorkoutAnalysis?, now: Long, zone: ZoneId, size: PictureSize, onClick: () -> Unit, modifier: Modifier = Modifier,
) {
    val left = workout?.let { TodayCopy.recoverLeft(it.end, it.recoveryMinutes ?: 0, now) }
    val text = left?.let { TodayCopy.recoverShort(it, now, zone) }
    val share = recoverShare(workout?.recoveryMinutes, left)
    TodayPictureCard(
        stringResource(R.string.glow_today_to_recover), size, text?.first, stringResource(R.string.glow_today_hours_unit), null,
        if (text == null && size == PictureSize.Small) null else text?.second ?: stringResource(R.string.glow_today_recover_no_estimate),
        modifier, onClick = onClick, dash = false,
        word = if (text == null) stringResource(R.string.glow_today_word_no_estimate) else null,
        // Energy's ruler: 16 dots in Recovery's teal up to the white mark where you are, the rest still to go.
        picture = if (left == null) null else { m ->
            EnergyRuler(share * 100f, MetricColors.readiness, m.height(24.dp), dots = RECOVER_DOTS, track = Ink.Disabled)
        },
    )
}

private const val RECOVER_DOTS = 16

/**
 * How far Time to recover's ring has filled toward Ready: the share of the workout's [recoveryMinutes] gone, with
 * [left] seconds still to go. Full once you're clear, or with no estimate to count down.
 */
internal fun recoverShare(recoveryMinutes: Int?, left: Long?): Float {
    val total = (recoveryMinutes ?: 0) * 60L
    return if (left == null || total <= 0) 1f else 1f - left.toFloat() / total
}

/** In place of a Recovery that failed: yesterday's score dimmed, the line, and Try again. */
@Composable
internal fun RecoveryFailed(failure: RecoveryFailure, onRetry: () -> Unit) {
    failure.yesterday?.let { y ->
        Column(Modifier.alpha(FAILED_ALPHA)) { EdgeValue(y.toString(), stringResource(R.string.glow_today_yesterday), null) }
    }
    Text(RECOVERY_FAILED, color = Ink.Strong, style = GlowType.secondary, modifier = Modifier.padding(top = Space.S8))
    HaloButton(TRY_AGAIN, onRetry, Modifier.padding(top = Space.S12), size = HaloButtonSize.Card, variant = HaloButtonVariant.Glass)
}

/** How dim a value kept from before is, beside a failure. */
internal const val FAILED_ALPHA = 0.45f

/**
 * Charge as a wide card: the screen's second glow, a level whose light fills across from the left to the value, the
 * Charge battery of Recovery on its side (spec 2.1). Where that would sit next to another glow it steps down to a level
 * edge card whose light fills across to the value, only as high as its content. [status] says what's happening to it. [soFar] is the day's
 * Charge so far (evenly spaced, nulls still to come), drawn beside the number on the level card (ghost line, chart
 * kit). TODO(step 6): the ghost of your usual Charge by this time needs past days' Charge hour by hour. The engine
 * simulates Charge only for the day shown (with a week's lead-in to settle it); past days would each need that whole
 * simulation re-run, and nothing keeps its results, so only today's line shows.
 */
@Composable
internal fun ChargeWideCard(
    now: Int?, status: String, secondGlow: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, soFar: List<Float?>? = null,
    upTo: String? = null, tag: TitleTag? = null, small: Boolean = false, atWake: Int? = null,
    /** What the Small says in the number's place while there is no Energy: a state word (Unavailable, After a night). */
    word: String? = null,
) {
    val m = modifier.fillMaxWidth().gridSize(CardSize.Wide)
    if (secondGlow) {
        HaloCard(
            m,
            tone = CardTone.lit(GlowStyle.Ember.copy(lightLevel = (now ?: 0) / 100f, lightAngle = LightAngle.Left, second = true)),
            onClick = onClick,
        ) {
            Column {
                HaloTitle(stringResource(R.string.glow_today_energy_title), marker = upTo, tag = tag)
                if (soFar == null || soFar.count { it != null } < 2) EdgeValue(now?.toString(), null, status, Ink.Strong, dot = DotSize.Second)
                else Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) { EdgeValue(now?.toString(), null, status, Ink.Strong, dot = DotSize.Second) }
                    Spacer(Modifier.width(Space.S12))
                    GhostLine(soFar, Color.White, 100f, Modifier.weight(1f), height = 52.dp)
                }
            }
        }
    } else if (small) HaloCard(modifier, onClick = onClick, verticalArrangement = Arrangement.Top) {
        // Energy as a Small (board HaloTodayNight): the figure, what happens to it, the ruler at the foot.
        HaloTitle(stringResource(R.string.glow_today_energy_title), marker = upTo, tag = tag)
        // The ruler under the title and the number at the foot, where every Small's number sits. The card is as tall as
        // its neighbour, so the one flexible space between them takes what's left and nothing is pushed out of it.
        if (now != null) EnergyRuler(
            now.toFloat(), MetricColors.charge, Modifier.fillMaxWidth().height(16.dp),
            dots = 16, track = Ink.Edge,
        )
        Spacer(Modifier.weight(1f))
        if (now == null && word != null) FigureWord(word) else EdgeValue(now?.toString(), null, status)
    } else HaloCard(modifier, onClick = onClick, verticalArrangement = Arrangement.Top) {
        // Energy as a plain Wide (boards HaloTodayEvening, HaloTodayAfter): the figure and its line, the ruler beside.
        HaloTitle(
            stringResource(R.string.glow_today_energy_title),
            note = atWake?.let { stringResource(R.string.glow_today_energy_waking, it) }, marker = upTo, tag = tag,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) { EdgeValue(now?.toString(), null, status) }
            if (now != null) EnergyRuler(
                now.toFloat(), MetricColors.charge, Modifier.width(150.dp).height(18.dp),
                dots = 22, track = Ink.Edge,
            )
        }
    }
}
