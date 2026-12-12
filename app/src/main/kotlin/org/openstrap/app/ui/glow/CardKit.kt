package org.openstrap.app.ui.glow

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import org.openstrap.app.ui.components.cardNumber
import org.openstrap.app.ui.dashboard.NewsTag
import org.openstrap.app.ui.glow.draw.DotSize
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.Space
import org.openstrap.app.presentation.Units
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.pictures.PictureSize

/*
 * The pieces the cards of Today and the tabs share: a number with its unit, and the status line under it.
 */

/**
 * A card's number in dots with its [unit] after it, or the dim waiting dash while there is no [value]. Used by
 * [CardNumber] and [EdgeValue].
 */
@Composable
internal fun NumberWithUnit(value: String?, unit: String?, modifier: Modifier = Modifier, dot: DotSize = DotSize.Edge) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        if (value != null) HaloBigNumber(value, cardNumberSize(dot), Modifier.cardNumber(value))
        else WaitingDash(Modifier.padding(vertical = Space.S8), onTile = true)
        if (unit != null && value != null) Text(
            unit, color = Ink.Secondary, style = GlowType.secondary, modifier = Modifier.padding(start = Space.S8),
        )
    }
}

/**
 * A card's number in dots with its [unit] and news [tag] after it ([NumberWithTag]), or the waiting dash. The tag
 * waits with the number. Used by the Sleep, Activity, Recovery and Healthspan cards.
 */
@Composable
internal fun CardNumber(value: String?, unit: String?, tag: NewsTag?, modifier: Modifier = Modifier, dot: DotSize = DotSize.Edge) {
    NumberWithTag(tag.takeIf { value != null }, modifier) { NumberWithUnit(value, unit, dot = dot) }
}

/**
 * The line under a card's number, ellipsised at [maxLines], [top] below the number. Each card passes the lines and gap
 * it has always used, so they differ from card to card.
 */
@Composable
internal fun CardStatus(
    text: String, top: Dp, maxLines: Int, modifier: Modifier = Modifier, color: Color = Ink.Secondary,
) = Text(
    text, modifier.padding(top = top), color = color, style = GlowType.secondary,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

/** The smallest height a card of [size] takes: its grid height, so long text grows the card instead of clipping. */
internal fun Modifier.gridSize(size: CardSize): Modifier = GlowGrid.height(size)?.let { heightIn(min = it) } ?: this

/* ----------------------------------------------- Hero ----------------------------------------------- */

/** The hero's sentence, the answer the card leads with. */
@Composable
internal fun HeroSentence(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Color.White, style = GlowType.sentence, modifier = modifier.padding(top = Space.S12))

/** A number on the hero: dot-matrix digits, or the dim dash while there's none, with a [label] under it. */
@Composable
internal fun HeroFigure(
    value: String?, label: String, big: Boolean = false, horizontal: Alignment.Horizontal = Alignment.Start,
    /** The hero's size for a [big] figure, an edge card's otherwise; a Tall or second glow passes [DotSize.Second]. */
    dot: DotSize = if (big) DotSize.Hero else DotSize.Edge,
    modifier: Modifier = Modifier, labelLines: Int = 1,
) {
    Column(modifier, horizontalAlignment = horizontal, verticalArrangement = Arrangement.spacedBy(Space.S8)) {
        // A big figure is the card's number: it can move into the detail's headline (spec 3.5).
        if (value != null) HaloBigNumber(value, cardNumberSize(dot), if (big) Modifier.cardNumber(value) else Modifier)
        else WaitingDash(Modifier.padding(vertical = Space.S8), onTile = true)
        Text(label, color = Ink.Secondary, style = GlowType.secondary, maxLines = labelLines)
    }
}

/**
 * The hero's one dotted number (spec 2.3, one per card) with up to two short [lines] beside it on the digits' baseline:
 * its word, and the figures that go with it as text ("Energy at waking 84"). Without a [value] the lines stand alone.
 */
@Composable
internal fun HeroReading(
    value: String?, lines: List<String>, modifier: Modifier = Modifier,
    /** A picture over the lines, right-aligned (the Energy ruler on the midday hero, HaloTodayMidday). */
    above: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        // The card's number: it can move into the detail's headline (spec 3.5).
        if (value != null) {
            HaloBigNumber(value, cardNumberSize(DotSize.Hero), Modifier.cardNumber(value))
            Spacer(Modifier.width(Space.S12))
        }
        Column(
            Modifier.then(if (above != null) Modifier.weight(1f) else Modifier),
            verticalArrangement = Arrangement.spacedBy(if (above != null) Space.S8 else Space.S2),
            horizontalAlignment = if (above != null) Alignment.End else Alignment.Start,
        ) {
            above?.invoke()
            Column(
                verticalArrangement = Arrangement.spacedBy(Space.S2),
                horizontalAlignment = if (above != null) Alignment.End else Alignment.Start,
            ) {
                lines.forEach {
                    Text(it, color = Ink.Secondary, style = GlowType.secondary, maxLines = 1)
                }
            }
        }
    }
}

