package org.openstrap.app.ui.halo

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.SmartAlarmConfig
import org.openstrap.app.halo.TimeBuzzConfig
import org.openstrap.app.ui.alarms.DAY_LETTERS
import org.openstrap.app.ui.alarms.DAY_NAMES
import org.openstrap.app.ui.alarms.TimeWheels
import org.openstrap.app.ui.alarms.Wheel
import org.openstrap.app.ui.alarms.daysLabel
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.ChipSize
import org.openstrap.app.ui.glow.ChipVariant
import org.openstrap.app.ui.glow.GlowSwitch
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloChip
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.HaloSheet
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.NoteVariant
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.SwitchRow
import org.openstrap.app.ui.theme.Space
import org.openstrap.protocol.services.Alarm

/** Halo's own settings, opened from the Strap page: the smart alarm, the time buzz and workouts. */
@Composable
internal fun HaloScreen(
    vm: HaloViewModel,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlanner: () -> Unit = {},
    onCoach: () -> Unit = {},
    onBlood: () -> Unit = {},
    onLifts: () -> Unit = {},
    onCurves: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val alarm by vm.smartAlarm.collectAsStateWithLifecycle()
    val buzz by vm.timeBuzz.collectAsStateWithLifecycle()
    val threshold by vm.threshold.collectAsStateWithLifecycle()
    val gym by vm.gymPlace.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val move by vm.moveReminder.collectAsStateWithLifecycle()
    val findPhone by vm.findPhone.collectAsStateWithLifecycle()
    val gesture by vm.gesture.collectAsStateWithLifecycle()
    val health by vm.health.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<HaloSheetKind?>(null) }
    val context = LocalContext.current
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.setGymHere()
    }
    val openAppSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
    sheet?.let { kind ->
        HaloSheets(kind, alarm, buzz, threshold, vm::setSmartAlarm, vm::setTimeBuzz, vm::setThreshold) { sheet = null }
    }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_title), onBack) }
        error?.let { item { HaloBanner(BannerKind.Warn, stringResource(it)) } }
        item {
            PageGroup {
                NavRow(
                    stringResource(R.string.halo_med_title), stringResource(R.string.halo_med_row_note),
                    onClick = onPlanner, divider = false,
                )
                NavRow(stringResource(R.string.halo_coach_title), stringResource(R.string.halo_coach_row_note), onClick = onCoach)
                NavRow(stringResource(R.string.halo_blood_title), stringResource(R.string.halo_blood_row_note), onClick = onBlood)
                NavRow(stringResource(R.string.halo_lifts_title), stringResource(R.string.halo_lifts_row_note), onClick = onLifts)
                NavRow(stringResource(R.string.halo_curves_title), stringResource(R.string.halo_curves_row_note), onClick = onCurves)
            }
        }
        item { HealthGroup(health, vm::markHealth) }
        item { SmartAlarmGroup(alarm, vm::setSmartAlarm) { sheet = it } }
        item { TimeBuzzGroup(buzz, vm::setTimeBuzz, vm::testBuzz) { sheet = it } }
        item {
            TrainingGroup(
                threshold, gymSet = gym != null, backgroundLocation = vm.hasBackgroundLocation,
                onThreshold = { sheet = HaloSheetKind.Threshold },
                onSetGym = { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) },
                onClearGym = vm::clearGym, onAllowAlways = openAppSettings,
            )
        }
        item { ExtrasGroup(move, findPhone, gesture, vm::setMoveReminder, vm::setFindPhone, vm::gestureTest) }
    }
}

