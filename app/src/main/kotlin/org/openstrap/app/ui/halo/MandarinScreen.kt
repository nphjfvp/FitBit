@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Learning
import org.openstrap.app.halo.LearningProblem
import org.openstrap.app.halo.Mandarin
import org.openstrap.app.ui.components.PushContent
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.theme.Space

private enum class MandarinPlace { Overview, Round, Words }

/** Mandarin word by word and by moving: today's round, the word list, the learning time, home and what was heard so far. */
@Composable
internal fun MandarinScreen(vm: MandarinViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val quiz by vm.quiz.collectAsStateWithLifecycle()
    var words by rememberSaveable { mutableStateOf(false) }
    val place = when {
        quiz != null -> MandarinPlace.Round
        words -> MandarinPlace.Words
        else -> MandarinPlace.Overview
    }
    val back = {
        when (place) {
            MandarinPlace.Round -> vm.closeQuiz()
            MandarinPlace.Words -> words = false
            MandarinPlace.Overview -> onBack()
        }
    }
    BackHandler(onBack = back)
    PushContent(place, depth = { if (it == MandarinPlace.Overview) 0 else 1 }) { shown ->
        when (shown) {
            MandarinPlace.Round -> MandarinQuiz(vm, contentPadding, back)
            MandarinPlace.Words -> MandarinWords(vm, contentPadding, back)
            MandarinPlace.Overview -> Overview(vm, contentPadding, onWords = { words = true }, onBack = back)
        }
    }
}

@Composable
private fun Overview(vm: MandarinViewModel, contentPadding: PaddingValues, onWords: () -> Unit, onBack: () -> Unit) {
    val problem by vm.problem.collectAsStateWithLifecycle()
    val learning by vm.learning.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val known by vm.known.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_mandarin_title), onBack) }
        plan?.let {
            item { RoundCard(it, vm::startQuiz) }
            item { PathCard(vm, it, onWords) }
        }
        problem?.let { item { ProblemBanner(it) } }
        item {
            val running = learning
            if (running != null) RunningLesson(running, vm::stop) else LessonCard(vm)
        }
        home?.let { set -> item { HomeGroup(set, vm::setHome, vm::clearHome) } }
        val heard = vm.phrases.filter { it.hanzi in known }
        if (heard.isNotEmpty()) item {
            PageGroup(
                heading = stringResource(R.string.halo_mandarin_heard), footnote = stringResource(R.string.halo_mandarin_heard_note),
            ) {
                heard.forEachIndexed { i, p ->
                    ItemRow(
                        p.hanzi, stringResource(R.string.halo_mandarin_row, p.pinyin, p.german), onClick = { vm.say(p) }, divider = i > 0,
                    )
                }
            }
        }
    }
}

/** What is in the way, with the settings page that helps where there is one. */
@Composable
private fun ProblemBanner(problem: LearningProblem) {
    val context = LocalContext.current
    val help: Pair<Int, () -> Unit>? = when (problem) {
        LearningProblem.NotAllowed -> R.string.halo_gym_allow to {
            context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
        LearningProblem.NoVoice ->
            R.string.halo_mandarin_install to { context.open(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
        else -> null
    }
    HaloBanner(
        BannerKind.Warn, stringResource(problem.text), action = help?.let { stringResource(it.first) }, onAction = help?.second,
    )
}

/** Not every phone has the page asked for; the banner's words then have to do. */
private fun Context.open(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        return
    }
}

@Composable
private fun LessonCard(vm: MandarinViewModel) {
    val starting by vm.starting.collectAsStateWithLifecycle()
    var minutes by rememberSaveable { mutableIntStateOf(LENGTHS[1]) }
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_lesson)) }) {
        HaloNote(stringResource(R.string.halo_mandarin_lesson_note))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (n in LENGTHS) HaloChip(
                stringResource(R.string.halo_length_min, n), { minutes = n }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main,
                selected = minutes == n,
            )
        }
        HaloButton(
            stringResource(if (starting) R.string.halo_mandarin_starting else R.string.halo_mandarin_start), { vm.learn(minutes) },
            Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card, enabled = !starting,
        )
    }
}

@Composable
private fun RunningLesson(learning: Learning, onStop: () -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_until, timeText(learning.until))) }) {
        val said = learning.phrase
        if (said != null) PhraseLines(said) else HaloNote(stringResource(R.string.halo_mandarin_waiting))
        HaloButton(stringResource(R.string.halo_mandarin_stop), onStop, Modifier.fillMaxWidth(), size = HaloButtonSize.Card)
    }
}

/** A phrase in full: its characters, how to say them and, unless it's being asked, what it means. */
@Composable
internal fun PhraseLines(phrase: Mandarin.Phrase, modifier: Modifier = Modifier, meaning: Boolean = true) {
    Column(modifier, Arrangement.spacedBy(Space.S4)) {
        Text(phrase.hanzi, color = Color.White, style = GlowType.storyStat)
        Text(phrase.pinyin, color = Color.White, style = GlowType.body)
        if (meaning) Text(phrase.german, color = GlowType.noteColor, style = GlowType.body)
    }
}

/** Where learning is allowed: saved by being there. */
@Composable
private fun HomeGroup(saved: Boolean, onSet: () -> Unit, onClear: () -> Unit) {
    val set = rememberLocationAsk { granted -> if (granted) onSet() }
    PageGroup(heading = stringResource(R.string.halo_mandarin_home), footnote = stringResource(R.string.halo_mandarin_home_note)) {
        if (saved) NavRow(stringResource(R.string.halo_mandarin_home), stringResource(R.string.halo_gym_saved), divider = false)
        ActionRow(stringResource(R.string.halo_mandarin_home_set), set, divider = saved)
        if (saved) ActionRow(stringResource(R.string.halo_mandarin_home_clear), onClear, destructive = true)
    }
}

private val LENGTHS = listOf(15, 30, 60)
