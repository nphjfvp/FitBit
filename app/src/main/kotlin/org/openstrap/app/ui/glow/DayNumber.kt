package org.openstrap.app.ui.glow

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import java.time.LocalDate
import kotlin.math.abs
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.components.Motion
import org.openstrap.app.ui.components.rememberAnimationsOn

/**
 * The hero's figure in dots, moving to the next day's rather than cutting. A figure that is a plain number counts from
 * the one shown to the new one, and when the two are close (a few points, which a count would only step through) it
 * rolls instead, the old one sliding out as the new one slides in. Never from zero, and not with the system's
 * animations off.
 *
 * [day] is the day [value] is for, which on a page that holds the last day's figures while the next day is worked out
 * (Energy, Load) is the held day, not the one just picked: the figure and its day arrive together, however late. Only
 * a change that comes with another day moves; a scrub or a live reading lands at once, and so does the first change on
 * a day whose figure came in the same as the last day's.
 */
@Composable
internal fun DayNumber(value: String, day: LocalDate?, modifier: Modifier = Modifier, size: BigNumber = BigNumber.Detail) {
    val animate = rememberAnimationsOn()
    val parsed = remember(value) { PlainNumber.parse(value) }
    val count = remember { Animatable(parsed?.number ?: 0f) }
    val shown = remember { Shown(value, day, parsed?.number) }
    val moving = day != shown.day && value != shown.text
    val from = if (count.isRunning) count.value else shown.number
    val to = parsed?.number
    val step = stepOf(animate && moving, from, to)
    SideEffect {
        shown.text = value
        shown.day = day
        shown.number = to
        if (step == Step.Count) shown.countFrom = from
    }
    LaunchedEffect(value, day) {
        if (to == null) return@LaunchedEffect
        if (step == Step.Count && from != null) {
            count.snapTo(from)
            count.animateTo(to, tween(COUNT_MS, easing = Motion.easing))
        } else {
            count.snapTo(to)
        }
        shown.countFrom = null
    }
    val up = (to ?: 0f) > (from ?: 0f)
    AnimatedContent(
        targetState = value, modifier = modifier, label = "day number",
        transitionSpec = {
            if (step == Step.Roll) roll(up) else ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
        },
    ) { text -> HaloBigNumber(countedText(text, value, parsed, count, step, from, shown.countFrom), size) }
}

/**
 * What the figure reads this frame: the count while it runs. Until it starts, its starting figure, so the new day's
 * number never shows for a frame before the count runs back up to it (2,500 to 4,500 read 4, then 2, then 4).
 */
private fun countedText(
    text: String, value: String, parsed: PlainNumber?, count: Animatable<Float, *>, step: Step, from: Float?, waiting: Float?,
): String {
    if (parsed == null || text != value) return text
    val at = when {
        count.isRunning -> count.value
        step == Step.Count -> from
        else -> waiting
    }
    return at?.let(parsed::write) ?: text
}

/** How a figure gets to the next day's: at once, counting through the numbers between, or rolling when they're close. */
private enum class Step { Land, Count, Roll }

private fun stepOf(moving: Boolean, from: Float?, to: Float?): Step = when {
    !moving || from == null || to == null -> Step.Land
    abs(to - from) < ROLL_BELOW -> Step.Roll
    else -> Step.Count
}

/** The figure last shown, the day it was for, and the figure a count starts from while it waits to run. */
private class Shown(var text: String, var day: LocalDate?, var number: Float?, var countFrom: Float? = null)

/** The old figure slides out one way and the new one in from the other, up for a higher one, with a fade. */
private fun roll(up: Boolean): ContentTransform {
    val slide = tween<IntOffset>(ROLL_MS, easing = Motion.easing)
    val fade = tween<Float>(ROLL_MS, easing = Motion.easing)
    val sign = if (up) 1 else -1
    return ContentTransform(
        slideInVertically(slide) { sign * it / ROLL_TRAVEL } + fadeIn(fade),
        slideOutVertically(slide) { -sign * it / ROLL_TRAVEL } + fadeOut(fade),
        sizeTransform = SizeTransform(clip = false),
    )
}

/** How long a figure takes to count to the next day's, and to roll; and a change under [ROLL_BELOW] rolls. */
private const val COUNT_MS = 600
private const val ROLL_MS = 320
private const val ROLL_BELOW = 25f

/** A roll travels a third of the figure's height. */
private const val ROLL_TRAVEL = 3

/** A whole part this many digits long is grouped by the dot font, so a plain number that long counts as grouped. */
private const val GROUPED_FROM_DIGITS = 4

/** A figure written as a plain number ("72", "8432", "26 120", "14.6"): its value, and how to write another like it. */
private class PlainNumber(val number: Float, decimals: Int, grouped: Boolean) {
    /** Made once, not on every frame of a count. Only the composition writes with it, on the main thread. */
    private val format = java.text.NumberFormat.getNumberInstance(Units.DOT_LOCALE).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
        isGroupingUsed = false
    }
    private val grouped = grouped

    /** Grouped the dot font's way ([Units.dotGrouped]) when the figure was. */
    fun write(n: Float): String = format.format(n.toDouble()).let { if (grouped) Units.dotGrouped(it) else it }

    companion object {
        private val SHAPE = Regex("""^(\d{1,3}([, \u2009]\d{3})+|\d+)(\.\d+)?$""")

        fun parse(text: String): PlainNumber? =
            if (!SHAPE.matches(text)) null
            // Grouped when it has a mark, or is long enough that the dot font would group it.
            else text.replace(",", "").replace(" ", "").replace(Units.DOT_GROUP_SPACE.toString(), "").let {
                PlainNumber(it.toFloat(), text.substringAfter('.', "").length, it.substringBefore('.').length >= GROUPED_FROM_DIGITS)
            }
    }
}
