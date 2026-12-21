// The keyed effect reads the history anew each time the page opens.
@file:Suppress("UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.i18n.Strings
import org.openstrap.app.halo.MedPlan.Kind
import org.openstrap.app.ui.alarms.Wheel
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors
import java.util.Locale
import kotlin.math.roundToInt

/** The Elvanse planner: what is in the body now, a tap to log, today's entries, the modelled curve and what the body showed. */
@Composable
internal fun MedScreen(vm: MedViewModel, contentPadding: PaddingValues, onBack: () -> Unit, onCurves: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    LaunchedEffect(vm) { vm.refresh() }
    val state by vm.state.collectAsStateWithLifecycle()
    val lessons by vm.lessons.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<Boolean?>(null) }
    val s = state
    if (s != null) {
        sheet?.let { max ->
            MgSheet(max, if (max) s.max ?: NO_MAX else s.dose, { sheet = null }) { mg ->
                if (max) vm.setMax(mg.takeIf { it != NO_MAX }) else vm.setDose(mg)
                sheet = null
            }
        }
    }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_med_title), onBack) }
        blocked?.let { item { HaloBanner(BannerKind.Warn, stringResource(R.string.halo_med_blocked, it)) } }
        if (s == null) return@HaloPageList
        item { NowCard(s) }
        item { TakeGroup(s, vm::take) }
        if (s.today.isNotEmpty()) item { TodayGroup(s, vm::remove) }
        item { CurveGroup(s, onCurves) }
        lessons?.let { item { BodyGroup(it) } }
        item {
            PageGroup(
                heading = stringResource(R.string.halo_med_settings_group), footnote = stringResource(R.string.halo_med_settings_note),
            ) {
                NavRow(stringResource(R.string.halo_med_dose), mgText(s.dose), onClick = { sheet = false }, divider = false)
                NavRow(stringResource(R.string.halo_med_max), maxText(s.max ?: NO_MAX), onClick = { sheet = true })
            }
        }
    }
}

/** What is in the body right now, by the model, and what was taken today. */
@Composable
private fun NowCard(s: MedState) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_med_now)) }) {
        HaloFigures(
            listOf(
                percent(s.level).toString() to stringResource(R.string.halo_med_fig_level),
                s.caffeine.roundToInt().toString() to stringResource(R.string.halo_med_caffeine_lesson),
                s.takenMg.toString() to stringResource(R.string.halo_med_fig_taken),
            ),
            units = listOf(PCT, MG, MG),
        )
        HaloNote(
            if (s.max != null) stringResource(R.string.halo_med_taken, s.takenMg, s.max)
            else stringResource(R.string.halo_med_taken_open, s.takenMg),
        )
    }
}

@Composable
private fun TakeGroup(s: MedState, onTake: (Kind, Int) -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_med_log_group)) {
        val half = s.dose / 2
        ActionRow(
            stringResource(R.string.halo_med_take, s.dose), { onTake(Kind.Elvanse, s.dose) }, icon = AppIcons.Capsule, divider = false,
        )
        ActionRow(stringResource(R.string.halo_med_topup, half), { onTake(Kind.Elvanse, half) }, icon = AppIcons.Plus)
        ActionRow(stringResource(R.string.halo_med_caffeine), { onTake(Kind.Caffeine, 0) }, icon = AppIcons.Cup)
        ActionRow(stringResource(R.string.halo_med_tyrosine), { onTake(Kind.Tyrosine, 0) }, icon = AppIcons.Flask)
    }
}

@Composable
private fun TodayGroup(s: MedState, onRemove: (MedPlan.Intake) -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_med_today_group)) {
        s.today.asReversed().forEachIndexed { i, e ->
            val name = when (e.kind) {
                Kind.Elvanse -> stringResource(R.string.halo_med_entry_elvanse, e.mg)
                Kind.Caffeine -> stringResource(R.string.halo_med_caffeine_lesson)
                Kind.Tyrosine -> stringResource(R.string.halo_coach_kind_tyrosine)
            }
            val delete = stringResource(R.string.halo_med_delete)
            ItemRow(name, timeText(e.at), action = delete, onAction = { onRemove(e) }, divider = i > 0)
        }
    }
}

