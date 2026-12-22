// The set being typed and the fields that type it; the keyed effect asks for the keyboard once.
@file:Suppress("MatchingDeclarationName", "UnnecessaryLaunchedEffect")

package org.openstrap.app.ui.halo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import org.openstrap.app.R
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.Lifts
import org.openstrap.app.halo.Lifts.Kind
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.GlowSegments
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloRow
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.HaloStepper
import org.openstrap.app.ui.glow.RowLead
import org.openstrap.app.ui.glow.RowSpec
import org.openstrap.app.ui.glow.StepperNumber
import org.openstrap.app.ui.glow.StepperSize
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.Corner
import org.openstrap.app.ui.theme.OnSurface
import org.openstrap.app.ui.theme.Space
import kotlin.math.roundToInt

/** A set being typed, [rir] the reps that were still left in it. */
@Stable
internal class SetDraft(kind: Kind, kg: String, reps: String, rir: Int? = null) {
    var kind by mutableStateOf(kind)
    var kg by mutableStateOf(kg)
    var reps by mutableStateOf(reps)
    var rir by mutableStateOf(rir)

    /** The set as typed, or null while a number is missing. */
    fun lift(at: Long = 0): Lifts.Lift? {
        val weight = Blood.number(kg)?.takeIf { it >= 0 }
        val count = Blood.number(reps)?.roundToInt()?.takeIf { it > 0 }
        return if (weight == null || count == null) null else Lifts.Lift(kind, weight, count, at, rir.takeIf { kind == Kind.Normal })
    }

    companion object {
        /** The next set: as the last working set of [done], else as advised, as the last set of any kind or as planned. */
        fun next(done: List<Lifts.Lift>, advice: Lifts.Advice?, plan: Lifts.Plan? = null): SetDraft {
            val like = done.lastOrNull { it.kind != Kind.Warmup }
            val any = done.lastOrNull()
            return SetDraft(
                Kind.Normal, (like?.kg ?: advice?.kg ?: any?.kg)?.let(::bloodNumber).orEmpty(),
                (like?.reps ?: advice?.reps ?: any?.reps ?: plan?.reps)?.toString().orEmpty(),
            )
        }

        fun of(l: Lifts.Lift) = SetDraft(l.kind, bloodNumber(l.kg), l.reps.toString(), l.rir)

        val Saver = listSaver<SetDraft, String>(
            save = { listOf(it.kind.name, it.kg, it.reps, it.rir?.toString().orEmpty()) },
            restore = { s -> s.drop(1).let { (kg, reps, rir) -> SetDraft(Kind.valueOf(s[0]), kg, reps, rir.toIntOrNull()) } },
        )
    }
}

/** A set's kind, weight, reps and the reps left in it, each a tap or a few to change. */
@Composable
internal fun SetFields(draft: SetDraft, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.inRows(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            for (k in Kind.entries) {
                HaloChip(
                    kindText(k), { draft.kind = k }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main,
                    selected = draft.kind == k, role = Role.RadioButton,
                )
            }
        }
        NumberRow(stringResource(R.string.halo_lifts_kg), draft.kg, { draft.kg = it }, KG_STEP, KG)
        NumberRow(stringResource(R.string.halo_lifts_reps), draft.reps, { draft.reps = it }, 1.0)
        // To failure says it already, and a warm-up is meant to be easy.
        if (draft.kind == Kind.Normal) Column(Modifier.inRows(), Arrangement.spacedBy(Space.S4)) {
            HaloNote(stringResource(R.string.halo_lifts_rir))
            GlowSegments(
                (0 until Lifts.EFFECTIVE).map { it.toString() } + stringResource(R.string.halo_lifts_rir_more, Lifts.EFFECTIVE),
                draft.rir?.coerceAtMost(Lifts.EFFECTIVE) ?: -1, { draft.rir = it.takeIf { n -> n != draft.rir } },
            )
        }
    }
}

/** A number between minus and plus by [step]; a tap on it types it instead. */
@Composable
private fun NumberRow(label: String, value: String, onChange: (String) -> Unit, step: Double, unit: String? = null) {
    var typing by remember { mutableStateOf(false) }
    val by = { d: Double ->
        typing = false
        onChange(bloodNumber(((Blood.number(value) ?: 0.0) + d).coerceAtLeast(0.0)))
    }
    HaloRow(
        label, divider = false,
        trail = {
            HaloStepper(
                stringResource(R.string.halo_lifts_less, label), stringResource(R.string.halo_lifts_more, label),
                { by(-step) }, { by(step) }, size = StepperSize.Row,
            ) {
                Box(
                    Modifier.fillMaxSize().clip(Corner.Chip)
                        .clickable(enabled = !typing, onClickLabel = label, role = Role.Button) { typing = true },
                    contentAlignment = Alignment.Center,
                ) {
                    if (typing) TypedNumber(value, onChange, onDone = { typing = false })
                    else StepperNumber(value.ifEmpty { NONE }, unit, size = StepperSize.Row)
                }
            }
        },
    )
}

/** The number being typed, all of it picked so the first digit replaces it; done once the keyboard or the field is left. */
@Composable
private fun TypedNumber(value: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(0, value.length))) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    BasicTextField(
        field,
        { f ->
            field = f.copy(text = f.text.take(MAX_TYPED))
            onChange(field.text)
        },
        Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) focused = true else if (focused) onDone() },
        textStyle = StepperSize.Row.number.copy(color = Color.White, textAlign = TextAlign.Center), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }), cursorBrush = SolidColor(Color.White),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** A set's mark (its number, W or F) in a circle, where other rows have their icon. */
internal fun setLead(mark: String) = RowLead.custom(RowSpec.Tile) {
    Box(Modifier.size(RowSpec.Tile).clip(CircleShape).background(OnSurface.control), contentAlignment = Alignment.Center) {
        Text(mark, color = Color.White, style = GlowType.secondary)
    }
}

/** A set done, to correct or to take out. */
@Composable
internal fun SetSheet(set: Lifts.Lift, onDismiss: () -> Unit, onChange: (Lifts.Lift?) -> Unit) {
    val draft = rememberSaveable(saver = SetDraft.Saver) { SetDraft.of(set) }
    val lift = draft.lift(set.at)
    HaloSheet(
        onDismiss, stringResource(R.string.halo_lifts_set_edit),
        footer = { SaveButtons(onDismiss, enabled = lift != null) { onChange(lift ?: set) } },
    ) {
        SetFields(draft)
        ActionRow(
            stringResource(R.string.halo_lifts_set_delete), { onChange(null) }, icon = AppIcons.Trash, destructive = true, divider = false,
        )
    }
}

private const val KG_STEP = 2.5
private const val MAX_TYPED = 6
private const val NONE = "0"
