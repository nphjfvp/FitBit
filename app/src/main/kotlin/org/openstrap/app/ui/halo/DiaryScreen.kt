@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Diary
import org.openstrap.app.halo.Diary.Measure
import org.openstrap.app.halo.length
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.FactRow
import org.openstrap.app.ui.glow.GlowSegments
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowTrail
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.Space
import java.time.LocalDate
import kotlin.math.roundToInt

/** Today's entry on the journal tab: how it was in one tap, the rest a tap further. */
@Composable
internal fun DiaryCard(vm: DiaryViewModel, onOpen: () -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val today = vm.today()
    val entry = log.firstOrNull { it.day == today }
    HaloCard(onClick = onOpen, title = { HaloTitle(stringResource(R.string.halo_diary_question)) }) {
        MoodRow(entry?.mood) { vm.setMood(today, it) }
        if (entry != null) HaloNote(
            when {
                entry.nothing -> stringResource(R.string.halo_diary_nothing)
                entry.answers.isEmpty() -> stringResource(R.string.halo_diary_more)
                else -> entry.yes.joinToString()
            },
        )
    }
}

/** How a day was, from 1 to 5; the chosen one again takes it back. */
@Composable
private fun MoodRow(mood: Int?, onPick: (Int?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.S4)) {
    GlowSegments((1..MOODS).map { "$it" }, (mood ?: 0) - 1, { onPick((it + 1).takeIf { m -> m != mood }) })
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.S8), Arrangement.SpaceBetween) {
        for (end in listOf(R.string.halo_diary_bad, R.string.halo_diary_good)) {
            Text(stringResource(end), color = GlowType.noteColor, style = GlowType.secondary)
        }
    }
}

/** The diary: today or yesterday in a few taps, what Halo knows by itself, and what goes with what. */
@Composable
internal fun DiaryScreen(vm: DiaryViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    BackHandler(onBack = onBack)
    val findings by vm.findings.collectAsStateWithLifecycle()
    var yesterday by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val day = if (yesterday) vm.today().minusDays(1) else vm.today()
    if (editing) QuestionsSheet(vm) { editing = false }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_diary_title), onBack) }
        item {
            GlowSegments(
                listOf(stringResource(R.string.halo_diary_today), stringResource(R.string.halo_diary_yesterday)), if (yesterday) 1 else 0,
                { yesterday = it == 1 },
            )
        }
        item { EntryCard(vm, day) { editing = true } }
        item { KnownCard(vm, day) }
        findings?.let { all ->
            val (enough, few) = all.partition { it.effects.isNotEmpty() }
            val (clear, unclear) = enough.partition { f -> f.effects.any { it.clear } }
            item { FindingsCard(unclear.map { it.tag }, few, any = clear.isNotEmpty()) }
            items(clear.size) { FindingCard(clear[it]) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryCard(vm: DiaryViewModel, day: LocalDate, onEdit: () -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val entry = log.firstOrNull { it.day == day }
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_diary_question)) }) {
        MoodRow(entry?.mood) { vm.setMood(day, it) }
        HaloNote(stringResource(R.string.halo_diary_happened))
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.S8), Arrangement.spacedBy(Space.S8)) {
            for (tag in tags) HaloChip(
                tag, { vm.toggle(day, tag) }, variant = ChipVariant.Choice, size = ChipSize.Main,
                selected = entry?.answers?.get(tag) == true,
            )
            HaloChip(
                stringResource(R.string.halo_diary_nothing), { vm.nothing(day) }, variant = ChipVariant.Choice, size = ChipSize.Main,
                selected = entry?.nothing == true,
            )
        }
        ActionRow(stringResource(R.string.halo_diary_edit), onEdit, icon = AppIcons.PencilEdit, divider = false)
        HaloNote(stringResource(R.string.halo_diary_note))
    }
}

/** What needs no tap: trainings, steps and coffee, as far as they're known of [day]. */
@Composable
private fun KnownCard(vm: DiaryViewModel, day: LocalDate) {
    val known by vm.known.collectAsStateWithLifecycle()
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_diary_known)) }) {
        for (k in Diary.Known.entries) FactRow(
            stringResource(k.label),
            stringResource(
                when (known?.get(k)?.get(day)) {
                    true -> R.string.halo_diary_yes
                    false -> R.string.halo_diary_no
                    null -> R.string.halo_diary_open
                },
            ),
        )
    }
}

/** How to read the comparison, and what it can't say yet: no [unclear] difference, or too [few] days. */
@Composable
private fun FindingsCard(unclear: List<String>, few: List<Diary.Finding>, any: Boolean) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_diary_findings)) }) {
        HaloNote(stringResource(if (any) R.string.halo_diary_findings_note else R.string.halo_diary_findings_none, Diary.LEAST))
        if (unclear.isNotEmpty()) HaloNote(stringResource(R.string.halo_diary_unclear, unclear.joinToString()))
        for (f in few) FactRow(f.tag, stringResource(R.string.halo_diary_days, f.yes, f.no))
    }
}

/** Something that goes with a clear difference: each measure on the days with it and without. */
@Composable
private fun FindingCard(f: Diary.Finding) {
    HaloCard(title = { HaloTitle(f.tag) }) {
        HaloNote(stringResource(R.string.halo_diary_days, f.yes, f.no))
        for (e in f.effects) FactRow(
            stringResource(
                when (e.measure) {
                    Measure.Mood -> R.string.halo_diary_mood
                    Measure.Sleep -> R.string.halo_diary_sleep
                    Measure.Pulse -> R.string.halo_diary_pulse
                    Measure.Hrv -> R.string.halo_diary_hrv
                },
            ),
            if (e.clear) stringResource(R.string.halo_diary_instead, amount(e.measure, e.with), amount(e.measure, e.without))
            else stringResource(R.string.halo_diary_same),
        )
    }
}

private fun amount(m: Measure, v: Double): String = when (m) {
    Measure.Mood -> bloodNumber((v * TENTHS).roundToInt() / TENTHS)
    Measure.Sleep -> length(v.roundToInt())
    Measure.Pulse, Measure.Hrv -> v.roundToInt().toString()
}

/** The questions asked each day: take one away or add your own. */
@Composable
private fun QuestionsSheet(vm: DiaryViewModel, onDismiss: () -> Unit) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    if (adding) TextSheet(stringResource(R.string.halo_diary_own), "", stringResource(R.string.halo_diary_own_hint), { adding = false }) {
        vm.addTag(it)
        adding = false
    } else HaloSheet(onDismiss, stringResource(R.string.halo_diary_edit), stringResource(R.string.halo_diary_edit_note)) {
        PageGroup {
            tags.forEachIndexed { i, tag ->
                HaloRow(
                    tag, trail = { RowTrail.Action(stringResource(R.string.halo_diary_remove), { vm.removeTag(tag) }) }, divider = i > 0,
                )
            }
            ActionRow(stringResource(R.string.halo_diary_own), { adding = true }, icon = AppIcons.Plus, divider = tags.isNotEmpty())
        }
    }
}

private const val MOODS = 5
private const val TENTHS = 10.0
