package org.openstrap.app.ui.glow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.openstrap.app.R
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.presentation.Range
import org.openstrap.app.ui.components.LocalCardsGrow
import org.openstrap.app.ui.components.Motion
import org.openstrap.app.ui.components.dayHeld
import org.openstrap.app.ui.components.detailNumber
import org.openstrap.app.ui.components.detailSurface
import org.openstrap.app.ui.dashboard.Detail
import org.openstrap.app.ui.dashboard.siblingsOf
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.Corner
import org.openstrap.app.ui.theme.Greys
import org.openstrap.app.ui.theme.IconSize
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.OnSurface
import org.openstrap.app.ui.theme.Space

/* ---------------------------------------------- Template --------------------------------------------- */

/**
 * What a detail's hero says: the [value] in dots, the [label] beside it ("ms, day average", or the time or date under
 * the finger while scrubbing) and the status [word] under it in the metric's colour. Without a value the [word] is the
 * state ("Learning", "No reading") and stands large in the value's place, the [label] under it says why, never a lone
 * dash ([DetailHeadline.none]).
 */
internal data class DetailHeadline(
    val value: String?, val label: String, val word: String?, val unit: String? = null,
    /** The line under the status word when the label doesn't carry it ("At 09:10"); with it, [unit] is only the unit. */
    val context: String? = null,
) {
    /**
     * The unit that sits beside the value and the context that sits under the status word (board HaloDetailHeart: "bpm" by
     * the number, "Live, 15:40" under it). [unit] when given, else a short first word before a comma ("bpm, day average").
     */
    fun parts(): Pair<String?, String?> = when {
        context != null -> unit to context
        unit != null -> {
            val rest = label.removePrefix(unit).removePrefix(",").trim()
            unit to rest.replaceFirstChar { it.uppercase() }.ifBlank { null }
        }
        else -> labelParts()
    }

    /** A short first word before a comma is the unit ("bpm, day average"), a lone short word is only a unit. */
    private fun labelParts(): Pair<String?, String?> {
        val head = label.substringBefore(", ", "")
        return when {
            head.isNotEmpty() && ' ' !in head && head.length <= UNIT_LENGTH ->
                head to label.substringAfter(", ").replaceFirstChar { it.uppercase() }
            ' ' !in label && label.length <= UNIT_LENGTH -> label to null
            else -> null to label.replaceFirstChar { it.uppercase() }.ifBlank { null }
        }
    }

    companion object {
        /** No value: the state as a word, and what it waits for or why. */
        fun none(state: String, why: String) = DetailHeadline(null, why, state)
    }
}

/** The longest a unit is ("steps", "kcal"), which tells it from the start of a sentence. */
private const val UNIT_LENGTH = 8

/**
 * The day a detail is read for, as the host knows it ([picked]: the strip's pill moves to it at once) and whether the
 * page still shows the last day while the picked one loads ([pending]: drawn dimmed, [dayHeld]). One model for every
 * detail, so none of them dims or moves its pill differently.
 */
internal class DetailDay(val picked: LocalDate?, val pending: Boolean)

internal val LocalDetailDay = androidx.compose.runtime.compositionLocalOf { DetailDay(null, false) }

/** A detail the switcher can move to: its [title], and whether it's the one showing. */
internal class DetailSibling(val title: String, val current: Boolean, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val open: () -> Unit)

/** The siblings of [detail] for its switcher, each opening in its place through [onSwitch]. */
internal fun siblings(detail: Detail, onSwitch: (Detail) -> Unit): List<DetailSibling> = siblingsOf(detail).map { d ->
    val title = when (d) {
        is Detail.OfMetric -> d.metric.title
        is Detail.OfScore -> d.score.title
        else -> ""
    }
    DetailSibling(title, d == detail, d.rowIcon()) { if (d != detail) onSwitch(d) }
}


