// The keyed effect starts the drill as its page opens.
@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding", "UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Drills
import org.openstrap.app.halo.Scenes
import org.openstrap.app.ui.components.PushContent
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLead
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space

/** A drill of one [kind]: a task at a time, what was right, and how many were at the end. */
@Composable
internal fun DrillPage(vm: PracticeViewModel, kind: Drills.Kind, contentPadding: PaddingValues, onBack: () -> Unit) {
    val state by vm.drill.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    LaunchedEffect(kind) { if (vm.drill.value?.kind != kind) vm.start(kind) }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(kind.title), onBack) }
        problem?.let { item { ProblemBanner(it) } }
        // Gone while the page slides out.
        val drill = state ?: return@HaloPageList
        val task = drill.task
        if (task == null) {
            item { DrillResult(drill, onAgain = { vm.start(kind) }, onBack) }
            return@HaloPageList
        }
        item {
            HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_task, drill.at + 1, drill.tasks.size)) }) {
                when (task) {
                    is Drills.Task.Build -> Build(vm, drill, task)
                    is Drills.Task.Speak -> Speak(vm, drill)
                    is Drills.Task.Tones -> {
                        HaloButton(
                            stringResource(R.string.halo_mandarin_hear), { vm.say(task.phrase) }, Modifier.fillMaxWidth(),
                            if (drill.verdict == null) HaloButtonVariant.Primary else HaloButtonVariant.Secondary, HaloButtonSize.Card,
                        )
                        HaloNote(stringResource(R.string.halo_mandarin_ask_tones))
                    }
                }
            }
        }
        if (task is Drills.Task.Tones) item {
            PageGroup { task.options.forEachIndexed { i, p -> TonesRow(p, drill, { vm.pick(p) }, divider = i > 0) } }
        }
        if (drill.verdict != null) item { Verdict(vm, drill, task) }
    }
}

internal val Drills.Kind.title: Int
    get() = when (this) {
        Drills.Kind.Build -> R.string.halo_mandarin_build
        Drills.Kind.Speak -> R.string.halo_mandarin_speak
        Drills.Kind.Tones -> R.string.halo_mandarin_tones
    }

/** The meaning, the sentence as far as it's built, and the words left for it. A tap moves a word from one to the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Build(vm: PracticeViewModel, drill: DrillState, task: Drills.Task.Build) {
    val open = drill.verdict == null
    val word: @Composable (Int) -> Unit = { i ->
        val p = task.parts[i]
        HaloChip(
            stringResource(R.string.halo_mandarin_part, p.hanzi, p.pinyin), if (open) ({ vm.tap(i) }) else null, size = ChipSize.Main,
        )
    }
    Text(task.phrase.german, color = Color.White, style = GlowType.detailSentence)
    HaloNote(stringResource(R.string.halo_mandarin_ask_build))
    if (drill.built.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.S8), Arrangement.spacedBy(Space.S8)) {
        for (i in drill.built) word(i)
    }
    val left = task.parts.indices - drill.built.toSet()
    if (left.isNotEmpty()) {
        HaloNote(stringResource(R.string.halo_mandarin_left))
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.S8), Arrangement.spacedBy(Space.S8)) {
            for (i in left) word(i)
        }
    } else if (open) HaloButton(
        stringResource(R.string.halo_mandarin_check), vm::check, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
    )
}

/** The meaning, and a tap for the phone to listen. */
@Composable
private fun ColumnScope.Speak(vm: PracticeViewModel, drill: DrillState) {
    val phrase = drill.task?.phrase ?: return
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        vm.heard(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty())
    }
    Text(phrase.german, color = Color.White, style = GlowType.detailSentence)
    HaloNote(stringResource(R.string.halo_mandarin_ask_chinese))
    if (drill.verdict != true) HaloButton(
        stringResource(if (drill.verdict == null) R.string.halo_mandarin_talk else R.string.halo_mandarin_talk_again),
        {
            try {
                listen.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, CHINESE)
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, phrase.german),
                )
            } catch (_: ActivityNotFoundException) {
                vm.cannotHear()
            }
        },
        Modifier.fillMaxWidth(), if (drill.verdict == null) HaloButtonVariant.Primary else HaloButtonVariant.Secondary, HaloButtonSize.Card,
    )
    if (drill.verdict == null) {
        HaloButton(stringResource(R.string.halo_mandarin_give_up), vm::giveUp, Modifier.fillMaxWidth(), HaloButtonVariant.Text)
        HaloNote(stringResource(R.string.halo_mandarin_speak_note))
    }
}

