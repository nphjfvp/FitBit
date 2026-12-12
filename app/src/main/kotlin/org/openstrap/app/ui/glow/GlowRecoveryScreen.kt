package org.openstrap.app.ui.glow

import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.foundation.layout.Arrangement
import org.openstrap.app.ui.theme.Space
import org.openstrap.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import kotlin.math.roundToInt
import org.openstrap.app.presentation.StressLevel
import org.openstrap.app.presentation.Units
import org.openstrap.app.ui.components.cardNumber
import org.openstrap.app.ui.dashboard.SleepCopy
import org.openstrap.app.ui.dashboard.NewsTag
import org.openstrap.app.ui.dashboard.OffStatus
import org.openstrap.app.ui.dashboard.OffWords
import org.openstrap.app.ui.dashboard.bodyOffStatus
import org.openstrap.app.ui.dashboard.bodyTag
import org.openstrap.app.ui.dashboard.offTag
import org.openstrap.app.ui.dashboard.LatestReading
import org.openstrap.app.ui.glow.pictures.PictureSize
import org.openstrap.app.ui.glow.pictures.RangeFill
import org.openstrap.app.ui.glow.pictures.SplitBar
import org.openstrap.app.ui.glow.pictures.TempDial
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstrap.app.presentation.chargeShown
import org.openstrap.app.data.Healthspan
import org.openstrap.app.data.History
import org.openstrap.app.data.Recovery
import org.openstrap.app.data.RecoveryResult
import org.openstrap.app.presentation.AFTER_FIRST_NIGHT
import org.openstrap.app.ui.dashboard.FIRST_SCORE
import org.openstrap.app.ui.dashboard.PARTIAL_DAY
import org.openstrap.app.ui.dashboard.Wear
import org.openstrap.app.ui.dashboard.DayUiState
import org.openstrap.app.ui.dashboard.InfoCopy
import org.openstrap.app.ui.dashboard.Score
import org.openstrap.app.presentation.DetailCopy
import org.openstrap.app.presentation.Metric
import org.openstrap.app.ui.dashboard.FAILED_SHORT
import org.openstrap.app.ui.dashboard.RECOVERY_FAILED
import org.openstrap.app.ui.dashboard.RecoveryFailure
import org.openstrap.app.ui.dashboard.TRY_AGAIN
import org.openstrap.app.ui.dashboard.RecoveryCard
import org.openstrap.app.ui.dashboard.RecoveryFacts
import org.openstrap.app.presentation.TabCopy
import org.openstrap.app.presentation.TodayCopy
import org.openstrap.app.ui.dashboard.recoveryCards
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.draw.LightAngle
import org.openstrap.app.ui.glow.draw.heroStyle
import org.openstrap.app.ui.glow.pictures.EnergyRuler
import org.openstrap.app.ui.glow.draw.DotSize

/*
 * The Recovery tab (spec 5.1): "can I push today, and why". The score glows with the last 7 days beside it, what
 * drove it as contributor bars, then Charge as a Tall battery with Recharged and Drained as Smalls, skin temperature
 * with its dial, the body signals and Habit Age ([recoveryCards]). How the score is
 * worked out, the strap's own score and why it might be off are in the Recovery info sheet, behind the hero's (i).
 * The hero, the contributors and the Charge battery open their details on this tab's stack.
 */

