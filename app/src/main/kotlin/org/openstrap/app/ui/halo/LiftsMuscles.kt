@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Muscles
import org.openstrap.app.halo.Muscles.Muscle
import org.openstrap.app.halo.label
import org.openstrap.app.i18n.Strings
import org.openstrap.app.ui.glow.CardFill
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.ChoiceRow
import org.openstrap.app.ui.glow.FillBar
import org.openstrap.app.ui.glow.GlowSegments
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/**
 * Each muscle's week, over the last week or month: its sets against [Muscles.WEEKLY_SETS] and which ones fall short, or
 * its effective reps against the muscle with the most.
 */
@Composable
internal fun MusclesCard(vm: LiftsViewModel) {
    val log by vm.log.collectAsStateWithLifecycle()
    val own by vm.muscles.collectAsStateWithLifecycle()
    var weeks by rememberSaveable { mutableIntStateOf(1) }
    val today = vm.today()
    var effective by rememberSaveable { mutableStateOf(false) }
    val sets = remember(log, own, weeks, today, effective) {
        Muscles.weekly(log.orEmpty(), today, weeks, own, if (effective) Muscles.EFFECTIVE else Muscles.SETS)
    }
    val goal = if (effective) sets.values.max().coerceAtLeast(1.0) else Muscles.WEEKLY_SETS.toDouble()
    val unknown = remember(log, own) { Lifts.names(log.orEmpty()).filter { Muscles.trained(it, own) == null } }
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_muscles_title)) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for ((n, label) in listOf(1 to R.string.halo_muscles_week, MONTH_WEEKS to R.string.halo_muscles_month)) HaloChip(
                stringResource(label), { weeks = n }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main, selected = weeks == n,
            )
        }
        GlowSegments(
            listOf(stringResource(R.string.halo_lifts_fig_sets), stringResource(R.string.halo_lifts_effective_short)),
            if (effective) 1 else 0, { effective = it == 1 },
        )
        for ((m, n) in sets) MuscleRow(m, n, goal, warn = !effective && n < goal / 2)
        val short = Muscles.short(sets)
        if (!effective) HaloNote(
            if (short.isEmpty()) stringResource(R.string.halo_muscles_fine)
            else stringResource(R.string.halo_muscles_short, musclesText(short.take(SHORT_SHOWN))),
        )
        if (unknown.isNotEmpty()) HaloNote(stringResource(R.string.halo_muscles_unknown, unknown.joinToString()))
        HaloNote(
            if (effective) stringResource(R.string.halo_lifts_effective_note, Lifts.EFFECTIVE)
            else stringResource(R.string.halo_muscles_note, Muscles.WEEKLY_SETS),
        )
    }
}

@Composable
private fun MuscleRow(m: Muscle, sets: Double, goal: Double, warn: Boolean) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(Space.S12), Alignment.CenterVertically,
    ) {
        Text(stringResource(m.label), Modifier.width(NAME_WIDTH.dp), color = Color.White, style = GlowType.secondary)
        FillBar(
            (sets / goal).toFloat(), if (warn) MetricColors.warn else MetricColors.load,
            Modifier.weight(1f), BAR_HEIGHT.dp,
        )
        Text(
            bloodNumber(sets), Modifier.width(SETS_WIDTH.dp), color = GlowType.noteColor, style = GlowType.secondary,
            textAlign = TextAlign.End,
        )
    }
}

/** Which muscle an exercise trains, and another to pick when that's wrong. */
@Composable
internal fun MuscleGroup(vm: LiftsViewModel, exercise: String) {
    val own by vm.muscles.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    val trained = Muscles.trained(exercise, own)
    if (picking) HaloSheet({ picking = false }, stringResource(R.string.halo_muscle), stringResource(R.string.halo_muscle_pick_note)) {
        PageGroup {
            for (m in Muscle.entries) ChoiceRow(
                stringResource(m.label), m == trained?.main,
                {
                    vm.setMuscle(exercise, m)
                    picking = false
                },
                divider = m != Muscle.entries.first(),
            )
        }
    }
    HaloCard(fill = CardFill.Rows) {
        val also = trained?.also.orEmpty()
        NavRow(
            stringResource(R.string.halo_muscle),
            when {
                trained == null -> stringResource(R.string.halo_muscle_none)
                also.isEmpty() -> stringResource(trained.main.label)
                else -> stringResource(R.string.halo_muscle_also, stringResource(trained.main.label), musclesText(also))
            },
            onClick = { picking = true }, below = true, divider = false,
        )
    }
}

private fun musclesText(muscles: Collection<Muscle>): String = muscles.joinToString { Strings.app.get(it.label) }

private const val MONTH_WEEKS = 4
private const val SHORT_SHOWN = 3
private const val NAME_WIDTH = 116
private const val SETS_WIDTH = 32
private const val BAR_HEIGHT = 6
