@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject
import org.openstrap.app.R
import org.openstrap.app.halo.Coach
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.i18n.Strings
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.theme.Space
import org.openstrap.app.presentation.TimeOfDay
import java.time.LocalDateTime

/** The coach: setup until a key and model are set, then the chat, the notepad and what is sent. */
@Composable
internal fun CoachScreen(vm: CoachViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val error by vm.error.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val ready = hasKey && model != null
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_coach_title), onBack) }
        problem?.let { item { HaloBanner(BannerKind.Warn, stringResource(it)) } }
        error?.let { e ->
            item {
                HaloBanner(
                    BannerKind.Warn,
                    if (e == Coach.SETUP) stringResource(R.string.halo_coach_error_setup) else stringResource(R.string.halo_coach_error, e),
                )
            }
        }
        if (ready) {
            item { ChatGroup(vm) }
            item { NotesGroup(vm) }
            item { SentGroup(vm) }
        }
        item { SetupGroup(vm) }
    }
}

/** The coach on Today: its last answer, a line to ask, and the way into the whole chat. */
@Composable
internal fun TodayCoach(vm: CoachViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val history by vm.history.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    PageGroup(modifier.padding(vertical = Space.S8), heading = stringResource(R.string.halo_coach_title)) {
        if (!hasKey || model == null) {
            ActionRow(stringResource(R.string.halo_coach_today_setup), onOpen, divider = false)
            return@PageGroup
        }
        val last = history.lastOrNull { it.role == "assistant" && !it.text.isNullOrBlank() }?.text?.replace("**", "")
        val shown = if (busy) stringResource(R.string.halo_coach_thinking) else last ?: stringResource(R.string.halo_coach_today_hint)
        Text(
            shown, color = if (last != null && !busy) Color.White else GlowType.noteColor, style = GlowType.body,
            maxLines = TODAY_LINES, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = Space.S8),
        )
        PageField(text, { text = it }, label = null, placeholder = stringResource(R.string.halo_coach_input), enabled = !busy)
        ActionRow(
            stringResource(R.string.halo_coach_send),
            {
                vm.send(text)
                text = ""
                onOpen()
            },
            enabled = !busy && text.isNotBlank(), busy = busy,
        )
        ActionRow(stringResource(R.string.halo_coach_open), onOpen)
    }
}

private const val TODAY_LINES = 4

@Composable
private fun ChatGroup(vm: CoachViewModel) {
    val history by vm.history.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val onSend: (String) -> Unit = { vm.send(it) }
    var text by rememberSaveable { mutableStateOf("") }
    PageGroup(heading = stringResource(R.string.halo_coach_chat_group)) {
        val shown = history.filter { it.role == "user" || it.role == "tool" || !it.text.isNullOrBlank() }
        if (shown.isEmpty()) HaloNote(stringResource(R.string.halo_coach_empty))
        for (m in shown) {
            when (m.role) {
                "user" -> Bubble(stringResource(R.string.halo_coach_you), m.text.orEmpty())
                "tool" -> HaloNote(toolText(m.text.orEmpty()))
                else -> Bubble(stringResource(R.string.halo_coach_name), m.text.orEmpty().replace("**", ""))
            }
        }
        if (busy) HaloNote(stringResource(R.string.halo_coach_thinking))
        PageField(
            text, { text = it }, label = null, placeholder = stringResource(R.string.halo_coach_input), enabled = !busy,
            modifier = Modifier.padding(top = Space.S8),
        )
        val send = { s: String ->
            onSend(s)
            if (s == text) text = ""
        }
        ActionRow(stringResource(R.string.halo_coach_send), { send(text) }, enabled = !busy && text.isNotBlank(), busy = busy)
        val checkin = stringResource(R.string.halo_coach_checkin)
        val day = stringResource(R.string.halo_coach_day)
        val sleep = stringResource(R.string.halo_coach_sleep)
        ActionRow(stringResource(R.string.halo_coach_checkin_row), { send(checkin) }, enabled = !busy)
        ActionRow(stringResource(R.string.halo_coach_day_row), { send(day) }, enabled = !busy)
        ActionRow(stringResource(R.string.halo_coach_sleep_row), { send(sleep) }, enabled = !busy)
    }
}

@Composable
private fun Bubble(who: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = Space.S8), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
        Text(who, color = GlowType.noteColor, style = GlowType.secondary)
        SelectionContainer { Text(text, color = Color.White, style = GlowType.body) }
    }
}

