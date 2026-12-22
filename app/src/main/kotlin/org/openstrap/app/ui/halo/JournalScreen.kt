@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding", "MatchingDeclarationName")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.HealthCheck.Pattern
import org.openstrap.app.halo.MedPlan.Kind
import org.openstrap.app.halo.spanText
import org.openstrap.app.halo.tipText
import org.openstrap.app.i18n.Strings
import org.openstrap.app.ui.device.PageRowKeys
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.RowLead
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.glow.RowTrail
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space
import kotlin.math.roundToInt

/** The view models the journal tab reads, the same ones its pages use. */
internal class JournalModels(
    val med: MedViewModel,
    val lifts: LiftsViewModel,
    val blood: BloodViewModel,
    val halo: HaloViewModel,
    val diary: DiaryViewModel,
)

/**
 * The journal tab: everything you log yourself and what Halo makes of it, one tap from anywhere. [onOpen] takes the
 * page's row key ([PageRowKeys]). Only while it's [showing] does it read the history, which takes a moment.
 */
@Composable
internal fun JournalScreen(
    models: JournalModels,
    showing: Boolean,
    header: @Composable () -> Unit,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
) {
    LifecycleResumeEffect(showing) {
        if (showing) {
            models.med.refresh()
            models.halo.refreshHealth()
        }
        onPauseOrDispose { }
    }
    val blocked by models.med.blocked.collectAsStateWithLifecycle()
    HaloPageList(contentPadding) {
        item { header() }
        blocked?.let { item { HaloBanner(BannerKind.Warn, stringResource(R.string.halo_med_blocked, it)) } }
        item { MorningCard(models.halo) }
        item { DiaryCard(models.diary) { onOpen(PageRowKeys.DIARY) } }
        item { MedTiles(models.med) { onOpen(PageRowKeys.MED) } }
        item { GymCard(models.lifts) { onOpen(PageRowKeys.LIFTS) } }
        item { ReviewRows(models, onOpen) }
        item {
            PageGroup {
                HaloRow(
                    stringResource(R.string.halo_title), lead = RowLead.tile(AppIcons.Vibrate),
                    line = { RowLine(stringResource(R.string.halo_row_note)) }, trail = { RowTrail.Chevron() },
                    onClick = { onOpen(PageRowKeys.HALO) }, divider = false,
                )
            }
        }
    }
}

/** What could go better: one thing each about the last day, weeks and month. */
@Composable
private fun MorningCard(vm: HaloViewModel) {
    val tips by vm.tips.collectAsStateWithLifecycle()
    val shown = tips ?: return
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_morning_title)) }) {
        if (shown.isEmpty()) HaloNote(stringResource(R.string.halo_morning_fine))
        for (h in shown) Column {
            Text(spanText(h.span), color = GlowType.noteColor, style = GlowType.secondary)
            Text(tipText(h), color = Color.White, style = GlowType.body)
        }
    }
}