// A whole tab, filling the pane like the other tab screens: nothing outside places it.
@Suppress("ModifierMissing", "ComposeModifierMissing")
@Composable
fun GlowRecoveryScreen(
    state: DayUiState,
    recovery: RecoveryResult?,
    /** The tab's header, or a back header when the screen is opened from a card on another tab. */
    header: @Composable () -> Unit,
    contentPadding: PaddingValues,
    onOpenMetric: (Metric) -> Unit,
    /** Opens Recovery's or Charge's detail. */
    onOpenScore: (Score) -> Unit = {},
    /** The strap's own Recovery for the day, for the info sheet. */
    strapScore: Int? = null,
    /** The weekly Habit Age estimate, or why it's withheld; null leaves the card out. */
    healthspan: Healthspan.Outcome? = null,
    onOpenHealthspan: () -> Unit = {},
    /** Opens the profile, for Habit Age's reminder to add a birth year or sex. */
    onOpenProfile: () -> Unit = {},
    /** Scroll to the Charge card once (the All metrics Charge row); [onChargeShown] when it's there. */
    showCharge: Boolean = false,
    onChargeShown: () -> Unit = {},
    /** The day's Recovery failed to work out; null when it didn't. */
    recoveryFailure: RecoveryFailure? = null,
    /** Works Recovery out again after a failure. */
    onRetryRecovery: () -> Unit = {},
    /** How much of the day the strap was worn, for the Partial day tag on Charge ([org.openstrap.app.ui.dashboard.wear]). */
    wear: Wear? = null,
    /** The day's score is the first real one, marked once (E4). */
    firstScore: Boolean = false,
    /** Daily history, for resting heart rate's normal in What drove it; null leaves the reading without one. */
    history: org.openstrap.app.ui.dashboard.DailyHistory? = null,
) {
    val list = rememberLazyListState()
    val signals = rememberSignals(state)
    val r = recovery
    val failure = recoveryFailure?.takeIf { r == null }
    val learning = r?.readiness?.calibrating == true
    val firstNights = r != null && !r.charge.anchored
    val waiting = if (firstNights) AFTER_FIRST_NIGHT else NO_READING
    val slots = recoveryCards(RecoveryFacts(habitAge = healthspan != null, learning = learning, hasRecovery = r != null))
    var info by rememberSaveable { mutableStateOf(false) }
    var partialInfo by rememberSaveable { mutableStateOf(false) }
    // Built once, so the cards given it can skip (audit K11).
    val partialTag = remember { TitleTag(PARTIAL_DAY) { partialInfo = true } }
    val partial = partialTag.takeIf { wear?.partial == true }
    val isToday = state.date == java.time.LocalDate.now()
    CompositionLocalProvider(LocalGlowPaused provides { list.isScrollInProgress }) {
        GlowScreenList(contentPadding, list, focus = showCharge, onFocused = onChargeShown) {
            add(Pane.Full, GlowBlocks.HEADER) { header() }
            tabCards(slots, focus = RecoveryCard.Charge) { card, m ->
                when (card) {
                    RecoveryCard.Hero ->
                        if (failure != null) RecoveryFailedHero(
                            failure, recoveryHeroStyle(MetricColors.readiness), { onOpenScore(Score.Recovery) }, onRetryRecovery,
                            Modifier.fillMaxWidth().gridSize(CardSize.Wide), gap = Space.S24,
                        )
                        else RecoveryHero(
                            r, onOpen = { onOpenScore(Score.Recovery) }, onInfo = { info = true }, firstNights = firstNights,
                            noSleep = isToday && state.loaded && state.asleepSeconds == null, deleted = state.deletedSleep != null, firstScore = firstScore,
                            shown = TodayCopy.recoveryShown(r?.readiness, strapScore, waiting),
                        )
                    RecoveryCard.Drivers -> DriversList(
                        r?.readiness, rememberDriverFigures(state, history), onAll = { onOpenScore(Score.Recovery) },
                    )
                    // Charge is worked out with Recovery, so a failure there says so here too, not "after your first night".
                    RecoveryCard.Charge -> ChargeTall(
                        r?.charge, m, failed = failure != null, tag = partial, onOpen = { onOpenScore(Score.Energy) },
                    )
                    RecoveryCard.Recharged -> ChargeSmall(r?.charge, recharged = true, m, failed = failure != null)
                    RecoveryCard.Drained -> ChargeSmall(r?.charge, recharged = false, m, failed = failure != null)
                    RecoveryCard.SkinTemp -> SkinTempCard(
                        signals.skin, signals.skinNormal, signals.skinLearning, waiting, onOpen = { onOpenMetric(Metric.SkinTemperature) }, modifier = m,
                    )
                    RecoveryCard.BodySignals -> SignalsList(signals.rows, waiting, onOpenMetric)
                    RecoveryCard.HabitAge -> HabitAgeEdgeCard(healthspan, onOpenHealthspan, onOpenProfile)
                }
            }
        }
    }
    if (info) {
        val score = r?.readiness?.score
        InfoSheet(
            InfoCopy.of(Score.Recovery), MetricColors.readiness, score?.let(InfoCopy::recoveryBar),
            score?.let { InfoCopy.HERE }, onDismiss = { info = false }, notes = InfoCopy.recoveryNotes(r?.readiness, strapScore),
        )
    }
    if (partialInfo && wear != null) PartialDaySheet(wear, isToday, onDismiss = { partialInfo = false })
}

