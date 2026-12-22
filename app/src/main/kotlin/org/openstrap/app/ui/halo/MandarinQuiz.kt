@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Mandarin
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloButton
import org.openstrap.app.ui.glow.HaloButtonSize
import org.openstrap.app.ui.glow.HaloButtonVariant
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.RowLine
import org.openstrap.app.ui.theme.MetricColors

/** A round: the new words one by one, then a question at a time with four answers and what was right, and how many were. */
@Composable
internal fun MandarinQuiz(vm: MandarinViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val state by vm.quiz.collectAsStateWithLifecycle()
    // Gone while the page slides out.
    val quiz = state ?: return
    val question = quiz.question
    val word = quiz.word
    val problem by vm.problem.collectAsStateWithLifecycle()
    var shown by rememberSaveable(quiz.at) { mutableStateOf(false) }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_mandarin_words), onBack) }
        problem?.let { item { ProblemBanner(it) } }
        if (word != null) {
            item { NewWord(quiz, word, onHear = { vm.say(word) }, onNext = vm::nextWord) }
            return@HaloPageList
        }
        if (question == null) {
            item { ResultCard(vm, quiz, onBack) }
            return@HaloPageList
        }
        item {
            HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_question, quiz.at + 1, quiz.questions.size)) }) {
                val say = question.ask == Mandarin.Ask.Say
                if (say) Text(question.phrase.german, color = Color.White, style = GlowType.detailSentence)
                else if (!question.byEar || shown || quiz.picked != null) PhraseLines(question.right, meaning = false)
                if (question.byEar) HaloButton(
                    stringResource(R.string.halo_mandarin_hear), { vm.say(question.right) }, Modifier.fillMaxWidth(),
                    size = HaloButtonSize.Card,
                )
                HaloNote(stringResource(if (say) R.string.halo_mandarin_ask_chinese else R.string.halo_mandarin_ask_german))
                // Where it can't be played, or not be told by ear yet.
                if (question.byEar && !shown && quiz.picked == null) HaloButton(
                    stringResource(R.string.halo_mandarin_show), { shown = true }, Modifier.fillMaxWidth(), HaloButtonVariant.Text,
                )
            }
        }
        item {
            PageGroup {
                question.options.forEachIndexed { i, p -> AnswerRow(p, question, quiz.picked, { vm.answer(p) }, divider = i > 0) }
            }
        }
        val more = if (question.ask == Mandarin.Ask.Sentence) question.phrase else question.phrase.example
        if (quiz.picked != null && more != null) item { HaloCard { Example(more) } }
        if (quiz.picked != null) item {
            HaloButton(
                stringResource(R.string.halo_mandarin_next), vm::nextQuestion, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
                HaloButtonSize.Main,
            )
        }
    }
}

/** One answer: tappable until one is [picked], then the right one says so, and so does a wrong pick. */
@Composable
private fun AnswerRow(
    option: Mandarin.Phrase,
    question: Mandarin.Question,
    picked: Mandarin.Phrase?,
    onPick: () -> Unit,
    divider: Boolean,
) {
    val right = option == question.right
    val say = question.ask == Mandarin.Ask.Say
    val verdict = when {
        picked == null -> null
        right -> R.string.halo_mandarin_right
        option == picked -> R.string.halo_mandarin_wrong
        else -> null
    }
    val ink = if (right) MetricColors.readiness else MetricColors.warn
    HaloRow(
        if (say) option.hanzi else option.german, titleLines = 2,
        titleInk = if (picked != null && !right && option != picked) GlowType.noteColor else Color.White,
        line = if (say) ({ RowLine(option.pinyin) }) else null,
        value = verdict?.let { stringResource(it) }, valueInk = ink,
        onClick = onPick.takeIf { picked == null }, divider = divider,
    )
}

/** A word before it's first asked: how it's written and said, what it means and an example. */
@Composable
private fun NewWord(quiz: QuizState, word: Mandarin.Phrase, onHear: () -> Unit, onNext: () -> Unit) {
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_new, quiz.seen + 1, quiz.new.size)) }) {
        PhraseLines(word)
        word.example?.let { Example(it) }
        HaloButton(stringResource(R.string.halo_mandarin_hear), onHear, Modifier.fillMaxWidth(), size = HaloButtonSize.Card)
        HaloButton(
            stringResource(R.string.halo_mandarin_next), onNext, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}

@Composable
private fun Example(e: Mandarin.Phrase) = HaloNote(stringResource(R.string.halo_mandarin_said, e.hanzi, e.pinyin, e.german))

@Composable
private fun ResultCard(vm: MandarinViewModel, quiz: QuizState, onBack: () -> Unit) {
    val plan by vm.plan.collectAsStateWithLifecycle()
    val due = plan?.due ?: 0
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_result, quiz.right, quiz.asked)) }) {
        HaloNote(stringResource(if (quiz.right == quiz.asked) R.string.halo_mandarin_all_right else R.string.halo_mandarin_again))
        if (due > 0) {
            HaloNote(pluralStringResource(R.plurals.halo_mandarin_more, due, due))
            HaloButton(
                stringResource(R.string.halo_mandarin_round_next), vm::startQuiz, Modifier.fillMaxWidth(), HaloButtonVariant.Primary,
                HaloButtonSize.Card,
            )
        }
        HaloButton(
            stringResource(R.string.halo_mandarin_done), onBack, Modifier.fillMaxWidth(),
            if (due > 0) HaloButtonVariant.Secondary else HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}