/**
 * The metric detail template (spec 6.1), one for every number. The hero, tinted with [color] and fading to black,
 * carries back, the switcher across [siblings] ([title] on it), the (i) that opens the info sheet ([onInfo]), the
 * [headline] and the seven-day [strip] ([onDay] picks a day). Under it the [ranges] as pills when there's more than
 * one, then [body]: the chart, the sentence and the rows. [heroValue] replaces the value row with a score gauge (the
 * Recovery arc, the Sleep horizon), centred with its label and status word under it; [heroPicture] is the card's picture under the value, above the days; [heroSide] sits to the right of
 * a plain value row (heart rate's Live switch). While a chart is scrubbed, [scrubbed] gives the reading under the
 * finger in the headline's place, on the value row in the gauge's place. It's read only inside the hero.
 * [headlineDay] is the day the [headline] is for, when that isn't the strip's: a page that holds the last day's
 * figures while the next is worked out ([DayNumber]).
 */
@Composable
internal fun DetailTemplate(
    title: String,
    color: Color,
    siblings: List<DetailSibling>,
    onInfo: () -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    headline: DetailHeadline,
    strip: List<DetailCopy.StripDay>,
    onDay: (LocalDate) -> Unit,
    ranges: List<Range>,
    range: Range,
    onRange: (Range) -> Unit,
    heroValue: (@Composable () -> Unit)? = null,
    heroSide: (@Composable () -> Unit)? = null,
    heroPicture: (@Composable () -> Unit)? = null,
    /** Under the status and context, still in the headline: a count's goal bar. */
    heroBelow: (@Composable () -> Unit)? = null,
    scrubbed: () -> DetailHeadline? = { null },
    headlineDay: LocalDate? = strip.firstOrNull { it.selected }?.date,
    body: LazyListScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    val list = rememberLazyListState()
    var switching by rememberSaveable { mutableStateOf(false) }
    val gutter = GlowLayout.Gutter
    val day = LocalDetailDay.current
    // The pill follows the day picked at once, whatever day's figures the page still holds (P2).
    val days = remember(strip, day.picked) {
        val picked = day.picked
        if (picked == null || strip.none { it.date == picked }) strip else strip.map { it.copy(selected = it.date == picked) }
    }
    // Rows inside a detail open the next one with a crossfade, not by growing (spec 3.5).
    CompositionLocalProvider(LocalGlowPaused provides { list.isScrollInProgress }, LocalCardsGrow provides false) {
        Box(Modifier.fillMaxSize().dayHeld(day.pending)) {
        HaloPageList(contentPadding, variant = PageVariant.Detail, state = list, gutter = gutter) {
            item {
                DetailHero(color, gutter) {
                    // A scrub is read here, so only the hero follows the finger, not the whole detail (audit K4).
                    val scrub = scrubbed()
                    val shown = scrub ?: headline
                    // A scrubbed reading takes the gauge's place, as the value row.
                    val gauge = heroValue.takeIf { scrub == null }
                    val onSwitch = { switching = true }
                    // The detail's header (HaloDetailRecovery board): back, the title, which opens the switcher when there's
                    // something to switch to, and the (i), both flat circles over the wash.
                    HaloPageHeader(title, onBack, variant = HeaderVariant.Detail, onTitle = if (siblings.size > 1) onSwitch else null) {
                        HaloIconButton(
                            AppIcons.Info, stringResource(R.string.glow_metrics_about, title), onInfo, variant = HaloIconVariant.OverWash,
                        )
                    }
                    val (unit, context) = shown.parts()
                    // A score: the gauge on the left, the status word and context stacked to its right (rules, score headline).
                    if (gauge != null) Row(
                        Modifier.fillMaxWidth().padding(top = HeadlineGap), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.S16),
                    ) {
                        gauge()
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S8)) {
                            if (shown.word != null && shown.value != null) Text(
                                shown.word, color = statusTint(color), style = GlowType.verdict, maxLines = 2,
                            )
                            (context ?: shown.label.takeIf { it.isNotBlank() })?.let {
                                Text(it, color = Ink.Secondary, style = GlowType.secondary)
                            }
                        }
                    } else Row(Modifier.fillMaxWidth().padding(top = HeadlineGap), verticalAlignment = Alignment.Top) {
                        // The frame is fixed: the number row, the status line and the context line are always laid out,
                        // an empty one keeping its height, so the page never moves with the day's data (P1).
                        Column(
                            Modifier.weight(1f).padding(horizontal = Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S8),
                        ) {
                            if (shown.value == null) {
                                // No number: the state in words, large in the number's place, never a lone dash.
                                Box(contentAlignment = Alignment.CenterStart) {
                                    HaloBigNumber("0", BigNumber.Detail, Modifier.alpha(0f).clearAndSetSemantics {})
                                    Text(
                                        shown.word ?: stringResource(R.string.glow_no_reading_yet), color = Color.White,
                                        style = GlowType.verdict, maxLines = 2,
                                    )
                                }
                                Text(" ", style = GlowType.cardTitle, maxLines = 1)
                                Text(shown.label.ifEmpty { " " }, color = Ink.Secondary, style = GlowType.secondary)
                            } else {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
                                    DayNumber(shown.value, headlineDay, Modifier.detailNumber(shown.value))
                                    if (unit != null) Text(
                                        unit, color = Ink.Secondary, style = GlowType.body, maxLines = 1,
                                        modifier = Modifier.padding(bottom = Space.S8),
                                    )
                                }
                                Text(shown.word ?: " ", color = statusTint(color), style = GlowType.cardTitle, maxLines = 1)
                                Text(context?.ifEmpty { " " } ?: " ", color = Ink.Secondary, style = GlowType.secondary)
                            }
                            heroBelow?.invoke()
                        }
                        heroSide?.invoke()
                    }
                    // The card's picture, under the value and above the days, as the gauges sit.
                    if (heroPicture != null) Column(Modifier.fillMaxWidth().padding(top = Space.S16)) { heroPicture() }
                    if (days.isNotEmpty()) WeekStrip(days, onDay, Modifier.padding(top = Space.S20))
                }
            }
            if (ranges.size > 1) item {
                GlowSegments(
                    ranges.map { it.label }, ranges.indexOf(range), { onRange(ranges[it]) }, role = Role.Tab, size = SegmentSize.Compact,
                )
            }
            body()
        }
        }
    }
    if (switching) SwitcherSheet(siblings, color, onDismiss = { switching = false })
}

