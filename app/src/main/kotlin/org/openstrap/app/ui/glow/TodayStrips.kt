package org.openstrap.app.ui.glow

import org.openstrap.app.ui.theme.IconSize
import org.openstrap.app.ui.theme.Space
import org.openstrap.app.ui.theme.Greys
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import org.openstrap.app.i18n.Strings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.openstrap.app.data.CheckIn
import org.openstrap.app.data.Workouts
import org.openstrap.app.data.db.HealthAlertRow
import org.openstrap.app.presentation.AFTER_FIRST_NIGHT
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.WAITING_LAST_NIGHT
import org.openstrap.app.presentation.Metric
import org.openstrap.app.presentation.TodayCopy
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.AppIcons

/*
 * The full-width strips on Today: last night, check-in, start a workout and the strap's alerts.
 */

/* ---------------------------------------------- Strips ---------------------------------------------- */

/** A full-width strip: a state or an action, [CardSpec.StripHeight] high unless its words need more. */
@androidx.compose.runtime.NonRestartableComposable
@Composable
internal fun TodayStrip(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    HaloCard(modifier, size = HaloCardSize.Strip, onClick = onClick, content = content)

/**
 * Last night, collapsed to one line once the morning is over (spec 4.2). [stuck]: it's still on the strap. Before
 * the first night it says when it fills, not that there was none.
 */
@Composable
internal fun LastNightStrip(state: DayUiState, onClick: () -> Unit, modifier: Modifier = Modifier, stuck: Boolean = false, firstNights: Boolean = false) =
    TodayStrip(modifier, onClick = onClick) {
        HaloTitle(stringResource(R.string.glow_today_last_night), note = TodayCopy.lastNight(
            state.asleepSeconds, state.sleep?.score,
        ) ?: when {
                firstNights -> AFTER_FIRST_NIGHT
                stuck -> WAITING_LAST_NIGHT
                else -> stringResource(R.string.glow_today_no_sleep)
            })
    }

/**
 * The morning check-in: how you feel, 1 to 5. It never changes the score; it's how the score gets checked. A strip,
 * so lit from below in the neutral light (spec 2.5): a question, not Recovery's.
 */
@Composable
internal fun CheckInStrip(feeling: Int?, onCheckIn: (Int?) -> Unit, modifier: Modifier = Modifier) =
    TodayStrip(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.glow_today_check_in_title), color = Color.White, style = GlowType.cardTitle, maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (feeling != null) Text(CheckIn.label(feeling), color = Ink.Secondary, style = GlowType.secondary)
        }
        Spacer(Modifier.height(Space.S12))
        // Tapping the chosen one again takes the answer back.
        val values = (CheckIn.MIN..CheckIn.MAX).toList()
        GlowSegments(values.map { "$it" }, feeling?.let(values::indexOf) ?: -1, { onCheckIn(values[it].takeIf { v -> v != feeling }) })
        // Words at both ends, so before answering it's clear which end is good.
        Row(
            Modifier.fillMaxWidth().padding(top = Space.S8, start = Space.S8, end = Space.S8),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(CheckIn.label(CheckIn.MIN), color = Ink.Secondary, style = GlowType.secondary, maxLines = 1)
            Text(CheckIn.label(CheckIn.MAX), color = Ink.Secondary, style = GlowType.secondary, maxLines = 1)
        }
    }

/**
 * Start a workout: a single-row grey card, the title with your usual sport under it ("Your usual, outdoor run") and a
 * play button, ringed by a travelling rainbow light ([movingBorder]), where a card's chevron would be (boards
 * HaloTodayWaking, HaloTodayAfter, HaloTodayEvening). One thing to do, so the whole row is the button; it opens Ready
 * with that sport.
 */
@Composable
internal fun StartWorkoutStrip(sport: Int, onStart: (Int) -> Unit, modifier: Modifier = Modifier) {
    val name = Workouts.sportName(sport)
    // A strip that does one thing is a button: its title is plain text, with no caret (spec 2.5, Tappable says so).
    TodayStrip(modifier, onClick = { onStart(sport) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                Text(stringResource(R.string.glow_today_start_title), color = Color.White, style = GlowType.cardTitle, maxLines = 1)
                Text(
                    stringResource(
                        R.string.glow_today_start_usual,
                        name.split(" ").joinToString(" ") { w -> if (w.all { it.isUpperCase() || it.isDigit() }) w else w.lowercase() },
                    ),
                    color = Ink.Secondary,
                    style = GlowType.secondary, maxLines = 1,
                )
            }
            Spacer(Modifier.width(Space.S12))
            Box(
                Modifier.size(40.dp).movingBorder(CircleShape).clip(CircleShape).background(Greys.Raised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.PlayFill, null, tint = Color.White, modifier = Modifier.size(IconSize.GlyphS))
            }
        }
    }
}

/** What the strap warned about, in the words of its notification. Codes as in HealthAlert.Type. */
internal fun alertText(a: HealthAlertRow, strings: Strings = Strings.app): String = when (a.type) {
    1 -> strings.format(R.string.glow_today_alert_high_hr, a.value)
    2 -> strings.format(R.string.glow_today_alert_low_hr, a.value)
    3 -> strings.format(R.string.glow_today_alert_high_stress, a.value)
    4 -> strings.format(R.string.glow_today_alert_low_spo2, a.value)
    5 -> strings.get(R.string.glow_today_alert_irregular)
    else -> strings.get(R.string.glow_today_alert_other)
}

private fun alertMetric(a: HealthAlertRow) = when (a.type) { 3 -> Metric.Stress; 4 -> Metric.Spo2; else -> Metric.HeartRate }

/** "From your strap": the newest of the day's alerts, opening its metric, with how many more there were. */
@Composable
internal fun AlertsStrip(alerts: List<HealthAlertRow>, onOpenMetric: (Metric) -> Unit, modifier: Modifier = Modifier) {
    val newest = alerts.maxByOrNull { it.timestamp } ?: return
    TodayStrip(modifier, onClick = { onOpenMetric(alertMetric(newest)) }) {
        HaloTitle(stringResource(R.string.glow_today_alerts_title), note = if (alerts.size > 1) {
                pluralStringResource(R.plurals.glow_today_alerts_more, alerts.size - 1, alerts.size - 1)
            } else {
                clock(newest.timestamp)
            })
        Text(
            if (alerts.size > 1) {
                stringResource(R.string.glow_today_alert_at, alertText(newest), clock(newest.timestamp))
            } else {
                stringResource(R.string.glow_today_alert_line, alertText(newest))
            },
            color = Ink.Strong, style = GlowType.secondary,
        )
        // The wellness disclaimer is a footnote: it lives on the page the strip opens, not in a strip.
    }
}
