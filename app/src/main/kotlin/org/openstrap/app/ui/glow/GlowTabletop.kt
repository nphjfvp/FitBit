package org.openstrap.app.ui.glow

import org.openstrap.app.presentation.DayClock
import org.openstrap.app.ui.theme.Space
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import org.openstrap.app.R
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.glow.draw.GlowMotion
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.draw.chart

/**
 * The top half of a foldable standing half-open on a table: your heart rate, big enough to read from across
 * the room, beating at the latest reading, with the day's trace under it. The app carries on in the bottom half.
 * [live] null (no reading, or no strap connected) shows the latest stored reading, labelled as such.
 */
@Composable
fun GlowTabletopHeart(
    state: DayUiState,
    live: Int?,
    modifier: Modifier = Modifier,
) {
    val now = live ?: state.latestHeartRate
    val style = GlowStyle.chart(MetricColors.heart).copy(motion = GlowMotion.Heartbeat(now ?: 62))
    Column(modifier.statusBarsPadding().padding(horizontal = GlowLayout.Gutter, vertical = Space.S12)) {
        HaloCard(Modifier.fillMaxSize(), tone = CardTone.lit(style)) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                HaloTitle(
                    stringResource(R.string.glow_tabletop_heart_rate),
                    note = stringResource(if (live == null) R.string.glow_tabletop_latest else R.string.glow_tabletop_live),
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    HaloBigNumber(now?.toString() ?: "-", BigNumber.Tabletop)
                    Column(Modifier.padding(start = Space.S12).weight(1f)) {
                        Text(
                            stringResource(R.string.glow_unit_bpm), color = Ink.Secondary, style = GlowType.cardTitle,
                            maxLines = 1,
                        )
                    }
                    state.restingHeartRate?.let {
                        Text(
                            stringResource(R.string.glow_tabletop_resting, it), color = Ink.Strong,
                            style = GlowType.body,
                        )
                    }
                }
                if (state.heartRate.isNotEmpty()) {
                    val values = remember(state.heartRate, state.dayStart, state.dayEnd) {
                        bucket(state.heartRate, state.dayStart..state.dayEnd, 5 * 60)
                    }
                    val resources = LocalResources.current
                    GlowLineChart(values, height = GlowLayout.ChartHeight, labels = DayClock.HOUR_LABELS) { _, v ->
                        resources.getString(R.string.glow_tabletop_bpm, v.toInt())
                    }
                }
            }
        }
    }
}