@Composable
private fun CurveGroup(s: MedState, onCurves: () -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_med_curve_group), footnote = stringResource(R.string.halo_med_curve_note)) {
        val d = s.day
        if (d == null) {
            RowNote(stringResource(R.string.halo_med_curve_none))
        } else {
            NavRow(
                stringResource(R.string.halo_med_onset), d.onset?.let(::timeText) ?: stringResource(R.string.halo_med_onset_none),
                divider = false,
            )
            NavRow(
                stringResource(R.string.halo_med_peak),
                stringResource(R.string.halo_med_peak_value, timeText(d.peak), percent(d.peakLevel)),
            )
            NavRow(stringResource(R.string.halo_med_fading), timeText(d.fading))
            NavRow(
                stringResource(R.string.halo_med_bed, timeText(s.bedtime)),
                stringResource(R.string.halo_med_bed_value, percent(d.bedLevel), percent(d.usualBedLevel)),
                below = true,
            )
        }
        NavRow(stringResource(R.string.halo_med_caffeine_stop), timeText(s.caffeineStop))
        if (d?.lateCaffeine == true) RowNote(
            stringResource(R.string.halo_med_caffeine_late, timeText(s.caffeineStop)), color = MetricColors.warn,
        )
        NavRow(stringResource(R.string.halo_curves_open), onClick = onCurves, icon = AppIcons.ChartBar)
    }
}

@Composable
private fun BodyGroup(l: MedLessons) {
    PageGroup(heading = stringResource(R.string.halo_med_body_group), footnote = stringResource(R.string.halo_med_body_note)) {
        val f = l.felt
        val felt = when {
            f == null -> stringResource(R.string.halo_med_felt_learning)
            f.endHours == null -> stringResource(R.string.halo_med_felt_open, hours(f.peakHours), f.rise.roundToInt(), f.days)
            else -> stringResource(R.string.halo_med_felt_value, hours(f.peakHours), f.rise.roundToInt(), hours(f.endHours), f.days)
        }
        NavRow(stringResource(R.string.halo_med_felt), felt, below = true, divider = false)
        NavRow(stringResource(R.string.halo_med_topup_lesson), lessonText(l.topUp), below = true)
        NavRow(stringResource(R.string.halo_med_caffeine_lesson), lessonText(l.caffeine), below = true)
    }
}

@Composable
@ReadOnlyComposable
private fun lessonText(l: MedPlan.Lesson?): String {
    val ok = l?.latestOk
    return when {
        l == null -> stringResource(R.string.halo_med_lesson_learning)
        ok == null -> stringResource(R.string.halo_med_lesson_late, l.nights)
        else -> stringResource(R.string.halo_med_lesson_value, clockText(ok / MINUTES_AN_HOUR, ok % MINUTES_AN_HOUR), l.nights)
    }
}

@Composable
private fun MgSheet(max: Boolean, initial: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var value by remember { mutableIntStateOf(initial) }
    HaloSheet(
        onDismiss, stringResource(if (max) R.string.halo_med_max else R.string.halo_med_dose),
        footer = { SaveButtons(onDismiss) { onSave(value) } },
    ) {
        Wheel(if (max) MAX_CHOICES else DOSE_CHOICES, value, { value = it }, ::maxText)
    }
}

internal fun mgText(mg: Int) = Strings.app.format(R.string.halo_med_mg, mg)

private fun maxText(mg: Int) = if (mg == NO_MAX) Strings.app.get(R.string.halo_med_max_none) else mgText(mg)

/** A level against one dose's peak, in percent. */
internal fun percent(level: Float) = (level * PERCENT).roundToInt()

private fun hours(h: Float) = String.format(Locale.GERMANY, "%.1f", h)

internal const val PCT = "%"
internal const val MG = "mg"
private const val PERCENT = 100
private const val NO_MAX = 0
private val DOSE_CHOICES = (10..70 step 5).toList()
private val MAX_CHOICES = listOf(NO_MAX) + (10..140 step 5)
