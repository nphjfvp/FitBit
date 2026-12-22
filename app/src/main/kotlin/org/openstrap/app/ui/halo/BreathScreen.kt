package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Breathing
import org.openstrap.app.halo.Breathing.Feel
import org.openstrap.app.halo.Breathing.Phase
import org.openstrap.app.halo.Breathing.State
import org.openstrap.app.ui.components.HoldLiveHeartRate
import org.openstrap.app.ui.components.KeepScreenOn
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.FactRow
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/** Slow breathing led by a circle and, unless switched off, the strap's buzz. Leaving the page ends it. */
@Composable
internal fun BreathScreen(vm: BreathViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val feel by vm.feel.collectAsStateWithLifecycle()
    val running = state != null && state !is State.Done
    HoldLiveHeartRate(running)
    KeepScreenOn(running)
    DisposableEffect(vm) { onDispose { vm.stop() } }
    BackHandler(onBack = onBack)
    BreathPage(state, feel, contentPadding, vm::setFeel, vm::start, vm::stop, onBack)
}

@Composable
internal fun BreathPage(
    state: State?,
    /** Null until it's read. */
    feel: Feel?,
    contentPadding: PaddingValues,
    onFeel: (Feel) -> Unit,
    onStart: (Int) -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit,
) {
    var minutes by rememberSaveable { mutableIntStateOf(LENGTHS[1]) }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_breath_title), onBack) }
        item {
            when (state) {
                is State.Measure, is State.Breathe -> Running(state, onStop)
                is State.Done -> Result(state) { onStart(minutes) }
                null -> HaloCard(title = { HaloTitle(stringResource(R.string.halo_breath_lead)) }) {
                    HaloNote(stringResource(if (feel == Feel.Off) R.string.halo_breath_how_circle else R.string.halo_breath_how))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
                        for (n in LENGTHS) HaloChip(
                            stringResource(R.string.halo_length_min, n), { minutes = n }, Modifier.weight(1f), ChipVariant.Choice,
                            ChipSize.Main, selected = minutes == n,
                        )
                    }
                    StartButton(R.string.halo_breath_start) { onStart(minutes) }
                    HaloNote(stringResource(R.string.halo_breath_note, Breathing.MEASURE_S))
                }
            }
        }
        if (state == null) item { FeelCard(feel, onFeel) }
    }
}

/** How long the strap buzzes, the only thing about it that can be changed. */
@Composable
private fun FeelCard(feel: Feel?, onFeel: (Feel) -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_breath_feel)) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (f in Feel.entries) HaloChip(
                stringResource(f.label), { onFeel(f) }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main, selected = feel == f,
            )
        }
        HaloNote(stringResource(R.string.halo_breath_feel_note))
    }
}

private val Feel.label: Int
    get() = when (this) {
        Feel.Off -> R.string.halo_breath_feel_off
        Feel.Soft -> R.string.halo_breath_feel_soft
        Feel.Medium -> R.string.halo_breath_feel_medium
        Feel.Strong -> R.string.halo_breath_feel_strong
    }

@Composable
private fun StartButton(text: Int, onClick: () -> Unit) =
    HaloButton(stringResource(text), onClick, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card)

/** The circle grows while breathing in and shrinks while breathing out; it rests while the pulse is measured. */
@Composable
private fun Running(state: State, onStop: () -> Unit) {
    val breath = state as? State.Breathe
    val size by animateFloatAsState(
        if (breath?.phase == Phase.In) 1f else SMALL,
        tween((breath?.phase ?: Phase.In).seconds * MS, easing = FastOutSlowInEasing), label = "breath",
    )
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.S16), Alignment.CenterHorizontally) {
        Box(Modifier.size(CIRCLE), Alignment.Center) {
            Box(
                Modifier.size(CIRCLE).graphicsLayer {
                    scaleX = size
                    scaleY = size
                }.background(MetricColors.hrv.copy(alpha = GLOW), CircleShape),
            )
            Text(
                stringResource(
                    when (breath?.phase) {
                        Phase.In -> R.string.halo_breath_in
                        Phase.Out -> R.string.halo_breath_out
                        null -> R.string.halo_breath_measure
                    },
                ),
                color = Color.White, style = GlowType.sheetTitle,
            )
        }
        HaloNote(
            when {
                breath != null -> stringResource(R.string.halo_breath_left, stopwatch(breath.left.toLong()))
                state == State.Measure(after = true) -> stringResource(R.string.halo_breath_after)
                else -> stringResource(R.string.halo_breath_before)
            },
        )
        if (breath?.felt == false) HaloNote(stringResource(R.string.halo_breath_no_buzz), textAlign = TextAlign.Center)
        HaloButton(stringResource(R.string.halo_breath_stop), onStop, Modifier.fillMaxWidth())
    }
}

/** The pulse before and after. One time says little, and the card says so. */
@Composable
private fun Result(done: State.Done, onAgain: () -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_breath_done)) }) {
        if (done.before != null && done.after != null) {
            FactRow(stringResource(R.string.halo_breath_pulse_before), done.before.toString())
            FactRow(stringResource(R.string.halo_breath_pulse_after), done.after.toString())
            HaloNote(stringResource(R.string.halo_breath_once))
        } else {
            HaloNote(stringResource(R.string.halo_breath_no_pulse))
        }
        if (!done.felt) HaloNote(stringResource(R.string.halo_breath_no_buzz))
        StartButton(R.string.halo_breath_again, onAgain)
    }
}

private val LENGTHS = listOf(2, 5, 10)
private val CIRCLE = 260.dp
private const val SMALL = 0.6f
private const val GLOW = 0.4f
private const val MS = 1_000
