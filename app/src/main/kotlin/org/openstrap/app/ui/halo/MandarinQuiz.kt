@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/** The quiz, a question at a time: four answers, what was right, and at the end how many were. */
@Composable
internal fun MandarinQuiz(vm: MandarinViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val state by vm.quiz.collectAsStateWithLifecycle()
    // Gone while the page slides out.
    val quiz = state ?: return
    val question = quiz.question
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_mandarin_quiz), onBack) }
        if (question == null) {
            item { ResultCard(quiz, onBack) }
            return@HaloPageList
        }
        item {
            HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_question, quiz.at + 1, quiz.questions.size)) }) {
                if (question.toGerman) PhraseLines(question.phrase, meaning = false)
                else Text(question.phrase.german, color = Color.White, style = GlowType.detailSentence)
                HaloNote(stringResource(if (question.toGerman) R.string.halo_mandarin_ask_german else R.string.halo_mandarin_ask_chinese))
            }
        }
        item {
            PageGroup {
                question.options.forEachIndexed { i, p -> AnswerRow(p, question, quiz.picked, { vm.answer(p) }, divider = i > 0) }
            }
        }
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
    val right = option == question.phrase
    val verdict = when {
        picked == null -> null
        right -> R.string.halo_mandarin_right
        option == picked -> R.string.halo_mandarin_wrong
        else -> null
    }
    val ink = if (right) MetricColors.readiness else MetricColors.warn
    HaloRow(
        if (question.toGerman) option.german else option.hanzi, titleLines = 2,
        titleInk = if (picked != null && !right && option != picked) GlowType.noteColor else Color.White,
        line = if (question.toGerman) null else ({ RowLine(option.pinyin) }),
        value = verdict?.let { stringResource(it) }, valueInk = ink,
        onClick = onPick.takeIf { picked == null }, divider = divider,
    )
}

@Composable
private fun ResultCard(quiz: QuizState, onBack: () -> Unit) {
    val all = quiz.right == quiz.questions.size
    HaloCard(title = { HaloTitle(stringResource(R.string.halo_mandarin_result, quiz.right, quiz.questions.size)) }) {
        HaloNote(stringResource(if (all) R.string.halo_mandarin_all_right else R.string.halo_mandarin_again))
        HaloButton(
            stringResource(R.string.halo_mandarin_done), onBack, Modifier.fillMaxWidth(), HaloButtonVariant.Primary, HaloButtonSize.Card,
        )
    }
}