/* ------------------------------------------- Edge cards --------------------------------------------- */

/** An edge card's number and the line under it; a dim dash and [status] while there's no number. */
@Composable
internal fun EdgeValue(
    value: String?, unit: String?, status: String?, statusColor: Color = Ink.Secondary,
    /** Whether a missing [value] shows the waiting dash; false where the [status] says all there is. */
    waiting: Boolean = true,
    /** An edge card's size; the second glow passes [DotSize.Second]. */
    dot: DotSize = DotSize.Edge,
) {
    if (value != null || waiting) NumberWithUnit(value, unit, Modifier.padding(top = Space.S12), dot)
    if (status != null) CardStatus(status, Space.S8, 2, color = statusColor)
}

/** A length of time for a big figure: dot digits with the unit words between them, "7 h 40". Text uses [Units.duration]. */
internal fun clockDuration(seconds: Long): String = Units.clockDuration(seconds, Units.DOT_LOCALE)

/* ------------------------------------------ Picture cards ------------------------------------------- */

/** How high a Wide's picture is on Today, between its title row and its number. */
internal val WidePictureHeight = 52.dp

/**
 * A picture card's number (spec 2.5, Picture card): white dots with the unit after them, then the news [tag] 8 dp on
 * ([NumberWithTag]), dropping under the number where a Small can't hold both. A dim dash while there's no [value].
 */
@Composable
internal fun PictureNumber(value: String?, unit: String?, tag: NewsTag?, modifier: Modifier = Modifier, textColor: Color = Ink.Secondary) {
    if (value == null) WaitingDash(modifier.padding(vertical = Space.S8), onTile = true)
    else NumberWithTag(tag, modifier) {
        HaloBigNumber(value, cardNumberSize(DotSize.Edge), Modifier.cardNumber(value))
        // Its own item, so on a Small too narrow for both the unit drops under the number whole, never split.
        if (unit != null) Text(unit, color = textColor, style = GlowType.secondary, maxLines = 1, softWrap = false)
    }
}

/**
 * One of Today's picture cards (spec 2.5, 4.2) at its [size]: the title row, the metric's [picture], the
 * number in white with its news [tag], and the [status] in Secondary. Colour never says how it's going. A Small fills the [modifier] its
 * row gives it, picture in the middle and the number at the foot. On a Small a tag stands in for the status line, as
 * a list row's does. A Wide keeps both. A Wide puts its picture under the title row, or under the number with
 * [pictureLast] (Last night's stage bar). [dash] says whether a missing [value] shows the waiting dash, false where
 * the status says all there is.
 */