/** One way to say it: tappable until one is picked, then the right one says so, and so does a wrong pick. */
@Composable
private fun TonesRow(tones: String, drill: DrillState, onPick: () -> Unit, divider: Boolean) {
    val answered = drill.verdict != null
    val right = tones == drill.task?.phrase?.pinyin
    val picked = tones == drill.given
    HaloRow(
        tones, titleInk = if (answered && !right && !picked) GlowType.noteColor else Color.White,
        value = when {
            answered && right -> stringResource(R.string.halo_mandarin_right)
            answered && picked -> stringResource(R.string.halo_mandarin_wrong)
            else -> null
        },
        valueInk = if (right) MetricColors.readiness else MetricColors.warn,
        onClick = onPick.takeIf { !answered }, divider = divider,
    )
}

/** Whether it was right, and the answer in full. */
@Composable
private fun Verdict(vm: PracticeViewModel, drill: DrillState, task: Drills.Task) {
    val right = drill.verdict == true
    HaloCard(title = { HaloTitle(stringResource(if (right) R.string.halo_mandarin_right else R.string.halo_mandarin_solution)) }) {
        PhraseLines(task.phrase)
        if (task is Drills.Task.Speak) drill.given?.let { HaloNote(stringResource(R.string.halo_mandarin_understood, it)) }
        if (task is Drills.Task.Build && !right) HaloNote(stringResource(R.string.halo_mandarin_order_note))
        if (task !is Drills.Task.Tones) HaloButton(
            stringResource(R.string.halo_mandarin_hear), { vm.say(task.phrase) }, Modifier.fillMaxWidth(), size = HaloButtonSize.Card,
        )
        HaloButton(
            stringResource(R.string.halo_mandarin_next), vm::next, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}

@Composable
private fun DrillResult(drill: DrillState, onAgain: () -> Unit, onBack: () -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_result, drill.right, drill.tasks.size)) }) {
        HaloButton(
            stringResource(R.string.halo_mandarin_round_next), onAgain, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
            HaloButtonSize.Card,
        )
        HaloButton(stringResource(R.string.halo_mandarin_done), onBack, Modifier.fillMaxWidth(), size = HaloButtonSize.Card)
    }
}

/** The short talks to listen to, each with how much of it is known. */
@Composable
internal fun ScenesPage(vm: PracticeViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    val close = {
        vm.close()
        open = null
    }
    BackHandler(open != null, close)
    PushContent(open, depth = { if (it == null) 0 else 1 }) { at ->
        if (at != null) ScenePage(vm, vm.scenes[at], contentPadding, close)
        else HaloPageList(contentPadding, variant = PageVariant.Settings) {
            item { HaloPageHeader(stringResource(R.string.halo_mandarin_scenes), onBack) }
            item { HaloNote(stringResource(R.string.halo_mandarin_scenes_note)) }
            item {
                val known by vm.known.collectAsStateWithLifecycle()
                PageGroup {
                    vm.scenes.forEachIndexed { i, s ->
                        NavRow(
                            s.title, stringResource(R.string.halo_unit_pct, Scenes.known(s, known)), { open = i }, divider = i > 0,
                        )
                    }
                }
            }
        }
    }
}

/** One talk: first only to hear, then its lines, then what they mean. A tap on a line says it again. */
@Composable
private fun ScenePage(vm: PracticeViewModel, scene: Scenes.Scene, contentPadding: PaddingValues, onBack: () -> Unit) {
    val problem by vm.problem.collectAsStateWithLifecycle()
    var shown by rememberSaveable { mutableIntStateOf(HEAR) }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(scene.title, onBack) }
        problem?.let { item { ProblemBanner(it) } }
        item {
            HaloCard {
                HaloButton(
                    stringResource(R.string.halo_mandarin_play), { vm.play(scene) }, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
                    HaloButtonSize.Card,
                )
                if (shown == HEAR) HaloNote(stringResource(R.string.halo_mandarin_scene_first))
                if (shown < MEANING) HaloButton(
                    stringResource(if (shown == HEAR) R.string.halo_mandarin_show else R.string.halo_mandarin_show_german), { shown++ },
                    Modifier.fillMaxWidth(), size = HaloButtonSize.Card,
                )
            }
        }
        if (shown > HEAR) item {
            PageGroup {
                scene.lines.forEachIndexed { i, l ->
                    HaloRow(
                        l.phrase.hanzi, titleLines = 2, lead = RowLead.pip(if (l.second) MetricColors.hrv else MetricColors.steps),
                        line = {
                            Column {
                                RowLine(l.phrase.pinyin)
                                if (shown == MEANING) RowLine(l.phrase.german)
                            }
                        },
                        onClick = { vm.say(l.phrase) }, divider = i > 0,
                    )
                }
            }
        }
    }
}

private const val CHINESE = "zh-CN"
private const val HEAR = 0
private const val MEANING = 2
