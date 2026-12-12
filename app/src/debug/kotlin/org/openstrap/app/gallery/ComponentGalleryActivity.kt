package org.openstrap.app.gallery

import org.openstrap.app.ui.glow.CardTone
import org.openstrap.app.ui.glow.HaloCard
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openstrap.app.ui.glow.CardSize
import org.openstrap.app.ui.glow.draw.CoreShape
import org.openstrap.app.ui.glow.DotMatrixText
import org.openstrap.app.ui.glow.draw.DotSize
import org.openstrap.app.ui.glow.GlowGrid
import org.openstrap.app.ui.glow.draw.GlowMood
import org.openstrap.app.ui.glow.draw.GlowMotion
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.GlowType
import org.openstrap.app.ui.glow.draw.LightAngle
import org.openstrap.app.ui.glow.ListPanel
import org.openstrap.app.ui.glow.MetricRow
import org.openstrap.app.ui.glow.LocalGlowMood
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.OpenStrapTheme
import org.openstrap.app.data.Phase
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.device.WorkoutState
import org.openstrap.app.presentation.WorkoutWords
import org.openstrap.app.ui.glow.LineDots
import org.openstrap.app.ui.glow.PeakBars
import org.openstrap.app.ui.glow.PlainLine
import org.openstrap.app.ui.glow.StatusDot
import org.openstrap.app.ui.glow.TrendBad
import org.openstrap.app.ui.glow.TrendGood
import org.openstrap.app.ui.glow.live.EffortBar
import org.openstrap.app.ui.glow.live.RoundBar
import org.openstrap.app.ui.glow.live.WorkoutHeartCard
import org.openstrap.app.ui.glow.live.ZoneTimeBar
import org.openstrap.app.ui.workout.IntervalMoment
import org.openstrap.app.ui.workout.ZoneSeconds

/**
 * Debug builds only: every design v2 foundation piece on one scrolling screen, to check them on a phone, then the live
 * workout's parts with fixed numbers, which an emulator can't show otherwise (no strap, no workout).
 * `adb shell am start -n org.openstrap.app.dev/org.openstrap.app.gallery.ComponentGalleryActivity` (the dev build), with
 * `--es section live` for the live parts alone, `--es section pictures` for the picture cards' pictures, `--es section share`
 * for every share card.
 */
class ComponentGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val section = intent.getStringExtra("section")
        setContent {
            OpenStrapTheme {
                when (section) {
                    "mind" -> MindLive()
                    "share" -> SharePreview()
                    else -> Gallery(section == "live", section == "pictures")
                }
            }
        }
    }
}

/** A glow card style as the v2 mockups draw it: a near-black oval core, light from [angle]. */
private fun glow(color: Color, angle: Float? = null) = GlowStyle(
    color = color,
    coreShape = CoreShape.Radial,
    coreWidth = 0.95f, coreHeight = 0.85f, coreBlur = 26.dp, coreLightness = 0.03f,
    toneShift = -12f, toneWidth = 14.dp,
    glowSize = 26.dp, glowStrength = 0.85f,
    lightAngle = angle,
)

private val Charge = GlowStyle.Ember