/** The header buttons over a detail's wash (HaloDetailRecovery board: rgba(0,0,0,0.35)). */

/** The wash's box (HaloDetailRecovery board: 420 tall, an ellipse 120% by 90% centred at 50% by -12%). */
private val WashHeight = 420.dp

/**
 * The hero: the metric's wash at the top of the page, as wide as the screen (HaloDetailRecovery, HaloDetailHeart
 * boards). The colour is 0.55 at the centre, 0.22 at 38% and clear at 72%, so it fades into the black with no edge and
 * no hairline along a foot. Its corners stay its own, rounded at the foot only.
 */
/** Between the header row and the headline number, so the dots never crowd the back button (board HaloDetailHrv: 16 + 8). */
private val HeadlineGap = 24.dp

@Composable
private fun DetailHero(color: Color, gutter: Dp, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(bottomStart = GlowLayout.CardCorner, bottomEnd = GlowLayout.CardCorner)
    Column(
        Modifier
            // Out to the screen's edges, past the list's gutter.
            .layout { measurable, constraints ->
                val extra = gutter.roundToPx() * 2
                val w = constraints.maxWidth + extra
                val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
            }
            // The card tapped grows into this surface (spec 3.5).
            .detailSurface(hero = true, shape)
            .clip(shape)
            .drawBehind {
                val boxH = WashHeight.toPx()
                val rx = size.width * 1.2f
                val ry = boxH * 0.9f
                val center = Offset(size.width / 2, -boxH * 0.12f)
                val brush = Brush.radialGradient(
                    0f to color.copy(alpha = 0.55f), 0.38f to color.copy(alpha = 0.22f), 0.72f to Color.Transparent,
                    center = center, radius = rx,
                )
                // The circle is squashed to the board's ellipse about its centre.
                withTransform({ scale(1f, ry / rx, pivot = center) }) {
                    drawRect(brush, Offset(0f, center.y), Size(size.width, (size.height - center.y) * rx / ry))
                }
            }
            .padding(start = gutter, end = gutter, top = Space.S4, bottom = Space.S24),
    ) { content() }
}

