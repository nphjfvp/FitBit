@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Mandarin
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloFigures
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloProgress
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/** Today's round: what is due and new, or that it's done. */
@Composable
internal fun RoundCard(plan: WordPlan, onStart: () -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_words)) }) {
        HaloFigures(
            listOf(
                plan.due.toString() to stringResource(R.string.halo_mandarin_fig_due),
                plan.new.toString() to stringResource(R.string.halo_mandarin_fig_new),
                plan.firm.toString() to stringResource(R.string.halo_mandarin_fig_firm),
            ),
        )
        if (plan.due + plan.new > 0) HaloButton(
            stringResource(R.string.halo_mandarin_round), onStart, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        ) else HaloNote(
            if (plan.tomorrow == 0) stringResource(R.string.halo_mandarin_today_done)
            else pluralStringResource(R.plurals.halo_mandarin_tomorrow, plan.tomorrow, plan.tomorrow),
        )
    }
}

/** The way through the word list: how far, how many new ones a day and how long that takes. */
@Composable
internal fun PathCard(vm: MandarinViewModel, plan: WordPlan, onWords: () -> Unit) {
    val perDay by vm.newPerDay.collectAsStateWithLifecycle()
    val left = plan.all - plan.begun
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_path)) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (p in Mandarin.Path.entries) HaloChip(
                stringResource(if (p == Mandarin.Path.Talk) R.string.halo_mandarin_path_talk else R.string.halo_mandarin_path_hsk),
                { vm.setPath(p) }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main, selected = plan.path == p,
            )
        }
        HaloNote(
            stringResource(if (plan.path == Mandarin.Path.Talk) R.string.halo_mandarin_talk_note else R.string.halo_mandarin_hsk_note),
        )
        HaloProgress(plan.begun.toFloat() / plan.all, color = MetricColors.readiness)
        HaloNote(stringResource(R.string.halo_mandarin_progress, plan.begun, plan.all))
        if (plan.inFilms > 0) HaloNote(stringResource(R.string.halo_mandarin_films, plan.inFilms))
        NavRow(stringResource(R.string.halo_mandarin_list), onClick = onWords, divider = false)
        HaloNote(stringResource(R.string.halo_mandarin_per_day))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (n in PER_DAY) HaloChip(
                n.toString(), { vm.setNewPerDay(n) }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main, selected = perDay == n,
            )
        }
        val weeks = perDay?.let { (left + it * WEEK - 1) / (it * WEEK) } ?: 0
        if (weeks > 0) HaloNote(pluralStringResource(R.plurals.halo_mandarin_weeks, weeks, weeks))
    }
}

/** Every word of the path, ten to a group; a tap says it. */
@Composable
internal fun MandarinWords(vm: MandarinViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val known by vm.known.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val path = plan?.path ?: return
    val words = vm.words(path)
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_mandarin_list), onBack) }
        item {
            HaloNote(
                stringResource(if (path == Mandarin.Path.Talk) R.string.halo_mandarin_list_talk else R.string.halo_mandarin_list_note),
            )
        }
        items((words.size + GROUP - 1) / GROUP) { g ->
            val from = g * GROUP
            val to = minOf(from + GROUP, words.size)
            PageGroup(heading = stringResource(R.string.halo_mandarin_list_range, from + 1, to)) {
                for (i in from until to) {
                    val w = words[i]
                    val memory = known[w.hanzi]?.memory
                    HaloRow(
                        w.hanzi, line = { RowLine(stringResource(R.string.halo_mandarin_row, w.pinyin, w.german)) },
                        value = memory?.let { stringResource(if (it.firm) R.string.halo_mandarin_firm else R.string.halo_mandarin_begun) },
                        valueInk = if (memory?.firm == true) MetricColors.readiness else MetricColors.steps,
                        onClick = { vm.say(w) }, divider = i > from,
                    )
                }
            }
        }
    }
}

private const val GROUP = 10
private const val WEEK = 7
private val PER_DAY = listOf(3, 5, 10, 15)
