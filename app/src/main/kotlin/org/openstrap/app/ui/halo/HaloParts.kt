package org.openstrap.app.ui.halo

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import org.openstrap.app.R
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.Coach
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloIconButton
import org.openstrap.app.ui.glow.HaloIconVariant
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.LineDots
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PlainLine
import org.openstrap.app.ui.glow.rowSides
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.Space
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * What the log pages (gym, blood, coach, planner) share. A card of rows leaves the side inset to its rows, so a note or
 * a field among them has to take it itself, or the card's round corner cuts its words.
 */

/** A note among a card's rows, in line with them. */
@Composable
internal fun NoteInRows(text: String, modifier: Modifier = Modifier, color: Color? = null) =
    HaloNote(text, modifier.rowSides().padding(vertical = Space.S12), color = color)

/** What sits among a card's rows and is no row (a field, a chart, chips): in line with them, clear above and below. */
@Composable
@ReadOnlyComposable
internal fun Modifier.inRows(): Modifier = fillMaxWidth().rowSides().padding(vertical = Space.S8)

/** Why the coach's model gave nothing: [problem] is a string of ours, [error] a step left out or the provider's own words. */
@Composable
internal fun CoachBanner(error: String?, problem: Int?, modifier: Modifier = Modifier) {
    when {
        problem != null -> HaloBanner(BannerKind.Warn, stringResource(R.string.halo_coach_error_title), modifier, stringResource(problem))
        error == Coach.SETUP -> HaloBanner(BannerKind.Warn, stringResource(R.string.halo_coach_error_setup), modifier)
        error == Coach.EMPTY -> HaloBanner(
            BannerKind.Warn, stringResource(R.string.halo_coach_error_title), modifier, stringResource(R.string.halo_coach_error_empty),
        )
        error != null -> HaloBanner(BannerKind.Warn, stringResource(R.string.halo_coach_error_title), modifier, error)
    }
}

/** A question for the coach: grows up to a few lines, and the arrow in it sends. */
@Composable
internal fun AskField(hint: String, busy: Boolean, onSend: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    PageField(
        text, { text = it }, label = null, placeholder = hint, modifier = modifier, maxLines = ASK_LINES,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    ) {
        val ready = !busy && text.isNotBlank()
        HaloIconButton(
            AppIcons.ArrowUp, stringResource(R.string.halo_coach_send),
            {
                onSend(text)
                text = ""
            },
            variant = if (ready) HaloIconVariant.Primary else HaloIconVariant.Control, enabled = ready,
        )
    }
}

/** The day something read from pictures belongs to, typed; [onDate] only gets a day up to [today]. */
@Composable
internal fun DayField(date: LocalDate, today: LocalDate, label: String, onDate: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf(date.format(DAY)) }
    val wrong = Blood.dateOf(text, today) == null
    PageField(
        text, { t ->
            text = t
            Blood.dateOf(t, today)?.let(onDate)
        },
        label = label, error = wrong, placeholder = stringResource(R.string.halo_date_hint), modifier = modifier.inRows(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    if (wrong) NoteInRows(stringResource(R.string.halo_date_wrong), color = MetricColors.warn)
}

/** One line of text to change: Cancel and Save. */
@Composable
internal fun TextSheet(
    title: String,
    initial: String,
    hint: String?,
    onDismiss: () -> Unit,
    note: String? = null,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    HaloSheet(onDismiss, title, note, footer = { SaveButtons(onDismiss) { onSave(text.trim()) } }) {
        PageField(text, { text = it }, label = null, placeholder = hint)
    }
}

/** Cancel and Save, in German as the rest of Halo. */
@Composable
internal fun SaveButtons(onDismiss: () -> Unit, enabled: Boolean = true, onSave: () -> Unit) =
    ButtonPair(stringResource(R.string.halo_cancel), onDismiss, stringResource(R.string.halo_save), onSave, rightEnabled = enabled)

/** Readings and their [days], oldest first. */
@Immutable
internal data class Dated(val days: List<LocalDate>, val values: List<Float>)

/** [readings] as a line on a time axis, its first and last day under it. */
@Composable
internal fun DatedLine(readings: Dated, color: Color, height: Dp, modifier: Modifier = Modifier) {
    val days = readings.days
    Column(modifier, Arrangement.spacedBy(Space.S4)) {
        PlainLine(readings.values, color, height, dots = LineDots.Ends, day = { days[it].toEpochDay() })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (d in listOf(days.first(), days.last())) Text(d.format(DAY), color = GlowType.noteColor, style = GlowType.secondary)
        }
    }
}

private const val ASK_LINES = 5

/** Halo's own pages are in German, so their days are too. */
internal val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M.uuuu", Locale.GERMAN)
private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d.M.", Locale.GERMAN)

/** A day as "Samstag, 13.12.", with its year once that isn't [today]'s. */
internal fun dayText(date: LocalDate, today: LocalDate): String = date.format(if (date.year == today.year) WEEKDAY else DAY)

/** Asks for the precise location. Since Android 12 the system ignores that without the rough one beside it. */
@Composable
internal fun rememberLocationAsk(onAnswer: (granted: Boolean) -> Unit): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onAnswer(it[Manifest.permission.ACCESS_FINE_LOCATION] == true)
    }
    return { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
}
