package org.openstrap.app.ui.halo

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.SwitchRow

/** Where the gesture test is: its phase ([GesturePhase]) and the seconds left in it. */
data class GestureTestState(val phase: GesturePhase, val secondsLeft: Int)

/** The gesture test's steps, 20 s each, then done. The strap log names each by its enum name. */
enum class GesturePhase(val text: Int) {
    Still(R.string.halo_gesture_still),
    Biceps(R.string.halo_gesture_biceps),
    Shake(R.string.halo_gesture_shake),
    Turn(R.string.halo_gesture_turn),
    Press(R.string.halo_gesture_press),
    Lift(R.string.halo_gesture_lift),
    Done(R.string.halo_gesture_done),
}

// The group's rows, one parameter each.
@Suppress("LongParameterList")
@Composable
internal fun ExtrasGroup(
    move: Boolean,
    findPhone: Boolean,
    morning: Boolean,
    gesture: GestureTestState?,
    onMove: (Boolean) -> Unit,
    onFindPhone: (Boolean) -> Unit,
    onMorning: (Boolean) -> Unit,
    onGestureTest: () -> Unit,
) {
    PageGroup(heading = stringResource(R.string.halo_extras_group), footnote = stringResource(R.string.halo_extras_note)) {
        SwitchRow(stringResource(R.string.halo_move_on), stringResource(R.string.halo_move_note), move, onMove, divider = false)
        SwitchRow(stringResource(R.string.halo_find_on), stringResource(R.string.halo_find_note), findPhone, onFindPhone)
        SwitchRow(stringResource(R.string.halo_morning_on), stringResource(R.string.halo_morning_note), morning, onMorning)
        if (gesture == null || gesture.phase == GesturePhase.Done) ActionRow(stringResource(R.string.halo_gesture_start), onGestureTest)
        gesture?.let { t ->
            NoteInRows(if (t.phase == GesturePhase.Done) stringResource(t.phase.text) else stringResource(t.phase.text, t.secondsLeft))
        }
    }
}
