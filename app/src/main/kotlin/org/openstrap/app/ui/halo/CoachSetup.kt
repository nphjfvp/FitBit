// The keyed effect asks for the models once as their sheet opens.
@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding", "UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Coach
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloConfirmSheet
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloSearchField
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.theme.AppIcons

/** What the setup page asks in a sheet. */
private enum class SetupAsk { Provider, Key, Model, ClearNotes, ClearChat }

/** The coach's setup: provider, key and model, then its notepad and what goes out with each message. */
@Composable
internal fun CoachSetup(vm: CoachViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val problem by vm.problem.collectAsStateWithLifecycle()
    val provider by vm.provider.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<SetupAsk?>(null) }
    ask?.let { AskSheet(vm, it) { ask = null } }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_coach_title), onBack) }
        if (problem != null && ask == null) item { CoachBanner(null, problem) }
        item {
            PageGroup(
                heading = stringResource(R.string.halo_coach_setup_group), footnote = stringResource(R.string.halo_coach_setup_note),
            ) {
                NavRow(
                    stringResource(R.string.halo_coach_provider), providerName(provider), below = true, divider = false,
                    // A change takes the key and the model away, so it asks once there is one.
                    onClick = { if (hasKey) ask = SetupAsk.Provider else vm.setProvider(provider.other) },
                )
                NavRow(
                    stringResource(R.string.halo_coach_key),
                    stringResource(if (hasKey) R.string.halo_coach_key_saved else R.string.halo_coach_key_none), below = true,
                    onClick = { ask = SetupAsk.Key },
                )
                NavRow(
                    stringResource(R.string.halo_coach_model), model ?: stringResource(R.string.halo_coach_model_none), below = true,
                    onClick = { ask = SetupAsk.Model },
                )
            }
        }
        item { NotesGroup(vm) { ask = SetupAsk.ClearNotes } }
        item { SentGroup(vm) }
        item {
            PageGroup {
                ActionRow(
                    stringResource(R.string.halo_coach_clear), { ask = SetupAsk.ClearChat }, icon = AppIcons.Trash, destructive = true,
                    divider = false,
                )
            }
        }
    }
}

@Composable
private fun AskSheet(vm: CoachViewModel, ask: SetupAsk, onDismiss: () -> Unit) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    when (ask) {
        SetupAsk.Provider -> Confirm(
            R.string.halo_coach_provider_change, R.string.halo_coach_provider_text, R.string.halo_coach_provider_go, onDismiss,
        ) { vm.setProvider(provider.other) }
        SetupAsk.ClearNotes -> Confirm(
            R.string.halo_coach_notes_clear, R.string.halo_coach_notes_clear_text, R.string.halo_med_delete, onDismiss, vm::clearNotes,
        )
        SetupAsk.ClearChat -> Confirm(
            R.string.halo_coach_clear, R.string.halo_coach_clear_text, R.string.halo_med_delete, onDismiss, vm::clearChat,
        )
        SetupAsk.Key -> KeySheet(onDismiss) {
            vm.saveKey(it)
            onDismiss()
        }
        SetupAsk.Model -> ModelSheet(vm, onDismiss)
    }
}

@Composable
private fun Confirm(title: Int, text: Int, go: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) = HaloConfirmSheet(
    stringResource(title), stringResource(text), stringResource(go),
    onConfirm = {
        onConfirm()
        onDismiss()
    },
    onDismiss, stringResource(R.string.halo_cancel), destructive = true,
)

@Composable
private fun KeySheet(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // Not saveable: a key never goes into the saved state.
    var key by remember { mutableStateOf("") }
    HaloSheet(
        onDismiss, stringResource(R.string.halo_coach_key), stringResource(R.string.halo_coach_key_hint),
        footer = { SaveButtons(onDismiss, enabled = key.isNotBlank()) { onSave(key) } },
    ) {
        PageField(
            key, { key = it }, label = null, placeholder = stringResource(R.string.halo_coach_key),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
    }
}

/** The provider's models, found by typing; an ID that isn't listed can be taken as it was typed. */
@Composable
private fun ModelSheet(vm: CoachViewModel, onDismiss: () -> Unit) {
    val models by vm.models.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(vm) { if (hasKey && vm.models.value == null) vm.loadModels() }
    val typed = query.trim()
    val hits = models.orEmpty().filter { it.id.contains(typed, ignoreCase = true) }
    val pick = { id: String ->
        vm.setModel(id)
        onDismiss()
    }
    HaloSheet(onDismiss, stringResource(R.string.halo_coach_model), stringResource(R.string.halo_coach_model_hint)) {
        HaloSearchField(query, stringResource(R.string.halo_coach_models_filter), { query = it })
        PageGroup {
            val byHand = typed.isNotEmpty() && hits.none { it.id == typed }
            if (byHand) ActionRow(
                stringResource(R.string.halo_coach_model_use, typed), { pick(typed) }, icon = AppIcons.PencilEdit, divider = false,
            )
            hits.take(MODELS_SHOWN).forEachIndexed { i, m ->
                NavRow(
                    m.id, if (m.vision) stringResource(R.string.halo_coach_model_vision) else null, onClick = { pick(m.id) },
                    below = true, divider = byHand || i > 0,
                )
            }
            when {
                hits.size > MODELS_SHOWN -> NoteInRows(stringResource(R.string.halo_coach_models_more, hits.size - MODELS_SHOWN))
                !hasKey -> NoteInRows(stringResource(R.string.halo_coach_models_key))
                problem != null -> problem?.let { NoteInRows(stringResource(it)) }
                models == null -> NoteInRows(stringResource(R.string.halo_curves_loading))
                hits.isEmpty() -> NoteInRows(stringResource(R.string.halo_search_none))
            }
        }
    }
}

@Composable
private fun NotesGroup(vm: CoachViewModel, onClear: () -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    PageGroup(heading = stringResource(R.string.halo_coach_notes_group), footnote = stringResource(R.string.halo_coach_notes_empty)) {
        if (notes.isNotBlank()) SelectionContainer {
            Text(notes, Modifier.inRows(), color = Color.White, style = GlowType.body)
        }
        AskField(stringResource(R.string.halo_coach_note_add), busy = false, vm::addNote, Modifier.inRows())
        if (notes.isNotBlank()) ActionRow(
            stringResource(R.string.halo_coach_notes_clear), onClear, icon = AppIcons.Trash, destructive = true,
        )
    }
}

@Composable
private fun SentGroup(vm: CoachViewModel) {
    val sent by vm.sent.collectAsStateWithLifecycle()
    PageGroup(heading = stringResource(R.string.halo_coach_privacy_group), footnote = stringResource(R.string.halo_coach_privacy_note)) {
        val shown = sent
        ActionRow(
            stringResource(if (shown == null) R.string.halo_coach_privacy_show else R.string.halo_coach_privacy_hide), vm::toggleSent,
            divider = false,
        )
        if (shown != null) SelectionContainer {
            Text(shown, Modifier.inRows(), color = GlowType.noteColor, style = GlowType.secondary)
        }
    }
}

private val Coach.Provider.other get() = when (this) {
    Coach.Provider.Venice -> Coach.Provider.OpenRouter
    Coach.Provider.OpenRouter -> Coach.Provider.Venice
}

@Composable
@ReadOnlyComposable
private fun providerName(p: Coach.Provider): String =
    stringResource(if (p == Coach.Provider.Venice) R.string.halo_coach_venice else R.string.halo_coach_openrouter)

private const val MODELS_SHOWN = 30