@Composable
private fun Gallery(liveOnly: Boolean, picturesOnly: Boolean = false) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Inset the scrolling area itself, so nothing scrolls under the status or navigation bar.
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = GlowGrid.Gutter, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(GlowGrid.Gap),
    ) {
        if (liveOnly) {
            LiveParts()
            return@Column
        }
        if (picturesOnly) {
            PictureGallery()
            return@Column
        }
        Heading("Glow cards, light angle")
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            AngleCard("Waking up", "Lower left", MetricColors.readiness, LightAngle.LowerLeft, Modifier.weight(1f))
            AngleCard("Midday", "Above", MetricColors.temperature, LightAngle.Above, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            AngleCard("Workout time", "Upper right", MetricColors.heart, LightAngle.UpperRight, Modifier.weight(1f))
            AngleCard("Evening", "Lower right", Color(0xFF7C6CF0), LightAngle.LowerRight, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            AngleCard("After your run", "Below", MetricColors.load, LightAngle.Below, Modifier.weight(1f))
            HaloCard(
                Modifier.weight(1f).height(GlowGrid.UnitHeight),
                tone = CardTone.lit(glow(MetricColors.heart).copy(motion = GlowMotion.Heartbeat(64))),
            ) { GlowText("Heart rate", "64", "Live, beating") }
        }

        Heading("Glow cards, light level")
        // Tall cards (one unit wide, two high), as Charge sits on the grid.
        listOf(listOf(0f, 0.3f), listOf(0.7f, 1f)).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
                pair.forEach { level ->
                    HaloCard(
                        Modifier.weight(1f).height(GlowGrid.height(CardSize.Tall)!!),
                        tone = CardTone.lit(Charge.copy(lightLevel = level)),
                    ) { GlowText("Charge", "${(level * 100).toInt()}", "Light level") }
                }
            }
        }

        Heading("Hero and second glow card")
        HaloCard(
            Modifier.fillMaxWidth().height(GlowGrid.UnitHeight),
            tone = CardTone.lit(glow(MetricColors.readiness, LightAngle.LowerLeft)),
        ) {
            GlowText("Recovery", "78", "A good day for effort")
        }
        HaloCard(Modifier.fillMaxWidth().height(GlowGrid.UnitHeight), tone = CardTone.lit(Charge.copy(lightLevel = 0.62f, second = true))) {
            GlowText("Charge", "62", "Second card, softer light")
        }

        Heading("Edge light cards")
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            Edge("Resting heart rate", "52", "Usual", MetricColors.heart, Modifier.weight(1f))
            Edge("Skin temperature", "34.6", "Above your normal", MetricColors.temperature, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            Edge("HRV", "41", "Below your normal", MetricColors.hrv, Modifier.weight(1f))
            Edge("Steps", "6,420", "80% of your goal", MetricColors.steps, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            Edge("Heart rate", "71", "Now", MetricColors.heart, Modifier.weight(1f))
            Edge("Recovery", "78", "This morning", MetricColors.readiness, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
            Edge("Last night", "7:40", "Asleep", MetricColors.sleepDeep, Modifier.weight(1f))
            Edge("Load", "64", "Above your normal", MetricColors.load, Modifier.weight(1f))
        }

        Heading("Grouped list")
        ListPanel(title = "Your body this morning", note = "Against your normal") {
            MetricRow("Resting heart rate", MetricColors.heart, "52", "Usual", onClick = {})
            MetricRow(
                "HRV", MetricColors.hrv, "41", "Below your normal",
                tag = org.openstrap.app.ui.dashboard.NewsTag("Below normal", goal = false), onClick = {},
            )
            MetricRow("Blood oxygen", MetricColors.spo2, "97%", "Usual", onClick = {})
            MetricRow("Breathing rate", MetricColors.sleepLight, null, "After your first night")
        }

        GlowMood.entries.forEach { mood ->
            Heading("Mood: ${mood.name}")
            CompositionLocalProvider(LocalGlowMood provides mood) {
                Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
                    HaloCard(
                        Modifier.weight(1f).height(GlowGrid.UnitHeight),
                        tone = CardTone.lit(glow(MetricColors.readiness, LightAngle.LowerLeft)),
                    ) {
                        GlowText("Recovery", "78", "Lower left")
                    }
                    Edge("Last night", "7:40", "Asleep", MetricColors.sleepDeep, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
                    HaloCard(Modifier.weight(1f).height(GlowGrid.UnitHeight), tone = CardTone.lit(Charge.copy(lightLevel = 0.4f))) {
                        GlowText("Charge", "40", "Level")
                    }
                    Edge("HRV", "41", "Below your normal", MetricColors.hrv, Modifier.weight(1f))
                }
            }
        }
        LiveParts()
        Spacer(Modifier.height(24.dp))
    }
}

/** A run 25 minutes in, recording on the phone, for the live parts. */
private val LiveRun = WorkoutState.Recording(AppWorkout(start = LIVE_START, end = null, sportType = 1), maxHeartRate = 190)

private const val LIVE_START = 1_792_000_000L
private const val LIVE_ACTIVE = 1534L

private val LiveZones = ZoneSeconds(listOf(120, 420, 780, 180, 34))

/** A calm session's heart rate settling from the high 80s, as the mind screen draws it. */
internal val MindLine: List<Float?> = List(120) { i -> 88f - i / 8f + (i % 7) * 0.6f }

/**
 * The live workout's parts (workouts spec 2.3) with fixed numbers: the heart card, the bars, rings and lines the kinds'
 * screens are built from, the top bar's status dots and the moving time.
 */