/**
 * The seven days (board HaloDetailHeart): each a 62 tall squircle with its letter (11) over its date (15), the day shown on
 * a white pill with black text, and a short 12 by 3 bar under days with data, none under days without. No dots.
 */
@Composable
private fun WeekStrip(days: List<DetailCopy.StripDay>, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
        days.forEach { d ->
            val show = stringResource(R.string.glow_metrics_show_day, d.label)
            // The pill moves to the day tapped, and its bar comes and goes, rather than cutting.
            val quick = tween<Color>(Motion.QUICK)
            val pill by animateColorAsState(if (d.selected) Color.White else Color.Transparent, quick, label = "day pill")
            val ink by animateColorAsState(if (d.selected) Color.Black else Color.White, quick, label = "day ink")
            val bar by animateColorAsState(
                when {
                    !d.hasData -> Color.Transparent
                    d.selected -> Color.Black
                    else -> Ink.Tertiary
                },
                quick, label = "day bar",
            )
            Column(
                Modifier.weight(1f).height(ChipSpec.DayStrip).clip(Corner.Pill)
                    .background(pill)
                    .clickable(onClickLabel = show, role = Role.Button) { onDay(d.date) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.S4, Alignment.CenterVertically),
            ) {
                Text(d.label, color = ink.copy(alpha = 0.7f), style = GlowType.caption, maxLines = 1)
                Text(d.date.dayOfMonth.toString(), color = ink, style = GlowType.cardTitle, maxLines = 1)
                Box(Modifier.size(12.dp, 3.dp).background(bar, CircleShape))
            }
        }
    }
}

/**
 * The switcher's choices, as a sheet over the detail (board HaloDetailSwitcher): one plain panel of rows, each a 32 tile
 * (the metric's colour with a dark icon for the one showing, #17181C with a white one for the rest), the name, and
 * "Showing" in the metric's colour on the one that is.
 */
@Composable
private fun SwitcherSheet(siblings: List<DetailSibling>, color: Color, onDismiss: () -> Unit) {
    HaloSheet(onDismiss) {
        HaloCard(fill = CardFill.Rows) {
            siblings.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().clickable { onDismiss(); s.open() }.topHairline(i > 0, OnSurface.line)
                        .heightIn(min = RowSpec.MinHeight).rowSides().padding(vertical = RowSpec.Pad),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S12),
                ) {
                    Box(
                        Modifier.size(IconSize.TileS).clip(Corner.Pill).background(if (s.current) color else Greys.Raised),
                        contentAlignment = Alignment.Center,
                    ) {
                        s.icon?.let { Icon(it, null, tint = if (s.current) Color.Black else Color.White, modifier = Modifier.size(17.dp)) }
                    }
                    Text(
                        s.title, Modifier.weight(1f), color = Color.White,
                        style = if (s.current) GlowType.cardTitle else GlowType.body, maxLines = 1,
                    )
                    if (s.current) Text(stringResource(R.string.glow_metrics_showing), color = color, style = GlowType.secondary)
                }
            }
        }
    }
}


/** The one time-aware sentence under the chart. */
@Composable
internal fun DetailSentence(text: String) {
    Text(text, color = Color.White, style = GlowType.detailSentence, modifier = Modifier.padding(horizontal = Space.S4))
}

/** What a chart says while there's nothing to draw, in the chart's own 200 dp so the page below it stays where it was (P1). */
@Composable
internal fun DetailEmpty(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = Space.S8).height(DetailChartHeight), contentAlignment = Alignment.Center) {
        Text(text, color = Ink.Secondary, style = GlowType.secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