/** What a tool did, from its JSON answer ([org.openstrap.app.halo.CoachAgent]). */
private fun toolText(json: String): String {
    val o = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
    val what = when (o.optString("kind")) {
        MedPlan.Kind.Elvanse.name -> Strings.app.format(R.string.halo_med_entry_elvanse, o.optInt("mg"))
        MedPlan.Kind.Caffeine.name -> Strings.app.get(R.string.halo_med_caffeine_lesson)
        else -> Strings.app.get(R.string.halo_coach_kind_tyrosine)
    }
    val at = runCatching { LocalDateTime.parse(o.optString("at")) }.getOrNull()
    val time = at?.let { "${it.toLocalDate()} ${TimeOfDay.format(it.toLocalTime())}" }.orEmpty()
    return when (o.optString("action")) {
        "logged" -> Strings.app.format(R.string.halo_coach_logged, what, time)
        "removed" -> Strings.app.format(R.string.halo_coach_removed, what, time)
        "noted" -> Strings.app.format(R.string.halo_coach_noted, o.optString("text"))
        "logged_exercise" -> Strings.app.format(
            R.string.halo_coach_logged_exercise, o.optString("name"), o.optInt("sets"), o.optString("date"),
        )
        "logged_blood" -> Strings.app.format(
            R.string.halo_coach_logged_blood,
            o.optString("name"), bloodNumber(o.optDouble("value")), o.optString("unit"), o.optString("date"),
        )
        else -> Strings.app.get(
            if (o.optString("reason") == "over_daily_max") R.string.halo_coach_refused_max else R.string.halo_coach_refused,
        )
    }
}

@Composable
private fun NotesGroup(vm: CoachViewModel) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    var line by rememberSaveable { mutableStateOf("") }
    PageGroup(heading = stringResource(R.string.halo_coach_notes_group)) {
        if (notes.isBlank()) {
            HaloNote(stringResource(R.string.halo_coach_notes_empty))
        } else {
            Bubble(stringResource(R.string.halo_coach_name), notes)
        }
        PageField(line, { line = it }, label = null, placeholder = stringResource(R.string.halo_coach_note_add))
        ActionRow(
            stringResource(R.string.halo_coach_note_add),
            {
                vm.addNote(line)
                line = ""
            },
            enabled = line.isNotBlank(),
        )
        if (notes.isNotBlank()) ActionRow(stringResource(R.string.halo_coach_notes_clear), vm::clearNotes, destructive = true)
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
        if (shown != null) SelectionContainer { Text(shown, color = GlowType.noteColor, style = GlowType.secondary) }
        ActionRow(stringResource(R.string.halo_coach_clear), vm::clearChat, destructive = true)
    }
}

@Composable
private fun SetupGroup(vm: CoachViewModel) {
    val provider by vm.provider.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    var key by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    PageGroup(heading = stringResource(R.string.halo_coach_setup_group), footnote = stringResource(R.string.halo_coach_setup_note)) {
        val venice = provider == Coach.Provider.Venice
        NavRow(
            stringResource(R.string.halo_coach_provider),
            stringResource(if (venice) R.string.halo_coach_venice else R.string.halo_coach_openrouter),
            onClick = { vm.setProvider(if (venice) Coach.Provider.OpenRouter else Coach.Provider.Venice) },
            divider = false,
        )
        NavRow(
            stringResource(R.string.halo_coach_key),
            stringResource(if (hasKey) R.string.halo_coach_key_saved else R.string.halo_coach_key_none),
        )
        PageField(
            key, { key = it }, label = null, placeholder = stringResource(R.string.halo_coach_key),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
        ActionRow(
            stringResource(R.string.halo_coach_key_save),
            {
                vm.saveKey(key)
                key = ""
            },
            enabled = key.isNotBlank(),
        )
        NavRow(stringResource(R.string.halo_coach_model), model ?: stringResource(R.string.halo_coach_model_none))
        if (hasKey) ActionRow(stringResource(R.string.halo_coach_models_load), vm::loadModels)
        models?.let { all ->
            PageField(filter, { filter = it }, label = null, placeholder = stringResource(R.string.halo_coach_models_filter))
            // Only a page of matches: OpenRouter lists hundreds, too many rows for one block of the page.
            val hits = all.filter { it.id.contains(filter.trim(), ignoreCase = true) }
            for (m in hits.take(MODELS_SHOWN)) {
                ActionRow(if (m.vision) stringResource(R.string.halo_coach_model_vision, m.id) else m.id, { vm.setModel(m.id) })
            }
            if (hits.size > MODELS_SHOWN) HaloNote(stringResource(R.string.halo_coach_models_more, hits.size - MODELS_SHOWN))
        }
        PageField(
            typed, { typed = it }, label = null, placeholder = stringResource(R.string.halo_coach_model_manual),
            modifier = Modifier.padding(top = Space.S8),
        )
        ActionRow(
            stringResource(R.string.halo_coach_model_use),
            {
                vm.setModel(typed.trim())
                typed = ""
            },
            enabled = typed.isNotBlank(),
        )
    }
}

private const val MODELS_SHOWN = 30