// The parts' numbers are fixed sample readings, picked to show each part mid workout, not tuning values.
@Suppress("MagicNumber")
@Composable
private fun LiveParts(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GlowGrid.Gap)) {
        Heading("Live parts")
        // A walk 24 min in at 112 bpm, zone 1: one sport colour everywhere, the zone as a chip (workout-rules.md, Colour).
        val walk = org.openstrap.app.ui.workout.Glance.of(
            org.openstrap.app.ui.workout.GlanceInput(
                org.openstrap.app.data.SportTypes.WALK, LIVE_START + 1452, 1452, null, 112, true, 190,
                org.openstrap.app.data.HeartZones.STANDARD, true, 2310f, pace = 624.0, averagePace = 624.0, activeKcal = 96f,
            ),
        )
        Label("Today, during a walk")
        org.openstrap.app.ui.glow.LiveHero(walk, org.openstrap.app.data.SportTypes.WALK, walk.clock, {}, {}, Modifier.fillMaxWidth())
        Label("Heart line")
        org.openstrap.app.ui.glow.live.LiveCard { org.openstrap.app.ui.glow.live.HeartLine(112, 190, false) }
        Label("Floating bar")
        org.openstrap.app.ui.glow.WorkoutCapsule(walk.copy(line1 = "Walk, 24:12", line2 = "2.31 km", bpm = 112), {}, {})
        Label("Live heart card, with the zone time bar")
        WorkoutHeartCard(
            LiveRun, 148, LiveZones, connected = true, active = { LIVE_ACTIVE }, Modifier.fillMaxWidth(), zoneBar = true,
        )
        Label("Live heart card, paused")
        val paused = LiveRun.copy(workout = LiveRun.workout.copy(pausedAt = LIVE_START + LIVE_ACTIVE))
        WorkoutHeartCard(paused, 148, LiveZones, connected = true, active = { LIVE_ACTIVE }, Modifier.fillMaxWidth())
        Label("Zone time bar, in zone 3")
        ZoneTimeBar(LiveZones, current = 2)
        Label("Effort bar, a game at 3 of 5")
        EffortBar(3)
        Label("Round bar, round 3 of 8 under way")
        RoundBar(IntervalMoment(Phase.Work(round = 3, start = 0, endsAt = 20), round = 3, rounds = 8, left = 8))
        Label("Peak bars, five rounds of eight")
        PeakBars(
            listOf(158, 166, 171, null, 169), { MetricColors.heart }, Modifier.fillMaxWidth(), height = 56.dp, rounds = 8, corner = 3.dp,
        )
        Label("Mind heart line")
        PlainLine(MindLine, MetricColors.evening.copy(alpha = 0.7f), 64.dp, smooth = false, dots = LineDots.Last, stroke = 2.dp)
        Label("Status dots")
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
            StatusDot("GPS good", TrendGood, dotAfter = true)
            StatusDot("Strap 82%", TrendGood, dotAfter = true)
            StatusDot(WorkoutWords.STRAP_GONE, TrendBad, dotAfter = true)
        }
    }
}

/** What the part under it is, small. */
@Composable
private fun Label(text: String) {
    Text(
        text, color = Ink.Secondary, style = GlowType.secondary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

@Composable
private fun AngleCard(title: String, note: String, color: Color, angle: Float, modifier: Modifier) {
    HaloCard(modifier.height(GlowGrid.UnitHeight), tone = CardTone.lit(glow(color, angle))) {
        GlowText(title, "${angle.toInt()}", note)
    }
}

// The colour stays for the gallery's calls: a Halo grey card has no coloured rim.
@Suppress("UnusedParameter")
@Composable
private fun Edge(
    title: String,
    value: String,
    status: String,
    color: Color,
    modifier: Modifier,
) {
    HaloCard(modifier.height(GlowGrid.UnitHeight)) {
        CardText(title, value, status)
    }
}

/** A title at the top, the number and a status line at the bottom. */
@Composable
private fun ColumnScope.CardText(title: String, value: String, status: String, valueColor: Color = Color.White) {
    Text(title, color = Color.White, style = GlowType.cardTitle)
    Spacer(Modifier.weight(1f))
    DotMatrixText(value, dot = DotSize.Edge, color = valueColor)
    Text(status, color = Ink.Secondary, style = GlowType.secondary, modifier = Modifier.padding(top = 6.dp))
}

/** [CardText] for a glow card, whose content is a box. */
@Composable
private fun GlowText(title: String, value: String, status: String) {
    Column(Modifier.fillMaxSize()) { CardText(title, value, status) }
}