/* ----------------------------------------------- Hero ----------------------------------------------- */

/**
 * The Recovery hero is develop's hero lit from the moment's side, the core opposite it, no bevel band (Halo Recovery
 * board: lit from [LocalHeroLightAngle], 225 on waking). Below when there is no moment.
 */
@Composable
@ReadOnlyComposable
private fun recoveryHeroStyle(color: Color) = heroStyle(color, LocalHeroLightAngle.current ?: LightAngle.Below)

/**
 * The score: what it means for the day and what held it back, then the number and its word. Compared with yesterday
 * in the title, and the calibration caveat under the sentence while it learns. As high as its content. Before the
 * first night, or with no sleep last night, the sentence says so; the first real score is tagged once (E4). While
 * OpenStrap's own score is withheld the strap's stands in, labelled as its estimate, as on Today ([shown]).
 */
@Composable
private fun RecoveryHero(
    r: RecoveryResult?, onOpen: () -> Unit, onInfo: () -> Unit, firstNights: Boolean = false, noSleep: Boolean = false, deleted: Boolean = false, firstScore: Boolean = false,
    shown: TodayCopy.RecoveryShown? = null,
) {
    val ready = r?.readiness
    val score = ready?.score
    val yesterday = r?.readinessTrend?.dropLast(1)?.lastOrNull()?.second
    val alert = ready?.strainAlert == true
    HaloCard(
        Modifier.fillMaxWidth().gridSize(CardSize.Wide), tone = CardTone.lit(recoveryHeroStyle(MetricColors.readiness)),
        onClick = onOpen,
    ) {
        Column {
            HaloTitle(
                stringResource(R.string.glow_recovery_title), note = score?.let { TabCopy.vsYesterday(it, yesterday) },
                tag = if (firstScore && score != null) TitleTag(FIRST_SCORE) else null,
                trailing = { InfoButton(stringResource(R.string.glow_recovery_about), onInfo) },
            )
            HeroSentence(
                when {
                    firstNights -> TodayCopy.RECOVERY_FIRST_NIGHT
                    ready == null -> TabCopy.RECOVERY_WAITING
                    score != null -> TabCopy.recovery(score, alert, ready.contributors)
                    noSleep -> if (deleted) TabCopy.DELETED_SLEEP_SCORE else TabCopy.NO_SLEEP_SCORE
                    ready.phase == Recovery.Phase.Withheld -> TodayCopy.noScoreLine(TodayCopy.NoScore.Learning(ready.baselineNights, Recovery.SCORED_NIGHTS))
                    ready.withheld -> TodayCopy.noScoreLine(TodayCopy.NoScore.NoHeartData)
                    else -> stringResource(R.string.glow_recovery_scored_each_morning)
                },
            )
            // The strap's estimate stands in for a withheld score, under its own word.
            val figure = score ?: shown?.value?.takeIf { shown.estimate }
            if (figure != null) {
                // Before the first score the sentence already says how many nights are in, so the caveat waits for a score.
                if (score != null) ready.let { TabCopy.learning(it.phase, it.baselineNights) }?.let {
                    HaloNote(it, variant = NoteVariant.Caveat, dot = MetricColors.readiness)
                }
                Spacer(Modifier.height(Space.S24))
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                    HeroFigure(figure.toString(), if (score != null) TodayCopy.recoveryWord(score, alert) else shown?.word.orEmpty(), big = true)
                    // Trend dots (chart kit): the last 7 days beside the score, today the only full dot. TODO(step 6): your
                    // normal as their band ([TrendDots] draws one) needs a normal of the score, and the app keeps 7 days of it.
                    val week = r?.readinessTrend.orEmpty().map { it.second }
                    if (score != null && week.count { it != null } >= 2) {
                        Spacer(Modifier.width(Space.S16))
                        Column(Modifier.weight(1f)) {
                            TrendDots(week)
                            Text(TabCopy.LAST_7_DAYS, color = Ink.Secondary, style = GlowType.secondary)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Today's score failed to work out (spec 4.3, E5): yesterday's stays, dimmed, with the line and Try again, so the
 * hero never waits forever. The Recovery tab and Today both show it, each in its own hero [style] and [gap].
 */
@Composable
internal fun RecoveryFailedHero(
    failure: RecoveryFailure,
    style: GlowStyle,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
    gap: Dp,
) {
    HaloCard(modifier, tone = CardTone.lit(style), onClick = onOpen) {
        Column {
            HaloTitle(stringResource(R.string.glow_recovery_title))
            HeroSentence(RECOVERY_FAILED)
            failure.yesterday?.let { y ->
                Spacer(Modifier.height(gap))
                HeroFigure(
                    y.toString(), stringResource(R.string.glow_recovery_yesterday), big = true, modifier = Modifier.alpha(FAILED_ALPHA),
                )
            }
            Spacer(Modifier.height(gap))
            HaloButton(TRY_AGAIN, onRetry, variant = HaloButtonVariant.Primary, size = HaloButtonSize.Card)
        }
    }
}

/**
 * What drove the score: the three that weigh most, each as a contributor bar with its word, the off tag in the word's
 * place when it's off usual (spec 5.1). Bars and words stay white: colour never says how it's going (spec 2.2).
 */
@Composable
private fun DriversList(ready: Recovery.Readiness?, resting: DetailCopy.DriverFigures?, onAll: () -> Unit) {
    val all = ready?.contributors.orEmpty()
    val top = TabCopy.topDrivers(all)
    // "All" and each row open the Recovery detail, which has every contributor.
    ListPanel(
        title = stringResource(R.string.glow_recovery_what_drove),
        note = if (all.size > top.size) stringResource(R.string.glow_recovery_drivers_all, all.size) else null,
        onNote = onAll.takeIf { all.isNotEmpty() },
    ) {
        if (top.isEmpty()) MetricRow(
            stringResource(R.string.glow_recovery_waiting_night), MetricColors.readiness, null,
            stringResource(R.string.glow_recovery_drivers_waiting), dash = false, divider = false,
        )
        top.forEachIndexed { i, c ->
            // The bar and the word stay grey: colour never says how it's going (spec 2.2); off usual the tag takes the word's place.
            ContributorRow(
                TabCopy.factorName(c.factor), Color.White, TabCopy.contributorWord(c.score), DetailCopy.driverPlace(c, resting),
                divider = i > 0, detail = DetailCopy.driverReading(c, resting), onClick = onAll,
                tag = offTag(OffWords.Usual, contributorOffStatus(c.score)),
            )
        }
    }
}

/**
 * The day's resting heart rate and time asleep as Today shows them ([DetailCopy.DriverFigures]), for Recovery's
 * drivers.
 */
@Composable
internal fun rememberDriverFigures(state: DayUiState, history: org.openstrap.app.ui.dashboard.DailyHistory?): DetailCopy.DriverFigures {
    val normal = rememberNormal(Metric.RestingHr, state.date, history)
    return DetailCopy.DriverFigures(state.restingHeartRate, normal?.mean, state.asleepSeconds)
}

/** A contributor against usual: Above from Ready for more, Below under Ready, by the score's own bands. */
internal fun contributorOffStatus(score: Int): OffStatus = when {
    !TabCopy.contributorOff(score) -> OffStatus.Usual
    score >= org.openstrap.app.presentation.RecoveryBands.READY_FOR_MORE_FROM -> OffStatus.Above
    else -> OffStatus.Below
}

/* ---------------------------------------------- Charge ---------------------------------------------- */

/**
 * Charge as a Tall battery (spec 2.3): the light rises to its level from below, with the number now and Charge at
 * waking at the foot, nothing else in the light.
 */
@Composable
private fun ChargeTall(
    c: Recovery.ChargeDay?, modifier: Modifier, failed: Boolean = false, tag: TitleTag? = null, onOpen: () -> Unit,
) {
    // Before the first night the number would only be the simulation's starting guess: a dash until then.
    val now = c?.takeIf { it.anchored }?.latest?.let(::chargeShown)
    val atWake = c?.atWake?.toInt()
    HaloCard(
        modifier,
        tone = CardTone.lit(GlowStyle.Ember.copy(lightLevel = (now ?: 0) / 100f, second = true, edge = false)),
        onClick = onOpen,
    ) {
        Column(Modifier.fillMaxHeight()) {
            HaloTitle(stringResource(R.string.glow_recovery_energy), tag = tag)
            Spacer(Modifier.weight(1f))
            HeroFigure(
                now?.toString(),
                when {
                    failed -> FAILED_SHORT
                    c == null || !c.anchored -> AFTER_FIRST_NIGHT
                    atWake == null -> stringResource(R.string.glow_recovery_now)
                    c.strapOffOvernight -> stringResource(R.string.glow_recovery_charge_at_start, atWake)
                    else -> stringResource(R.string.glow_recovery_charge_at_waking, atWake)
                },
                big = true, dot = DotSize.Second, labelLines = 2,
            )
            // The level ruler under the figure, a white tick at now (board HaloRecovery, Energy card).
            if (now != null) EnergyRuler(
                now.toFloat(), Ink.Strong, Modifier.padding(top = Space.S8).fillMaxWidth().height(14.dp),
                dots = 16,
            )
        }
    }
}

/**
 * Recharged or Drained beside the Charge battery (spec 5.1), plain: unlit, no tag, no caret, opening nothing, since no
 * Energy history is kept. Recharged draws its night as a fill from Energy at bedtime to Energy at waking, "Overnight,
 * 34 to 72". Drained draws a split bar of what took it: exercise, stress and the rest of living.
 */
@Composable
private fun ChargeSmall(c: Recovery.ChargeDay?, recharged: Boolean, modifier: Modifier = Modifier, failed: Boolean = false) {
    val ready = c != null && c.anchored && c.latest != null
    val value = c?.takeIf { ready }?.let {
        if (recharged) TabCopy.chargeAmount(it.recharged, +1)
        else TabCopy.chargeAmount(it.drainedExercise + it.drainedStress + it.drainedLiving, -1)
    }
    // Recharged's night: from bedtime, or where the card's own figure says it started, to waking.
    // Ends at the waking figure the Energy card beside it shows, which cuts the decimals: 95.6 is "95" on both.
    val night = c?.takeIf { ready && recharged }?.atWake?.let { wake ->
        (c.atBedtime ?: (wake - c.recharged)).coerceIn(0f, 100f) to wake.toInt().toFloat()
    }
    val parts = c?.takeIf { ready && !recharged }?.let { listOf(it.drainedExercise, it.drainedStress, it.drainedLiving) }
    val status = when {
        failed -> FAILED_SHORT
        !ready -> AFTER_FIRST_NIGHT
        night != null -> stringResource(R.string.glow_recovery_overnight, night.first.roundToInt(), night.second.roundToInt())
        recharged -> TabCopy.RECHARGED
        else -> TabCopy.drainedMostly(c.drainedExercise, c.drainedStress, c.drainedLiving)
    }
    val title = stringResource(if (recharged) R.string.glow_recovery_recharged else R.string.glow_recovery_drained)
    HaloCard(modifier, verticalArrangement = Arrangement.Top) {
        HaloTitle(title)
        // Tighter than a Small's 12 and 8: stacked beside the Tall it is 160 high, and its picture needs the room. At a
        // large font size the words need it more (the status says two lines), so the picture gives way and keeps a gap.
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > PICTURE_MAX_FONT_SCALE
        Spacer(Modifier.height(Space.S4))
        val picture = Modifier.fillMaxWidth().weight(1f)
        when {
            large -> Spacer(picture)
            night != null -> RangeFill(night.first, night.second, ChargeLight, PictureSize.Small, picture, deep = ChargeDeep)
            parts != null && parts.any { it > 0f } -> SplitBar(parts, ChargeLight, PictureSize.Small, picture, deep = ChargeDeep)
            else -> Spacer(picture)
        }
        // A plain number, not dots: it breaks down the battery beside it.
        if (value != null) Text(value, Modifier.cardNumber(value), color = Color.White, style = GlowType.smallValue, maxLines = 1)
        else WaitingDash(Modifier.padding(vertical = Space.S8), onTile = true)
        CardStatus(status, 0.dp, 2)
    }
}

/** Above this font scale Recharged and Drained drop their picture so the status keeps two lines. */
private const val PICTURE_MAX_FONT_SCALE = 1.15f

/** Recharged's and Drained's bar colours: Energy's orange and a deeper step of it (board HaloRecovery). */
private val ChargeLight = MetricColors.charge
private val ChargeDeep = MetricColors.chargeDrained

/* ------------------------------------------ Skin temperature ------------------------------------------ */

/** The share of a Wide's width the dial's box takes at the right, after the number, so the dial sits in a square-ish box. */
private const val DIAL_SHARE = 0.44f

/**
 * Skin temperature as a short Wide (spec 5.1): last night's average in dots with °C and its off tag at the left, the
 * dial at the right centred on your normal, its marker at tonight's change, said under the number. Off your normal the rim lights at the
 * dial's top when above, its foot when below. Before there's a normal the line says how far along it is. Opens the skin
 * temperature detail.
 */
@Composable
private fun SkinTempCard(
    today: Float?,
    normal: History.Normal?,
    learning: String?,
    waiting: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val deviation = if (today != null && normal != null) today - normal.mean else null
    val band = normal?.let { (it.low - it.mean)..(it.high - it.mean) }
    val status = bodyOffStatus(today, normal)
    val tag = offTag(OffWords.Normal, status)
    HaloCard(modifier, onClick = onOpen, verticalArrangement = Arrangement.Top) {
        // The title row across the whole card, its chevron circle at the far right (board HaloRecovery).
        HaloTitle(stringResource(R.string.glow_recovery_skin_temperature))
        Spacer(Modifier.height(Space.S12))
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // Last night's average, as the Sleep tab shows it; the change from your normal is read in the dial.
                CardNumber(today?.let { Metric.SkinTemperature.format(it, Units.DOT_LOCALE) }, Metric.SkinTemperature.unit, tag)
                // Under the number: the change from your normal, or why there's none yet (board HaloRecovery).
                val line = when {
                    today == null -> waiting
                    normal == null || deviation == null -> learning ?: TodayCopy.normalWord(null)
                    else -> stringResource(R.string.glow_recovery_temp_change, DetailCopy.changeWithUnit(Metric.SkinTemperature, deviation))
                }
                if (line != null) CardStatus(line, Space.S8, 2)
            }
            TempDial(
                deviation, band, MetricColors.temperature, PictureSize.Wide, Modifier.fillMaxWidth(DIAL_SHARE).height(84.dp),
            )
        }
    }
}

/* ------------------------------------------- Body signals ------------------------------------------- */

/** A body signal row: today's value as shown, how it compares with your normal, and its off tag when off. */
private class BodySignal(
    val metric: Metric,
    val label: String,
    val accent: Color,
    val value: String?,
    val direction: Int?,
    val tag: NewsTag?,
    /** What the row says while its normal is forming, "Learning, 5 of 7 nights"; null for the plain word. */
    val learning: String? = null,
    /** What the row says instead of a word against your normal: the night average, or when the day's latest reading was taken. */
    val line: String? = null,
)

/** The Recovery tab's body signals: the rows of the list and skin temperature for its own card. */
private class Signals(val rows: List<BodySignal>, val skin: Float?, val skinNormal: History.Normal?, val skinLearning: String?)

/**
 * The body signals once per day state (audit K8), each night signal against its normal. Breathing rate,
 * blood oxygen and stress make the list (spec 5.1): HRV and resting heart rate are in What drove it already.
 */
@Composable
private fun rememberSignals(state: DayUiState): Signals {
    val breathName = stringResource(R.string.glow_recovery_breathing_rate)
    val spo2Name = stringResource(R.string.glow_recovery_blood_oxygen)
    val stressName = stringResource(R.string.glow_recovery_stress)
    val nightAverage = stringResource(R.string.glow_today_spo2_night_average)
    return remember(state) {
        fun body(
            metric: Metric, name: String, accent: Color, today: Float?, normal: History.Normal?, line: String? = null,
        ): BodySignal {
            val direction = History.status(today, normal)
            return BodySignal(
                metric, name, accent, today?.let { metric.formatWithUnit(it) }, direction, bodyTag(metric, direction),
                SleepCopy.learning(state, metric), line,
            )
        }
        // The row's number is the latest reading; its word is that reading's level, and only a High one is tagged.
        val stressLatest = LatestReading.stress(state)
        val stressTag = stressLatest?.let { LatestReading.stressTag(StressLevel.of(it.y)) }
        val now = java.time.Instant.now().epochSecond
        Signals(
            listOf(
                // Night signals: last night's against the nights before, as the Sleep tab and their details read them.
                body(
                    Metric.Breathing, breathName, MetricColors.sleepLight, SleepCopy.nightValue(state, Metric.Breathing),
                    SleepCopy.nightNormal(state, Metric.Breathing),
                ),
                body(
                    Metric.Spo2, spo2Name, MetricColors.spo2, SleepCopy.nightValue(state, Metric.Spo2),
                    SleepCopy.nightNormal(state, Metric.Spo2), line = nightAverage,
                ),
                BodySignal(
                    Metric.Stress, stressName, MetricColors.stress, stressLatest?.let { Metric.Stress.format(it.y) },
                    null, stressTag,
                    line = stressLatest?.let { LatestReading.stressLine(it.x, it.y, now, tagged = stressTag != null, time = ::clock) },
                ),
            ),
            // Tonight's against the nights before (spec 2.7, Dial): the day's mean counts hours off the wrist, which
            // read several degrees low, so a day with no sleep has no reading here.
            skin = SleepCopy.nightValue(state, Metric.SkinTemperature),
            skinNormal = SleepCopy.nightNormal(state, Metric.SkinTemperature),
            skinLearning = SleepCopy.learning(state, Metric.SkinTemperature),
        )
    }
}

/** Body signals, each opening its metric, its off tag after its line. [waiting] is what a row with no reading says. */
@Composable
private fun SignalsList(signals: List<BodySignal>, waiting: String, onOpen: (Metric) -> Unit) {
    ListPanel(title = stringResource(R.string.glow_recovery_body_signals)) {
        signals.forEachIndexed { i, s ->
            MetricRow(
                s.label, s.accent, s.value,
                // The tag already says which way it is off, so the word against your normal gives way to it.
                when {
                    s.value == null -> waiting
                    s.line != null -> s.line
                    s.learning != null -> s.learning
                    s.tag != null -> null
                    else -> TodayCopy.normalWord(s.direction)
                },
                tag = s.tag, onClick = { onOpen(s.metric) }, divider = i > 0, icon = s.metric.rowIcon(),
            )
        }
    }
}
