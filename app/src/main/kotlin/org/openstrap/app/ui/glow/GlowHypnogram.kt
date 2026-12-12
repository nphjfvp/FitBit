package org.openstrap.app.ui.glow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstrap.app.ui.components.scrub
import org.openstrap.app.ui.glow.draw.hypnogramGeometry
import org.openstrap.app.ui.glow.draw.stageColor
import org.openstrap.app.presentation.StageSpan
import org.openstrap.app.ui.theme.Ink

/*
 * The hypnogram and the stage strip: a night of sleep as stages.
 */

/* ------------------------------------------------------------------------------------------------ */

/** How tall a stage run and its track stand on a coloured [GlowHypnogram]. */
private const val STAGE_RUN_DP = 8f

/**
 * A coloured hypnogram's rows as 8 dp tracks (white 6%) from [trackX] across, each run of a stage one bar as long as the
 * run in the stage's colour ([NightStages.join]), so the lengths of the stages read straight off the bars.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStageRuns(
    g: org.openstrap.app.ui.glow.draw.HypnogramGeometry,
    rowColors: List<Color>,
    trackX: Float,
) {
    val h = STAGE_RUN_DP.dp.toPx()
    val corner = CornerRadius(h / 2)
    g.rowY.indices.forEach { row ->
        drawRoundRect(Ink.Faint, Offset(trackX, g.rowY[row] - h / 2), Size(size.width - trackX, h), corner)
    }
    NightStages.joinStages(g.sorted).forEach { st ->
        val x0 = g.xOf(st.from)
        val x1 = g.xOf(st.to)
        drawRoundRect(
            rowColors.getOrNull(st.row) ?: Color.White, Offset(x0, g.rowY[st.row] - h / 2),
            Size((x1 - x0).coerceAtLeast(3.dp.toPx()), h), corner,
        )
    }
}

/** A stretch of sleep on a [GlowHypnogram]: start and end as fractions of the night, and its row. */
data class GlowStage(val from: Float, val to: Float, val row: Int)

/**
 * Sleep stages as solid bands in the stage colours ([rowColors]) on rows (row 0 at the top, e.g. Awake), each row a
 * track the runs fill.
 */
@Composable
fun GlowHypnogram(
    stages: List<GlowStage>,
    rowNames: List<String>,
    /** Each row's stage colour: every stage is a solid band in its colour with nothing joining them (the sleep hero, spec 2.7). */
    rowColors: List<Color>,
    modifier: Modifier = Modifier,
    height: Dp = 130.dp,
    labels: List<String> = emptyList(),
    /** The stage names down the left; too small a chart has no room for them, so it leaves them out. */
    showNames: Boolean = true,
    /** The part kept, as fractions of the chart: what's either side is dimmed (a sleep whose times the user moved). */
    kept: ClosedFloatingPointRange<Float>? = null,
    /** Text for the touch readout on a stage; null turns scrubbing off. */
    describe: ((GlowStage) -> String)? = null,
) {
    val m = rememberTextMeasurer()
    var touchX by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableStateOf(0f) }
    val nameWidth = with(androidx.compose.ui.platform.LocalDensity.current) { if (showNames) 46.dp.toPx() else 0f }
    val haptics = org.openstrap.app.ui.components.rememberHaptics()
    var lastStage by remember { mutableStateOf<Int?>(null) }
    Spacer(
        modifier.fillMaxWidth().height(height).onSizeChanged { width = it.width.toFloat() }.let {
            if (describe != null) it.scrub(stages) { x ->
                touchX = x
                // A tick each time the finger crosses into another stage (spec 3.6).
                val stage = x?.takeIf { width > nameWidth }?.let { tx ->
                    val f = (tx - nameWidth) / (width - nameWidth)
                    stages.indexOfFirst { f >= it.from && f <= it.to }.takeIf { it >= 0 }
                }
                if (stage != null && lastStage != null && stage != lastStage) haptics.perform(org.openstrap.app.ui.components.HapticEvent.ScrubStep)
                lastStage = if (x == null) null else stage ?: lastStage
            } else it
        }.drawWithCache {
            val nameW = if (showNames) 46.dp.toPx() else 0f
            // The shared hypnogram geometry ([hypnogramGeometry]), as a widget's chart draws it.
            val g = hypnogramGeometry(stages, rowNames.size, size.width, size.height, density, nameW, axis = labels.isNotEmpty())
                ?: return@drawWithCache nothing()
            val h = g.plotBottom
            val names = if (showNames) m.measureAll(rowNames) else emptyList()
            val axisLabels = m.measureAll(labels)
            onDrawBehind {
                // Each row is a track the runs fill (board HaloSleep).
                rowNames.indices.forEach { row ->
                    if (showNames) text(names[row], 0f, g.rowY[row] - 7.dp.toPx())
                }
                drawStageRuns(g, rowColors, nameW)
                if (kept != null) {
                    val dim = Ink.ScrimDeep
                    val a = g.xOf(kept.start.coerceIn(0f, 1f))
                    val b = g.xOf(kept.endInclusive.coerceIn(0f, 1f))
                    if (a > nameW) drawRect(dim, Offset(nameW, 0f), Size(a - nameW, h))
                    if (b < size.width) drawRect(dim, Offset(b, 0f), Size(size.width - b, h))
                }
                axisLabels.forEachIndexed { i, l ->
                    val f = if (axisLabels.size == 1) 0f else i / (axisLabels.size - 1f)
                    text(l, g.xOf(f), h + 4.dp.toPx(), align = f)
                }
                val tx = touchX
                if (describe != null && tx != null) {
                    val x = tx.coerceIn(nameW, size.width)
                    val f = (x - nameW) / (size.width - nameW)
                    // The stage under the finger, or the nearest one when the finger is in a gap.
                    val band = g.bands.firstOrNull { f >= it.stage.from && f < it.stage.to }
                        ?: g.bands.minBy { minOf(kotlin.math.abs(it.stage.from - f), kotlin.math.abs(it.stage.to - f)) }
                    guide(x, h)
                    readout(m, describe(band.stage), x, band.topLeft.y)
                }
            }
        },
    )
}

/* ------------------------------------------------------------------------------------------------ */

/**
 * A night or nap's stages laid flat (the nap hypnogram strip): one line from start to end, each stretch in its
 * stage's colour.
 */
@Composable
// The list arrives whole with each day or night and never changes in place. Kept from before its type moved to presentation.
fun StageStrip(spans: List<StageSpan>, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        // The same geometry a widget's strip is drawn from (widgets spec 6.2).
        org.openstrap.app.ui.glow.draw.stageStripSegments(spans, size.width, size.height).forEach { s ->
            drawLine(stageColor(s.stage), Offset(s.x0, size.height / 2), Offset(s.x1, size.height / 2), size.height, StrokeCap.Round)
        }
    }
}