@Composable
internal fun TodayPictureCard(
    title: String, size: PictureSize, value: String?, unit: String?, tag: NewsTag?, status: String?,
    modifier: Modifier = Modifier, note: String? = null, onClick: (() -> Unit)? = null,
    marker: String? = null, titleTag: TitleTag? = null, pictureLast: Boolean = false, dash: Boolean = true,
    picture: (@Composable (Modifier) -> Unit)? = null,
    /** A Small with no [value] says its state in this word, small under the dash ([FigureWord]). */
    word: String? = null,
    /** The light a lit card is drawn in, or null for a plain grey one. Its words are white, to keep their contrast on the light. */
    lit: GlowStyle? = null,
) {
    val small = size == PictureSize.Small
    val m = if (small) modifier else modifier.fillMaxWidth().gridSize(CardSize.Wide)
    val text = if (lit != null) Color.White else Ink.Secondary
    HaloCard(m, tone = lit?.let { CardTone.lit(it) } ?: CardTone.Grey, onClick = onClick, verticalArrangement = Arrangement.Top) {
        HaloTitle(title, note = note.takeIf { !small }, marker = marker, tag = titleTag)
        if (small) {
            SmallPictureBody(value, unit, tag, status, picture, dash, word, text)
        } else {
            WidePictureBody(value, unit, tag, status, picture, pictureLast, dash)
        }
    }
}

/** A Small picture card under its title: the picture in the middle, the number at the foot, then the status or tag. */
@Composable
private fun ColumnScope.SmallPictureBody(
    value: String?, unit: String?, tag: NewsTag?, status: String?, picture: (@Composable (Modifier) -> Unit)?,
    dash: Boolean, word: String?, text: Color,
) {
    if (picture != null) {
        Spacer(Modifier.height(Space.S12))
        picture(Modifier.fillMaxWidth().weight(1f))
        // As much room under the picture as over it, so a picture standing on a baseline (Steps' bars) doesn't
        // touch the number.
        Spacer(Modifier.height(Space.S12))
    } else Spacer(Modifier.weight(1f))
    if (value == null && word != null) FigureWord(word)
    else if (value != null || dash) PictureNumber(value, unit, tag, textColor = text)
    val line = status.takeIf { tag == null || value == null }
    if (line != null) CardStatus(line, Space.S4, if (value == null) 2 else 1, color = text)
}

/** A Wide picture card under its title: the picture over or under the number, and the status in Secondary. */
// The picture is invoked from one lambda, run in the one branch of the two that applies, so it composes once.
@Suppress("SlotReused", "ComposeSlotReused")
@Composable
private fun ColumnScope.WidePictureBody(
    value: String?, unit: String?, tag: NewsTag?, status: String?, picture: (@Composable (Modifier) -> Unit)?,
    pictureLast: Boolean, dash: Boolean,
) {
    val numberAndStatus: @Composable () -> Unit = {
        if (value != null || dash) PictureNumber(value, unit, tag, Modifier.padding(top = Space.S12))
        if (status != null) CardStatus(status, Space.S8, 2)
    }
    val drawn: @Composable () -> Unit = {
        val size = if (pictureLast) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(WidePictureHeight)
        if (picture != null) picture(Modifier.padding(top = Space.S12).then(size))
    }
    // The picture goes first, or after the number.
    if (pictureLast) {
        numberAndStatus()
        drawn()
    } else {
        drawn()
        numberAndStatus()
    }
}

/**
 * The one "no data" look on Today (P8): the waiting dash at figure size, as every number's place says nothing yet, and
 * the state (Learning, No reading yet, After a night) as a small word under it. A word never takes the figure's size,
 * so it can't fill or wrap a Small at larger font sizes.
 */
@Composable
internal fun FigureWord(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        WaitingDash(Modifier.padding(vertical = Space.S8), onTile = true)
        CardStatus(text, Space.S4, 2)
    }
}

/** The size a Today picture card draws at, from its grid [size]: Smalls small, everything else wide. */
internal fun pictureSize(size: CardSize): PictureSize = if (size == CardSize.Small) PictureSize.Small else PictureSize.Wide
