@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Curves
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.ui.components.scrub
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.draw.ChartInk
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** A curve that can be laid over the others, in its colour. */
private enum class CurveLine(val color: Color) {
    Heart(MetricColors.heart),
    Elvanse(MetricColors.sleepRem),
    Caffeine(MetricColors.sleepAwake),
}

/** One day's heart rate, Elvanse level and caffeine over each other, read by dragging, and a question about it for the coach. */
@Composable
internal fun CurvesScreen(
    vm: CurvesViewModel,
    coach: CoachViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onCoach: () -> Unit,
) {
    BackHandler(onBack = onBack)
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_curves_title), onBack) }
        item { ChartGroup(vm) }
        item { AskGroup(vm, coach, onCoach) }
    }
}

@Composable
private fun ChartGroup(vm: CurvesViewModel) {
    val date by vm.date.collectAsStateWithLifecycle()
    val loaded by vm.day.collectAsStateWithLifecycle()
    var shown by rememberSaveable { mutableStateOf(CurveLine.entries.map { it.name }) }
    var at by rememberSaveable(date) { mutableStateOf<Int?>(null) }
    val day = loaded?.takeIf { it.date == date }
    PageGroup(footnote = stringResource(R.string.halo_curves_note)) {
        Row(Modifier.fillMaxWidth().padding(vertical = Space.S8), Arrangement.spacedBy(Space.S8), Alignment.CenterVertically) {
            HaloChip(stringResource(R.string.halo_curves_before), { vm.shift(-1) }, variant = ChipVariant.Outline)
            Text(
                if (vm.isToday(date)) stringResource(R.string.halo_curves_today) else date.format(DAY),
                Modifier.weight(1f), color = Color.White, style = GlowType.body,
            )
            val after = stringResource(R.string.halo_curves_after)
            HaloChip(after, { vm.shift(1) }, variant = ChipVariant.Outline, enabled = !vm.isToday(date))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (line in CurveLine.entries) {
                val on = line.name in shown
                HaloChip(
                    lineName(line), { shown = if (on) shown - line.name else shown + line.name }, Modifier.weight(1f),
                    ChipVariant.Choice, ChipSize.Main, selected = on, dot = line.color,
                )
            }
        }
        if (day == null) {
            HaloNote(stringResource(R.string.halo_curves_loading))
            return@PageGroup
        }
        val lines = CurveLine.entries.filter { it.name in shown }
        var width by remember { mutableFloatStateOf(1f) }
        val chart = Modifier.fillMaxWidth().height(CHART_DP.dp).padding(vertical = Space.S8)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            // Lifting the finger keeps the last reading on screen.
            .scrub(day) { x -> x?.let { at = (it.coerceIn(0f, width) / width * (Curves.STEPS - 1)).roundToInt() } }
        Canvas(chart) {
            grid()
            day.taken.forEach { i ->
                val x = (i.at - day.from).toFloat() / (Curves.STEPS * Curves.STEP_S) * size.width
                val ink = if (i.kind == MedPlan.Kind.Caffeine) CurveLine.Caffeine.color else CurveLine.Elvanse.color
                drawLine(ink, Offset(x, size.height), Offset(x, size.height - TICK_DP.dp.toPx()), STROKE_DP.dp.toPx())
            }
            for (line in lines) {
                val (values, scale) = scaled(day, line)
                curve(values, scale, line.color)
            }
            at?.let { i ->
                val x = i / (Curves.STEPS - 1f) * size.width
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (h in HOUR_LABELS) Text(h.toString(), color = GlowType.noteColor, style = GlowType.secondary)
        }
        HaloNote(at?.let { readout(day, it, lines) } ?: stringResource(R.string.halo_curves_drag))
    }
}

@Composable
private fun AskGroup(vm: CurvesViewModel, coach: CoachViewModel, onCoach: () -> Unit) {
    val day by vm.day.collectAsStateWithLifecycle()
    val busy by coach.busy.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    val ask = { q: String ->
        day?.let { coach.send(q, Curves.json(it)) }
        text = ""
        onCoach()
    }
    PageGroup(Modifier.padding(top = Space.S8), heading = stringResource(R.string.halo_curves_ask_group)) {
        val quick = stringResource(R.string.halo_curves_ask_quick)
        ActionRow(quick, { ask(quick) }, enabled = day != null && !busy, divider = false)
        PageField(
            text, { text = it }, label = null, placeholder = stringResource(R.string.halo_curves_ask_hint),
            modifier = Modifier.padding(vertical = Space.S8),
        )
        ActionRow(stringResource(R.string.halo_coach_send), { ask(text) }, enabled = day != null && !busy && text.isNotBlank(), busy = busy)
    }
}

/** Faint rows at a quarter, half and three quarters, and columns every six hours. */
private fun DrawScope.grid() {
    for (k in 1 until GRID_PARTS) {
        val y = size.height * k / GRID_PARTS
        drawLine(ChartInk.Grid, Offset(0f, y), Offset(size.width, y), ChartInk.HAIRLINE_DP.dp.toPx())
        val x = size.width * k / GRID_PARTS
        drawLine(ChartInk.Grid, Offset(x, 0f), Offset(x, size.height), ChartInk.HAIRLINE_DP.dp.toPx())
    }
}

/** [values] across the height from [scale]'s low to its high; a gap breaks the line. */
private fun DrawScope.curve(values: List<Float?>, scale: ClosedFloatingPointRange<Float>, color: Color) {
    val lo = scale.start
    val hi = scale.endInclusive.let { if (it - lo < 1f) lo + 1f else it }
    val inset = STROKE_DP.dp.toPx()
    val path = Path()
    var drawing = false
    values.forEachIndexed { i, v ->
        if (v == null) {
            drawing = false
            return@forEachIndexed
        }
        val x = i / (values.size - 1f) * size.width
        val y = inset + (hi - v) / (hi - lo) * (size.height - 2 * inset)
        if (drawing) path.lineTo(x, y) else path.moveTo(x, y)
        drawing = true
    }
    drawPath(path, color, style = Stroke(STROKE_DP.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * A line's values and its own scale: the heart from its low to its high, Elvanse from none to at least one dose's
 * peak, caffeine from none to at least a cup, so a small amount looks small.
 */
private fun scaled(day: Curves.Day, line: CurveLine): Pair<List<Float?>, ClosedFloatingPointRange<Float>> = when (line) {
    CurveLine.Heart -> day.heart to day.heart.filterNotNull().let { h -> if (h.isEmpty()) 0f..1f else h.min()..h.max() }
    CurveLine.Elvanse -> day.elvanse to 0f..maxOf(1f, day.elvanse.max())
    CurveLine.Caffeine -> day.caffeine to 0f..maxOf(MedPlan.CUP_MG.toFloat(), day.caffeine.max())
}

private fun readout(day: Curves.Day, i: Int, lines: List<CurveLine>): String {
    val parts = lines.mapNotNull { line ->
        when (line) {
            CurveLine.Heart -> day.heart[i]?.let { Strings.app.format(R.string.halo_curves_heart_value, it.roundToInt()) }
            CurveLine.Elvanse -> Strings.app.format(R.string.halo_curves_elvanse_value, (day.elvanse[i] * PERCENT).roundToInt())
            CurveLine.Caffeine -> Strings.app.format(R.string.halo_curves_caffeine_value, day.caffeine[i].roundToInt())
        }
    }
    val time = TimeOfDay.format(LocalTime.MIDNIGHT.plusSeconds(i * Curves.STEP_S))
    return Strings.app.format(R.string.halo_curves_at, time, parts.joinToString())
}

@Composable
@ReadOnlyComposable
private fun lineName(line: CurveLine) = stringResource(
    when (line) {
        CurveLine.Heart -> R.string.halo_curves_heart
        CurveLine.Elvanse -> R.string.halo_curves_elvanse
        CurveLine.Caffeine -> R.string.halo_curves_caffeine
    },
)

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d.M.uuuu")
private val HOUR_LABELS = listOf(0, 6, 12, 18, 24)
private const val CHART_DP = 240
private const val STROKE_DP = 2
private const val TICK_DP = 10
private const val PERCENT = 100
private const val GRID_PARTS = 4