/** Elvanse and caffeine side by side: what is in the body now, what was taken, and a button to log the usual one. */
@Composable
private fun MedTiles(vm: MedViewModel, onOpen: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val elvanse = s.today.lastOrNull { it.kind == Kind.Elvanse }
    val cup = s.today.lastOrNull { it.kind == Kind.Caffeine }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S12)) {
        Tile(
            stringResource(R.string.halo_med_fig_level), percent(s.level).toString() to PCT,
            if (s.max != null) stringResource(R.string.halo_med_taken, s.takenMg, s.max)
            else stringResource(R.string.halo_journal_taken, s.takenMg),
            lastText(elvanse?.at), mgText(s.dose), AppIcons.Capsule, onOpen, { vm.take(Kind.Elvanse, s.dose) }, Modifier.weight(1f),
        )
        Tile(
            stringResource(R.string.halo_med_caffeine_lesson), s.caffeine.roundToInt().toString() to MG,
            stringResource(R.string.halo_journal_until, timeText(s.caffeineStop)),
            lastText(cup?.at), stringResource(R.string.halo_journal_cup), AppIcons.Cup, onOpen, { vm.take(Kind.Caffeine, 0) },
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun lastText(at: Long?): String =
    if (at == null) stringResource(R.string.halo_journal_nothing) else stringResource(R.string.halo_journal_last, timeText(at))

// One value per line of the tile.
@Suppress("LongParameterList")
@Composable
private fun Tile(
    title: String,
    figure: Pair<String, String>,
    note: String,
    last: String,
    action: String,
    icon: ImageVector,
    onOpen: () -> Unit,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HaloCard(modifier, onClick = onOpen, title = { HaloTitle(title) }) {
        HaloFigures(listOf(figure.first to stringResource(R.string.halo_med_now)), units = listOf(figure.second))
        // One line each, so the two tiles stay equally high.
        for (line in listOf(note, last)) Text(
            line, color = GlowType.noteColor, style = GlowType.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        HaloButton(action, onAction, Modifier.fillMaxWidth(), size = HaloButtonSize.Card, icon = icon)
    }
}

/** The workout under way, or the last one done and a button to start the next. */
@Composable
private fun GymCard(vm: LiftsViewModel, onOpen: () -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    active?.let {
        RunningCard(it, onOpen)
        return
    }
    val last = log.orEmpty().lastOrNull { it.end != null }
    HaloCard(onClick = onOpen, title = { HaloTitle(stringResource(R.string.halo_lifts_title)) }) {
        HaloNote(
            if (last == null) stringResource(R.string.halo_lifts_none)
            else stringResource(R.string.halo_journal_workout, dayText(last.date, vm.today()), namesText(last.exercises)),
        )
        HaloButton(
            stringResource(R.string.halo_lifts_start),
            {
                vm.start()
                onOpen()
            },
            Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}

/** What Halo makes of the entries and the strap's data, each row with its newest result. */
@Composable
private fun ReviewRows(models: JournalModels, onOpen: (String) -> Unit) {
    val health by models.halo.health.collectAsStateWithLifecycle()
    val values by models.blood.values.collectAsStateWithLifecycle()
    val stands = health?.report?.let { it.pattern != Pattern.Normal } == true
    PageGroup {
        ReviewRow(
            stringResource(R.string.halo_health_group), healthTitle(health), AppIcons.Heartbeat,
            if (stands) MetricColors.warn else MetricColors.readiness, { onOpen(PageRowKeys.HEALTH_CHECK) }, divider = false,
        )
        ReviewRow(
            stringResource(R.string.halo_curves_title), stringResource(R.string.halo_curves_row_note), AppIcons.ChartBar,
            MetricColors.sleepRem, { onOpen(PageRowKeys.CURVES) },
        )
        ReviewRow(
            stringResource(R.string.halo_blood_title), bloodText(values), AppIcons.Drop, MetricColors.heart, { onOpen(PageRowKeys.BLOOD) },
        )
        ReviewRow(
            stringResource(R.string.halo_breath_title), stringResource(R.string.halo_breath_row_note), AppIcons.Lungs, MetricColors.hrv,
            { onOpen(PageRowKeys.BREATH) },
        )
        ReviewRow(
            stringResource(R.string.halo_mandarin_title), stringResource(R.string.halo_mandarin_row_note), AppIcons.PersonArmsSpread,
            MetricColors.steps, { onOpen(PageRowKeys.MANDARIN) },
        )
        ReviewRow(
            stringResource(R.string.halo_coach_title), stringResource(R.string.halo_coach_row_note), AppIcons.Brain02,
            MetricColors.spo2, { onOpen(PageRowKeys.COACH) },
        )
    }
}

@Composable
private fun ReviewRow(title: String, line: String, icon: ImageVector, ink: Color, onClick: () -> Unit, divider: Boolean = true) =
    HaloRow(
        title, lead = RowLead.tile(icon, ink), line = { RowLine(line) }, trail = { RowTrail.Chevron() }, onClick = onClick,
        divider = divider,
    )

private fun bloodText(values: List<Blood.Value>): String {
    val newest = Blood.byName(values).map { it.last() }
    if (newest.isEmpty()) return Strings.app.get(R.string.halo_blood_row_note)
    val out = newest.count { it.flag != null }
    val day = newest.maxOf { it.date }.format(DAY)
    return if (out == 0) Strings.app.format(R.string.halo_journal_blood_fine, day)
    else Strings.app.format(R.string.halo_journal_blood, day, out)
}