@Composable
private fun SmartAlarmGroup(alarm: SmartAlarmConfig, onChange: (SmartAlarmConfig) -> Unit, onSheet: (HaloSheetKind) -> Unit) {
    val clock = alarm.mode == SmartAlarmConfig.Mode.Clock
    PageGroup(heading = stringResource(R.string.halo_alarm_group), footnote = stringResource(R.string.halo_alarm_footnote)) {
        SwitchRow(
            stringResource(R.string.halo_alarm_group), stringResource(R.string.halo_alarm_on_note), alarm.enabled,
            { onChange(alarm.copy(enabled = it)) }, divider = false,
        )
        NavRow(
            stringResource(R.string.halo_alarm_mode),
            stringResource(if (clock) R.string.halo_mode_clock else R.string.halo_mode_length),
            onClick = {
                onChange(alarm.copy(mode = if (clock) SmartAlarmConfig.Mode.SleepLength else SmartAlarmConfig.Mode.Clock))
            },
        )
        if (clock) {
            NavRow(
                stringResource(R.string.halo_alarm_time), clockText(alarm.hour, alarm.minute),
                onClick = { onSheet(HaloSheetKind.WakeTime) },
            )
        } else {
            NavRow(
                stringResource(R.string.halo_alarm_length), lengthText(alarm.sleepMinutes),
                onClick = { onSheet(HaloSheetKind.SleepLength) },
            )
        }
        NavRow(stringResource(R.string.halo_alarm_days), daysLabel(alarm.days), onClick = { onSheet(HaloSheetKind.Days) })
        NavRow(stringResource(R.string.halo_alarm_window), minutesText(alarm.windowMinutes), onClick = { onSheet(HaloSheetKind.Window) })
        if (!clock) {
            ItemRow(
                stringResource(R.string.halo_alarm_latest), clockText(alarm.latestHour, alarm.latestMinute),
                onClick = { onSheet(HaloSheetKind.Latest) },
                trailing = { GlowSwitch(alarm.latestOn, { onChange(alarm.copy(latestOn = it)) }) },
            )
        }
    }
}

@Composable
private fun TimeBuzzGroup(buzz: TimeBuzzConfig, onChange: (TimeBuzzConfig) -> Unit, onTest: () -> Unit, onSheet: (HaloSheetKind) -> Unit) {
    PageGroup(heading = stringResource(R.string.halo_time_group)) {
        SwitchRow(
            stringResource(R.string.halo_time_on), stringResource(R.string.halo_time_on_note), buzz.enabled,
            { onChange(buzz.copy(enabled = it)) }, divider = false,
        )
        NavRow(stringResource(R.string.halo_time_from), clockText(buzz.fromHour, 0), onClick = { onSheet(HaloSheetKind.From) })
        NavRow(stringResource(R.string.halo_time_to), clockText(buzz.toHour, 0), onClick = { onSheet(HaloSheetKind.To) })
        NavRow(
            stringResource(R.string.halo_time_every), minutesText(buzz.everyMinutes),
            onClick = {
                val next = (EVERY_CHOICES.indexOf(buzz.everyMinutes) + 1) % EVERY_CHOICES.size
                onChange(buzz.copy(everyMinutes = EVERY_CHOICES[next]))
            },
        )
        ActionRow(stringResource(R.string.halo_time_test), onTest)
    }
}

// The page's rows, one parameter each.
@Suppress("LongParameterList")
@Composable
private fun TrainingGroup(
    threshold: Int?,
    gymSet: Boolean,
    backgroundLocation: Boolean,
    onThreshold: () -> Unit,
    onSetGym: () -> Unit,
    onClearGym: () -> Unit,
    onAllowAlways: () -> Unit,
) {
    PageGroup(heading = stringResource(R.string.halo_training_group), footnote = stringResource(R.string.halo_training_note)) {
        NavRow(stringResource(R.string.halo_threshold), thresholdText(threshold ?: AUTO), onClick = onThreshold, divider = false)
        if (gymSet) {
            NavRow(stringResource(R.string.halo_gym_row), stringResource(R.string.halo_gym_saved))
            ActionRow(stringResource(R.string.halo_gym_set), onSetGym)
            ActionRow(stringResource(R.string.halo_gym_clear), onClearGym, destructive = true)
        } else {
            ActionRow(stringResource(R.string.halo_gym_set), onSetGym)
        }
        if (gymSet && !backgroundLocation) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.S8)) {
                HaloNote(stringResource(R.string.halo_gym_background), variant = NoteVariant.Footnote)
                ActionRow(stringResource(R.string.halo_gym_allow), onAllowAlways)
            }
        }
    }
}

