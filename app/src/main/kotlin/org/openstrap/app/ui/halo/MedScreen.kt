package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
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
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.ui.alarms.Wheel
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** The Elvanse planner, opened from the Halo page: today's log, the modelled curve, and what the body showed. */
@Composable
internal fun MedScreen(vm: MedViewModel, contentPadding: PaddingValues, onBack: () -> Unit, onCurves: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val state by vm.state.collectAsStateWithLifecycle()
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
        item { LogGroup(s, vm::take, vm::remove) }
        item { CurveGroup(s, onCurves) }
        item { BodyGroup(s) }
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

@Composable
private fun LogGroup(s: MedState, onTake: (Kind, Int) -> Unit, onRemove: (MedPlan.Intake) -> Unit) {
    val taken = if (s.max != null) stringResource(R.string.halo_med_taken, s.takenMg, s.max)
    else stringResource(R.string.halo_med_taken_open, s.takenMg)
    PageGroup(heading = stringResource(R.string.halo_med_log_group), footnote = taken) {
        ActionRow(stringResource(R.string.halo_med_take, s.dose), { onTake(Kind.Elvanse, s.dose) }, divider = false)
        ActionRow(stringResource(R.string.halo_med_topup, s.dose / 2), { onTake(Kind.Elvanse, s.dose / 2) })
        ActionRow(stringResource(R.string.halo_med_caffeine), { onTake(Kind.Caffeine, 0) })
        ActionRow(stringResource(R.string.halo_med_tyrosine), { onTake(Kind.Tyrosine, 0) })
        if (s.today.isEmpty()) HaloNote(stringResource(R.string.halo_med_none))
        for (i in s.today.asReversed()) {
            val name = when (i.kind) {
                Kind.Elvanse -> stringResource(R.string.halo_med_entry_elvanse, i.mg)
                Kind.Caffeine -> stringResource(R.string.halo_med_caffeine_lesson)
                Kind.Tyrosine -> stringResource(R.string.halo_med_tyrosine)
            }
            ItemRow(name, timeText(i.at), action = stringResource(R.string.halo_med_delete), onAction = { onRemove(i) })
        }
    }
}

@Composable
private fun CurveGroup(s: MedState, onCurves: () -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_med_curve_group), footnote = stringResource(R.string.halo_med_curve_note)) {
        NavRow(stringResource(R.string.halo_curves_open), onClick = onCurves, divider = false)
        val d = s.day
        if (d == null) {
            HaloNote(stringResource(R.string.halo_med_curve_none))
        } else {
            NavRow(stringResource(R.string.halo_med_onset), timeText(d.onset))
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
        val stop = d?.caffeineStop ?: (s.bedtime - MedPlan.CAFFEINE_STOP_S)
        NavRow(stringResource(R.string.halo_med_caffeine_stop), timeText(stop))
        if (d?.lateCaffeine == true) HaloNote(stringResource(R.string.halo_med_caffeine_late, timeText(stop)))
    }
}

@Composable
private fun BodyGroup(s: MedState) {
    PageGroup(heading = stringResource(R.string.halo_med_body_group), footnote = stringResource(R.string.halo_med_body_note)) {
        val f = s.felt
        val felt = when {
            f == null -> stringResource(R.string.halo_med_felt_learning)
            f.endHours == null -> stringResource(R.string.halo_med_felt_open, hours(f.peakHours), f.rise.roundToInt(), f.days)
            else -> stringResource(R.string.halo_med_felt_value, hours(f.peakHours), f.rise.roundToInt(), hours(f.endHours), f.days)
        }
        NavRow(stringResource(R.string.halo_med_felt), felt, below = true, divider = false)
        NavRow(stringResource(R.string.halo_med_topup_lesson), lessonText(s.topUp), below = true)
        NavRow(stringResource(R.string.halo_med_caffeine_lesson), lessonText(s.caffeine), below = true)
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
    HaloSheet(onDismiss, stringResource(if (max) R.string.halo_med_max else R.string.halo_med_dose)) {
        Wheel(if (max) MAX_CHOICES else DOSE_CHOICES, value, { value = it }, ::maxText)
        ButtonPair(stringResource(R.string.you_action_cancel), onDismiss, stringResource(R.string.you_action_save), { onSave(value) })
    }
}

private fun mgText(mg: Int) = Strings.app.format(R.string.halo_med_mg, mg)

private fun maxText(mg: Int) = if (mg == NO_MAX) Strings.app.get(R.string.halo_med_max_none) else mgText(mg)

private fun timeText(at: Long) = TimeOfDay.format(Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalTime())

private fun percent(level: Float) = (level * PERCENT).roundToInt()

private fun hours(h: Float) = String.format(Locale.GERMANY, "%.1f", h)

private const val PERCENT = 100
private const val NO_MAX = 0
private val DOSE_CHOICES = (10..70 step 5).toList()
private val MAX_CHOICES = listOf(NO_MAX) + (10..140 step 5)
