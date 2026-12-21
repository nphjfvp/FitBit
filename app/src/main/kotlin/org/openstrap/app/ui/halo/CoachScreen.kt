@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject
import org.openstrap.app.R
import org.openstrap.app.halo.MedPlan
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloCard
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloIconButton
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageColumn
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloTitle
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.Corner
import org.openstrap.app.ui.theme.OnSurface
import org.openstrap.app.ui.theme.Space
import java.time.LocalDateTime

/** The coach: the chat, with its setup a page behind it, or first while a key or a model is missing. */
@Composable
internal fun CoachScreen(vm: CoachViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    var setup by rememberSaveable { mutableStateOf(false) }
    val ready = hasKey && model != null
    val back = { if (ready && setup) setup = false else onBack() }
    BackHandler(onBack = back)
    if (ready && !setup) CoachChat(vm, contentPadding, back, onSetup = { setup = true }) else CoachSetup(vm, contentPadding, back)
}

/** The coach on Today: its last answer, which opens the chat, and a line to ask. */
@Composable
internal fun TodayCoach(vm: CoachViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val history by vm.history.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    HaloCard(modifier, onClick = onOpen, title = { HaloTitle(stringResource(R.string.halo_coach_title)) }) {
        if (!hasKey || model == null) {
            HaloNote(stringResource(R.string.halo_coach_today_setup))
            return@HaloCard
        }
        val last = history.lastOrNull { it.role == "assistant" && !it.text.isNullOrBlank() }?.text?.let(::plain)
        val shown = if (busy) stringResource(R.string.halo_coach_thinking) else last ?: stringResource(R.string.halo_coach_today_hint)
        Text(shown, color = GlowType.noteColor, style = GlowType.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        AskField(stringResource(R.string.halo_coach_input), busy, onSend = {
            vm.send(it)
            onOpen()
        })
    }
}

/** The chat with its newest line at the foot, over the field: what to ask in a tap, then the field itself. */
@Composable
internal fun CoachChat(vm: CoachViewModel, contentPadding: PaddingValues, onBack: () -> Unit, onSetup: () -> Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    HaloPageColumn(PaddingValues(bottom = maxOf(contentPadding.calculateBottomPadding(), keyboard)), scroll = false) {
        HaloPageHeader(stringResource(R.string.halo_coach_title), onBack) {
            HaloIconButton(AppIcons.SlidersHorizontal, stringResource(R.string.halo_coach_setup_group), onSetup)
        }
        CoachBanner(error, problem)
        Messages(vm)
        val asks = listOf(
            stringResource(R.string.halo_coach_checkin_row) to stringResource(R.string.halo_coach_checkin),
            stringResource(R.string.halo_coach_day_row) to stringResource(R.string.halo_coach_day),
            stringResource(R.string.halo_coach_sleep_row) to stringResource(R.string.halo_coach_sleep),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for ((label, ask) in asks) HaloChip(label, { vm.send(ask) }, enabled = !busy)
        }
        AskField(stringResource(R.string.halo_coach_input), busy, vm::send)
    }
}

@Composable
private fun ColumnScope.Messages(vm: CoachViewModel) {
    val history by vm.history.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val shown = history.filter { it.role == "user" || it.role == "tool" || !it.text.isNullOrBlank() }.asReversed()
    // Laid out from the foot up, so it opens at the newest line and stays there when the keyboard comes.
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(Space.S16, Alignment.Bottom),
    ) {
        if (busy) item { HaloNote(stringResource(R.string.halo_coach_thinking)) }
        items(shown) { m ->
            when (m.role) {
                "user" -> Asked(m.text.orEmpty())
                "tool" -> HaloNote(toolText(m.text.orEmpty()), icon = AppIcons.Notebook)
                else -> SelectionContainer { Text(plain(m.text.orEmpty()), color = Color.White, style = GlowType.body) }
            }
        }
        if (shown.isEmpty()) item { HaloNote(stringResource(R.string.halo_coach_empty)) }
    }
}

/** What the user wrote: a bubble at the right edge. The coach's own words run across the page. */
@Composable
private fun Asked(text: String) {
    Box(Modifier.fillMaxWidth().padding(start = Space.S32), contentAlignment = Alignment.CenterEnd) {
        SelectionContainer {
            Text(
                text, Modifier.clip(Corner.Inner).background(OnSurface.control).padding(horizontal = Space.S16, vertical = Space.S12),
                color = Color.White, style = GlowType.body,
            )
        }
    }
}

/** An answer without the bold marks some models send though asked not to. */
private fun plain(text: String) = text.replace("**", "")

/** What a tool did, from its JSON answer ([org.openstrap.app.halo.CoachAgent]). */
private fun toolText(json: String): String {
    val o = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
    val what = when (o.optString("kind")) {
        MedPlan.Kind.Elvanse.name -> Strings.app.format(R.string.halo_med_entry_elvanse, o.optInt("mg"))
        MedPlan.Kind.Caffeine.name -> Strings.app.get(R.string.halo_med_caffeine_lesson)
        else -> Strings.app.get(R.string.halo_coach_kind_tyrosine)
    }
    val at = runCatching { LocalDateTime.parse(o.optString("at")) }.getOrNull()
    val time = at?.let { "${it.format(DAY)} ${TimeOfDay.format(it.toLocalTime())}" }.orEmpty()
    return when (o.optString("action")) {
        "logged" -> Strings.app.format(R.string.halo_coach_logged, what, time)
        "removed" -> Strings.app.format(R.string.halo_coach_removed, what, time)
        "noted" -> Strings.app.format(R.string.halo_coach_noted, o.optString("text"))
        "logged_exercise" -> Strings.app.format(
            R.string.halo_coach_logged_exercise, o.optString("name"), o.optInt("sets"), day(o.optString("date")),
        )
        "logged_blood" -> Strings.app.format(
            R.string.halo_coach_logged_blood,
            o.optString("name"), bloodNumber(o.optDouble("value")), o.optString("unit"), day(o.optString("date")),
        )
        else -> Strings.app.get(
            if (o.optString("reason") == "over_daily_max") R.string.halo_coach_refused_max else R.string.halo_coach_refused,
        )
    }
}

/** An ISO date from a tool's answer as the rest of Halo writes days. */
private fun day(iso: String): String = runCatching { java.time.LocalDate.parse(iso).format(DAY) }.getOrDefault(iso)
