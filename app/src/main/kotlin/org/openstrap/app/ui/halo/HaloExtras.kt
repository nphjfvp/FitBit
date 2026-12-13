package org.openstrap.app.ui.halo

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.SwitchRow

/** Where the tap test is: its phase ([TapPhase]) and the seconds left in it. */
data class TapTestState(val phase: TapPhase, val secondsLeft: Int)

/** The tap test's steps, 30 s each: still, taps, still, double taps, then done. */
enum class TapPhase(val text: Int) {
    Still(R.string.halo_tap_still),
    Taps(R.string.halo_tap_taps),
    StillAgain(R.string.halo_tap_still),
    Doubles(R.string.halo_tap_doubles),
    Done(R.string.halo_tap_done),
}

// The group's rows, one parameter each.
@Suppress("LongParameterList")
@Composable
internal fun ExtrasGroup(
    move: Boolean,
    findPhone: Boolean,
    tap: TapTestState?,
    onMove: (Boolean) -> Unit,
    onFindPhone: (Boolean) -> Unit,
    onTapTest: () -> Unit,
) {
    PageGroup(heading = stringResource(R.string.halo_extras_group), footnote = stringResource(R.string.halo_extras_note)) {
        SwitchRow(stringResource(R.string.halo_move_on), stringResource(R.string.halo_move_note), move, onMove, divider = false)
        SwitchRow(stringResource(R.string.halo_find_on), stringResource(R.string.halo_find_note), findPhone, onFindPhone)
        if (tap == null || tap.phase == TapPhase.Done) ActionRow(stringResource(R.string.halo_tap_start), onTapTest)
        tap?.let { t ->
            HaloNote(if (t.phase == TapPhase.Done) stringResource(t.phase.text) else stringResource(t.phase.text, t.secondsLeft))
        }
    }
}