// Every sheet reads and writes the same two settings, so they come in whole.
@Suppress("LongParameterList")
@Composable
internal fun HaloSheets(
    kind: HaloSheetKind,
    alarm: SmartAlarmConfig,
    buzz: TimeBuzzConfig,
    threshold: Int?,
    onAlarm: (SmartAlarmConfig) -> Unit,
    onBuzz: (TimeBuzzConfig) -> Unit,
    onThreshold: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val done: (() -> Unit) -> Unit = { it(); onDismiss() }
    when (kind) {
        HaloSheetKind.WakeTime -> TimeSheet(R.string.halo_alarm_time, alarm.hour * MINUTES_AN_HOUR + alarm.minute, onDismiss) { m ->
            done { onAlarm(alarm.copy(hour = m / MINUTES_AN_HOUR, minute = m % MINUTES_AN_HOUR)) }
        }
        HaloSheetKind.Latest -> TimeSheet(
            R.string.halo_alarm_latest, alarm.latestHour * MINUTES_AN_HOUR + alarm.latestMinute, onDismiss,
        ) { m ->
            done { onAlarm(alarm.copy(latestHour = m / MINUTES_AN_HOUR, latestMinute = m % MINUTES_AN_HOUR, latestOn = true)) }
        }
        HaloSheetKind.SleepLength -> NumberSheet(R.string.halo_alarm_length, Choices.Sleep, alarm.sleepMinutes, ::lengthText, onDismiss) {
            done { onAlarm(alarm.copy(sleepMinutes = it)) }
        }
        HaloSheetKind.Window -> NumberSheet(R.string.halo_alarm_window, Choices.Window, alarm.windowMinutes, ::minutesText, onDismiss) {
            done { onAlarm(alarm.copy(windowMinutes = it)) }
        }
        HaloSheetKind.Days -> DaysSheet(alarm.days, onDismiss) { done { onAlarm(alarm.copy(days = it)) } }
        HaloSheetKind.From -> NumberSheet(R.string.halo_time_from, Choices.Hour, buzz.fromHour, { clockText(it, 0) }, onDismiss) {
            done { onBuzz(buzz.copy(fromHour = it, toHour = maxOf(it, buzz.toHour))) }
        }
        HaloSheetKind.To -> NumberSheet(R.string.halo_time_to, Choices.Hour, buzz.toHour, { clockText(it, 0) }, onDismiss) {
            done { onBuzz(buzz.copy(toHour = it, fromHour = minOf(it, buzz.fromHour))) }
        }
        HaloSheetKind.Threshold -> NumberSheet(R.string.halo_threshold, Choices.Threshold, threshold ?: AUTO, ::thresholdText, onDismiss) {
            done { onThreshold(it.takeIf { v -> v != AUTO }) }
        }
    }
}

@Composable
private fun TimeSheet(title: Int, initial: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var minutes by remember { mutableIntStateOf(initial) }
    HaloSheet(onDismiss, stringResource(title)) {
        TimeWheels(minutes, { minutes = it })
        SaveButtons(onDismiss) { onSave(minutes) }
    }
}

@Composable
private fun NumberSheet(
    title: Int,
    choices: Choices,
    initial: Int,
    label: (Int) -> String,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var value by remember { mutableIntStateOf(initial) }
    HaloSheet(onDismiss, stringResource(title)) {
        Wheel(choices.values, value, { value = it }, label)
        SaveButtons(onDismiss) { onSave(value) }
    }
}

@Composable
private fun DaysSheet(initial: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var days by remember { mutableIntStateOf(initial) }
    HaloSheet(onDismiss, stringResource(R.string.halo_alarm_days)) {
        HaloNote(daysLabel(days))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S8)) {
            DAY_LETTERS.forEachIndexed { i, d ->
                val bit = 1 shl i
                HaloChip(
                    stringResource(d), { days = days xor bit }, Modifier.weight(1f), ChipVariant.Choice, ChipSize.Main,
                    selected = days and bit != 0, description = stringResource(DAY_NAMES[i]),
                )
            }
        }
        // No day picked means every day, as the smart alarm has no "once".
        SaveButtons(onDismiss) { onSave(if (days == 0) Alarm.EVERY_DAY else days) }
    }
}

@Composable
private fun SaveButtons(onDismiss: () -> Unit, onSave: () -> Unit) =
    ButtonPair(stringResource(R.string.you_action_cancel), onDismiss, stringResource(R.string.you_action_save), onSave)

private val EVERY_CHOICES = listOf(30, 60, 120)

/** A wheel's values, as an enum so the sheet's parameter is stable. */
private enum class Choices(val values: List<Int>) { Sleep(SLEEP), Window(WINDOW), Hour(HOUR), Threshold(THRESHOLD) }

private val SLEEP = (360..600 step 15).toList()
private val WINDOW = (30..60 step 5).toList()
private val HOUR = (0..23).toList()

// 0 is "automatic", then 80 to 180 bpm.
private val THRESHOLD = listOf(AUTO) + (80..180 step 5)
