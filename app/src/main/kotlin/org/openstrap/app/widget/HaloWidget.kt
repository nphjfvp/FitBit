package org.openstrap.app.widget

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.MainActivity
import org.openstrap.app.OpenStrapApp
import org.openstrap.app.R
import org.openstrap.app.data.WidgetKind
import org.openstrap.app.data.catching
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.i18n.Strings
import org.openstrap.app.presentation.ClockSetting
import org.openstrap.app.presentation.TimeOfDay
import org.openstrap.app.ui.theme.Greys

/**
 * The Wecker widget: what Halo's smart alarm does next, a button that stops it while it rings and turns it on or off
 * otherwise, and the day's recovery, last night's sleep and today's steps as their own widgets show them.
 */
class HaloWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val shown = read(context)
        provideContent { HaloContent(shown) }
    }

    /** What the widget shows. Each figure is a label and a value, null when there's nothing to show yet. */
    data class Shown(
        val alarm: String,
        val enabled: Boolean,
        val ringing: Boolean,
        val figures: List<Pair<String, String>>,
    )

    companion object {
        private const val READ_MS = 12_000L

        private suspend fun read(context: Context): Shown {
            val c = (context.applicationContext as OpenStrapApp).container
            val alarm = c.haloSettings.smartAlarm.first()
            suspend fun <T> figure(kind: WidgetKind, of: (WidgetData) -> T?): T? =
                catching { withTimeoutOrNull(READ_MS) { of(c.widgets.data(kind)) } }
                    .onFailure { e -> Log.w(WIDGET_TAG, "widgets: halo read of $kind failed: $e") }.getOrNull()
            val recovery = figure(WidgetKind.Recovery) { RecoveryWidget.load(it).model }
                ?.let { m -> m.score?.let { s -> m.title to listOfNotNull(s, m.word).joinToString(" ") } }
            val sleep = figure(WidgetKind.Sleep) { SleepWidget.load(it) }?.let { m -> m.asleep?.let { m.title to it } }
            val steps = figure(WidgetKind.Steps) { StepsWidget.load(it).model }?.let { m -> m.title to m.smallText }
            return Shown(alarmLine(alarm, Strings.app), alarm.enabled, c.halo.ringing.value, listOfNotNull(recovery, sleep, steps))
        }

        /** Redraws the widget whenever the alarm's settings, its ringing or a sync change what it shows. */
        fun follow(context: Context, scope: CoroutineScope) {
            val c = (context.applicationContext as OpenStrapApp).container
            scope.launch {
                combine(c.haloSettings.smartAlarm, c.halo.ringing) { a, r -> a to r }.collect { redraw(context) }
            }
            scope.launch { c.strap.syncEnded.collect { redraw(context) } }
        }

        private suspend fun redraw(context: Context) {
            catching { HaloWidget().updateAll(context) }.onFailure { e -> Log.w(WIDGET_TAG, "widgets: halo redraw failed: $e") }
        }
    }
}

/** What the smart alarm does next: off, its window in clock mode, or the sleep it waits for. */
internal fun alarmLine(c: SmartAlarmConfig, strings: Strings, use24Hour: Boolean = ClockSetting.use24Hour): String = when {
    !c.enabled -> strings.get(R.string.halo_widget_off)
    c.mode == SmartAlarmConfig.Mode.Clock -> {
        val end = c.hour * MINUTES_AN_HOUR + c.minute
        strings.format(
            R.string.halo_widget_clock,
            TimeOfDay.minutes(end - c.windowMinutes, use24Hour), TimeOfDay.minutes(end, use24Hour),
        )
    }
    else -> strings.format(
        R.string.halo_widget_length,
        strings.format(R.string.halo_hours_minutes, c.sleepMinutes / MINUTES_AN_HOUR, c.sleepMinutes % MINUTES_AN_HOUR),
    )
}

private const val MINUTES_AN_HOUR = 60

/** The Wecker widget's receiver. */
class HaloWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HaloWidget()
}

/** The button while the alarm rings: stops it, as Aus on its notification does. */
class HaloStopAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        (context.applicationContext as OpenStrapApp).container.halo.stopWake()
    }
}

/** The button otherwise: turns the smart alarm on or off. */
class HaloToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val settings = (context.applicationContext as OpenStrapApp).container.haloSettings
        val c = settings.smartAlarm.first()
        settings.setSmartAlarm(c.copy(enabled = !c.enabled))
    }
}

private val Card = Greys.Card
private val White = ColorProvider(Color.White)
private val Grey = ColorProvider(Color(0x99FFFFFF))
private val Corner = 24.dp
private val Padding = 16.dp
private val SmallGap = 4.dp
private val Gap = 8.dp
private val LabelSize = 13.sp
private val LineSize = 16.sp

@Composable
private fun HaloContent(s: HaloWidget.Shown) {
    val context = androidx.glance.LocalContext.current
    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(Corner).background(Card).padding(Padding)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
    ) {
        Text(context.getString(R.string.halo_widget_name), style = TextStyle(color = Grey, fontSize = LabelSize))
        Spacer(GlanceModifier.height(SmallGap))
        Text(
            if (s.ringing) context.getString(R.string.halo_widget_ringing) else s.alarm,
            style = TextStyle(color = White, fontSize = LineSize, fontWeight = FontWeight.Medium), maxLines = 2,
        )
        Spacer(GlanceModifier.height(Gap))
        s.figures.forEach { (label, value) ->
            Row(GlanceModifier.fillMaxWidth()) {
                Text(label, GlanceModifier.defaultWeight(), style = TextStyle(color = Grey, fontSize = LabelSize), maxLines = 1)
                Text(value, style = TextStyle(color = White, fontSize = LabelSize), maxLines = 1)
            }
        }
        Spacer(GlanceModifier.defaultWeight())
        val (label, action) = when {
            s.ringing -> R.string.halo_wake_stop to actionRunCallback<HaloStopAction>()
            s.enabled -> R.string.halo_widget_turn_off to actionRunCallback<HaloToggleAction>()
            else -> R.string.halo_widget_turn_on to actionRunCallback<HaloToggleAction>()
        }
        Button(
            context.getString(label), action, GlanceModifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(backgroundColor = White, contentColor = ColorProvider(Card)),
        )
    }
}
