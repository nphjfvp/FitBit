package org.openstrap.app.widget

import kotlin.math.hypot
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalGlanceId
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.openstrap.app.MainActivity
import org.openstrap.app.data.WidgetKind
import org.openstrap.app.ui.glow.draw.drawIcon
import org.openstrap.app.ui.theme.AppIcons
import org.openstrap.app.ui.theme.Ink
import org.openstrap.app.ui.theme.MetricColors
import org.openstrap.app.ui.theme.ControlSurface
import org.openstrap.app.ui.glow.draw.momentMood
import org.openstrap.app.ui.glow.draw.cardSquirclePath
import org.openstrap.app.ui.theme.Greys
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.openstrap.app.ui.glow.draw.GlowMood
import org.openstrap.app.ui.glow.draw.GlowStyle
import org.openstrap.app.ui.glow.draw.drawGlow
import org.openstrap.app.ui.glow.draw.renderToBitmap
import org.openstrap.app.ui.glow.draw.WeekBarsLook
import kotlinx.coroutines.flow.first
import org.openstrap.app.ui.glow.draw.LocalPlainNumbers
import org.openstrap.app.ui.glow.draw.dotLayout
import org.openstrap.app.ui.glow.draw.renderPlainNumber
import org.openstrap.app.ui.glow.draw.renderDots
import java.time.LocalDate
import java.time.LocalTime

/*
 * What every widget shares (widgets spec 6): loading and reloading in provideGlance, the receiver's placed callbacks,
 * the edge card frame (light, corners, tap), the type roles, the title row and the dotted number. Each widget keeps
 * only its own content.
 */

/**
 * A widget that loads its [T] once per Glance session, outside the content Glance composes once per size, and again
 * each time its [kind]'s version moves on ([WidgetRefresh]). Every widget has the three sizes ([WidgetSizes]).
 */
abstract class LoadingWidget<T>(internal val kind: WidgetKind) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(WidgetSizes.all)

    /** The picker's generated preview (spec 6.4, Android 15 and later) has the three sizes too. */
    override val previewSizeMode = SizeMode.Responsive(WidgetSizes.all)

    /** What the widget shows from [data], a read for its kind ([WidgetSnapshot.gather]). */
    protected abstract fun shown(data: WidgetData, context: Context): T

    /** The mockups' sample ([WidgetSamples]) for the picker's preview, lit by day. */
    protected abstract fun sample(): T

    /**
     * The real layout with [sample]'s values and no status line, so the picker shows the widget as it looks. A preview
     * has no Glance id, so the card is told ([LocalPreview]) not to ask for one.
     */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val data = sample()
        provideContent {
            CompositionLocalProvider(LocalStatusLine provides null, LocalPreview provides true) { Content(data) }
        }
    }

    /** The widget at the size Glance lays out. */
    @Composable
    protected abstract fun Content(data: T)

    /** What this widget showed last, drawn while the next read runs ([READ_TIMEOUT_MS]) so a slow read never leaves a spinner. */
    @Volatile
    private var last: T? = null

    /** An empty read, for the gallery's sample day, which needs nothing from the database. */
    private fun sampleData() = WidgetData(
        setOf(kind), java.time.Instant.now(), java.time.ZoneId.systemDefault(), null, false, null, null, null, null, null, null, null,
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) = coroutineScope {
        val widgets = context.widgets
        val shown = MutableStateFlow<T?>(if (WidgetRefresh.sampleOverride) sample() else last)
        val status = MutableStateFlow<StatusLine?>(null)
        val resized = WidgetRefresh.resized(kind)

        /** One read, within [READ_TIMEOUT_MS]; false when it timed out, leaving what shows as it was. */
        suspend fun load(): Boolean {
            // The gallery's sample needs no read, so it shows at once whatever the database is doing.
            val data = if (WidgetRefresh.sampleOverride) sampleData() else withTimeoutOrNull(READ_TIMEOUT_MS) { widgets.data(kind) }
            if (data == null) {
                Log.w(WIDGET_TAG, "widgets: $kind read took over $READ_TIMEOUT_MS ms, showing the last one")
                return false
            }
            val value = if (WidgetRefresh.sampleOverride) sample() else shown(data, context)
            last = value
            shown.value = value
            status.value = statusLine(data)
            return true
        }
        // Read before the first draw, so a widget set to plain numbers never shows dots first.
        val plainNumbers = widgets.plainNumbers.first()
        launch {
            WidgetRefresh.version(kind).collectLatest {
                var tries = 0
                while (!load() && ++tries < READ_ATTEMPTS) delay(READ_RETRY_MS)
            }
        }
        provideContent {
            val data by shown.collectAsState()
            val line by status.collectAsState()
            val sizes by resized.collectAsState()
            val value = data
            val plain by widgets.plainNumbers.collectAsState(plainNumbers)
            CompositionLocalProvider(
                LocalStatusLine provides line, LocalResized provides sizes, LocalPlainNumbers provides plain,
            ) {
                if (value != null) Content(value) else LoadingCard()
            }
        }
    }

    private companion object {
        /** The longest one read may take before the widget shows what it last had (or its loading card) and tries again. */
        const val READ_TIMEOUT_MS = 12_000L
        const val READ_ATTEMPTS = 3
        const val READ_RETRY_MS = 5_000L
    }
}

/** True while the picker's generated preview composes: there is no Glance id to ask the launcher about. */
// A flag only the picker's preview sets and the card reads; no parameter could reach it through Glance's layers.
@Suppress("CompositionLocalAllowlist", "ComposeCompositionLocalUsage")
internal val LocalPreview = staticCompositionLocalOf { false }

/** The card with a spinner, while there's neither a read nor an earlier one to show. */
@Composable
private fun LoadingCard() {
    PictureWidget(Intent(LocalContext.current, MainActivity::class.java), bitmapExtra = 0.0, showStatus = false) {
        Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(GlanceModifier.size(StatusButton.SIZE_DP.dp), color = ColorProvider(Color.White))
        }
    }
}

/**
 * How many times the launcher has resized this kind of widget ([WidgetRefresh.resized]). The card reads it so a new size
 * lays the widget out again, since the session's own options can stay at the empty ones it started with.
 */
internal val LocalResized = staticCompositionLocalOf { 0 }

/** The strap status line every widget's frame reads ([WidgetFrame.status]), null while all is well. */
internal val LocalStatusLine = staticCompositionLocalOf<StatusLine?> { null }

/**
 * The strap status line (spec 5) as [data] read it, from what settings keep of the strap so it reads with the strap
 * away, and whether a sync is running, or the debug gallery's ([WidgetRefresh.statusOverride]). While all is well it
 * is the quiet [StrapStatus.Synced]; null before the first sync.
 */
internal fun statusLine(data: WidgetData): StatusLine? {
    val t = data.now.epochSecond
    val status = if (WidgetRefresh.statusOverride != null) WidgetRefresh.debugStatus(t) else {
        data.strap?.let { s ->
            strapStatus(
                s.paired, s.battery, s.charging, s.lastSyncDone, t, syncing = data.syncing,
                failingSince = s.failingSince, bluetoothOff = data.bluetoothOff,
            )
        }
    }
    // All well with a sync to tell of: the quiet button (board HaloWidgets), which syncs on a tap.
    val shown = status ?: data.strap?.takeIf { it.paired }?.lastSyncDone?.let { StrapStatus.Synced(it) }
    return shown?.let { StatusLine.of(it, t, data.zone) }
}

/**
 * A widget's receiver, which the launcher knows it by. Placing the first or removing the last of any widget turns
 * midnight's alarm on or off, Moment follows what's placed (spec 3.1, the duplicate rule), and removing the last
 * Moment turns its alarm off ([WidgetUpdater.placedChanged]).
 */
abstract class PlacedWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        placedChanged(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        placedChanged(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        placedChanged(context)
    }

    /**
     * A new cell size: lay the widget out again. One UI places a widget before it tells it its size, and Glance's
     * session can keep the empty size it started with, laying out the smallest cell its size class allows (found on
     * the Fold 2026-10-31: tile captions drifting off their tiles, every layout stretched with empty bands).
     */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        (glanceAppWidget as? LoadingWidget<*>)?.let { WidgetRefresh.resize(it.kind) }
    }

    private fun placedChanged(context: Context) = context.widgets.placedChanged()
}

/**
 * The mood to light a widget in (spec 2.2): the moment at [data]'s time, from the same inputs Today reads
 * ([WidgetData.moment]) with [usualBedtime] from Recovery, or the debug gallery's. Day when the moment can't be worked out.
 */
internal fun widgetMood(data: WidgetData, usualBedtime: LocalTime?): GlowMood =
    WidgetRefresh.moodOverride ?: runCatching {
        momentMood(checkNotNull(data.momentInputs(usualBedtime)) { "no moment inputs" }.resolve(data.now, data.zone))
    }.getOrElse { e ->
        Log.w(WIDGET_TAG, "widgets: moment for the mood not worked out: $e")
        GlowMood.Day
    }

/** The Strap page (spec 5): the status line's tap while the strap isn't paired or its battery is low. */
private fun openStrap(context: Context): Intent =
    Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_STRAP, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** Opens the detail at [route] (`open_metric`, one of [org.openstrap.app.data.DetailRoutes]) for [day]. */
internal fun openMetric(context: Context, route: String, day: LocalDate?): Intent =
    Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_OPEN_METRIC, route)
        .apply { day?.let { putExtra(MainActivity.EXTRA_METRIC_DAY, it.toString()) } }
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

internal const val WIDGET_TAG = "unstrap"

/* ------------------------------------------------------------------------------------------------ */
/* The frame                                                                                         */
/* ------------------------------------------------------------------------------------------------ */

/**
 * What a widget's content is laid out with: the [bucket] Glance picked (the smallest cell the layout must fit, so
 * every fit sum uses it), the cell's real size [drawWidth] by [drawHeight] dp that bitmaps are drawn at so they fill
 * it without stretching, [density] for bitmaps (inside the budget) and the system [fontScale].
 */
class WidgetFrame(
    val bucket: DpSize,
    val drawWidth: Float,
    val drawHeight: Float,
    val density: Float,
    val fontScale: Float,
    /** The real cell to fit the content to ([WidgetSizes.fitSize]), dp. */
    val fitWidth: Float = bucket.width.value,
    /** The strap status line to show in the top row (spec 5), null for none. */
    val status: StatusLine? = null,
    /** Where the top row put the status button, for the card's tap target over it ([StatusTapTarget]). */
    val spot: StatusSpot = StatusSpot(),
) {
    /**
     * The content's width in the real cell, inside the padding, dp: what decides what fits across. Its height is the
     * bucket's own ([WidgetGrid.contentHeight]), not the launcher's cell, so which rows show and the number's size
     * stay the same in every cell of a size; a taller cell only gives the card's one flexible space more.
     */
    val contentWidth: Float get() = fitWidth - 2 * WidgetSizes.PADDING_DP
    val contentHeight: Float get() = WidgetGrid.contentHeight(bucket)

    /** The content's real width, dp, for bitmaps that span it. */
    val drawContentWidth: Float get() = drawWidth - 2 * WidgetSizes.PADDING_DP
}

/**
 * The status button's place, set as the content composes and read by the card after it: the circle's [top] from the
 * content's top, dp, and the [line] it shows. Null [line] for no button.
 */
class StatusSpot {
    var top: Float = 0f
    var line: StatusLine? = null

    fun put(top: Float, line: StatusLine) {
        this.top = top
        this.line = line
    }
}

/**
 * A Halo card widget, as the app's grey card: the card grey in the app's squircle, no light and no hairline (board
 * HaloWidgets, only Moment is lit). The whole widget opens [open]; [sidePadding] narrower than the card's lets a row
 * reach into the padding (Start's tiles). [bitmapExtra] is the room the content's bitmaps take beside the backgrounds
 * in the budget (spec 6.2).
 */
@Composable
internal fun PictureWidget(
    open: Intent, bitmapExtra: Double,
    sidePadding: Float = WidgetSizes.PADDING_DP,
    showStatus: Boolean = true,
    content: @Composable ColumnScope.(WidgetFrame) -> Unit,
) = CardWidget(open, bitmapExtra, sidePadding, showStatus, { w, h, _, density ->
    renderToBitmap(w * density, h * density) { c ->
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Greys.Card.toArgb() }
        c.drawPath(cardSquirclePath(w * density, h * density, density), fill)
    }
}, content)

/**
 * A glow card widget (Moment, spec 2.2): [style] behind, its mood already set, drawn at the cell's real size as the
 * app's lit card draws it ([drawGlow]) inside the same squircle, the rest as [PictureWidget].
 */
@Composable
internal fun GlowWidget(
    style: GlowStyle, open: Intent, bitmapExtra: Double, showStatus: Boolean = true, sidePadding: Float = WidgetSizes.PADDING_DP,
    content: @Composable ColumnScope.(WidgetFrame) -> Unit,
) = CardWidget(open, bitmapExtra, sidePadding, showStatus, { w, h, _, density -> glowBackground(style, w, h, density) }, content)

/**
 * A widget card with [background] (dp width, dp height, dp corner, px per dp) behind: what [PictureWidget] and [GlowWidget]
 * share. The frame carries the strap status line ([LocalStatusLine]) unless [showStatus] is false (while a workout
 * records, spec 5).
 */
@Composable
private fun CardWidget(
    open: Intent, bitmapExtra: Double, sidePadding: Float, showStatus: Boolean,
    background: (Float, Float, Float, Float) -> Bitmap,
    content: @Composable ColumnScope.(WidgetFrame) -> Unit,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val bucket = WidgetSizes.bucket(size.width.value, size.height.value)
    val metrics = context.resources.displayMetrics
    LocalResized.current
    // A preview has no Glance id (LocalGlanceId throws), so it is not asked for.
    val id = if (LocalPreview.current) null else LocalGlanceId.current
    val reported = cellSizes(LocalAppWidgetOptions.current, id, context)
    val (w, h) = WidgetSizes.drawSize(bucket, reported)
    val (fitW, _) = WidgetSizes.fitSize(bucket, reported)
    val allPixels = WidgetSizes.all.sumOf { (it.width.value * it.height.value).toDouble() } * bitmapExtra * metrics.density * metrics.density
    val density = metrics.density * WidgetSizes.bitmapScale(allPixels.toLong(), WidgetSizes.bitmapBudget(metrics.widthPixels, metrics.heightPixels))
    val corner = WidgetSizes.corner(systemCorner(context))
    val status = LocalStatusLine.current.takeIf { showStatus }
    val frame = WidgetFrame(bucket, w, h, density, context.resources.configuration.fontScale, fitW, status)
    Box(
        GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(corner.dp)
            .background(ImageProvider(background(w, h, corner, density)), ContentScale.FillBounds)
            .clickable(actionStartActivity(open)),
    ) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = sidePadding.dp, vertical = WidgetSizes.PADDING_DP.dp)) { content(frame) }
        frame.spot.line?.let { StatusTapTarget(it, frame.spot.top) }
    }
}

/**
 * The status button's tap (spec 5), [StatusButton.TOUCH_DP] square over the circle whose top is [top] dp below the
 * content's: over the content rather than in it, so the title row counts only the circle. Not paired or a low battery
 * opens the Strap page, a stale sync syncs in place ([SyncNowAction]); while it syncs there's no target and a tap is
 * the widget's own.
 */
@Composable
private fun StatusTapTarget(line: StatusLine, top: Float) {
    val action = statusAction(line.status) ?: return
    val reach = (StatusButton.TOUCH_DP - StatusButton.SIZE_DP) / 2
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Box(
            GlanceModifier.padding(top = (WidgetSizes.PADDING_DP + top - reach).coerceAtLeast(0f).dp, end = (WidgetSizes.PADDING_DP - reach).dp),
        ) {
            Box(
                GlanceModifier.size(StatusButton.TOUCH_DP.dp).clickable(action).semantics { contentDescription = line.full },
            ) {}
        }
    }
}

/** What tapping the status does: the Strap page, a sync, or nothing while it syncs. */
@Composable
private fun statusAction(status: StrapStatus): Action? {
    val context = LocalContext.current
    return when (status) {
        StrapStatus.NotPaired, is StrapStatus.LowBattery, StrapStatus.BluetoothOff -> actionStartActivity(openStrap(context))
        is StrapStatus.StaleSync, StrapStatus.SyncFailed, is StrapStatus.Synced -> actionRunCallback<SyncNowAction>()
        StrapStatus.Syncing -> null
    }
}

/**
 * A glow card's light ([style], its mood set) for a widget [w] by [h] dp in the cards' squircle, at [density] px per
 * dp, with the light held to [TEXT_LUMINANCE] where text sits ([limitLuminance]), so white words keep 4.5:1.
 */
private fun glowBackground(style: GlowStyle, w: Float, h: Float, density: Float): Bitmap {
    val pw = w * density
    val ph = h * density
    val lit = renderToBitmap(pw, ph) {
        it.clipPath(cardSquirclePath(w * density, h * density, density))
        drawGlow(it, style.copy(radius = 0.dp), pw, ph, density)
    }
    return limitLuminance(lit, (WidgetSizes.PADDING_DP - TEXT_REACH_DP) * density, TEXT_FEATHER_DP * density)
}

/**
 * The most relative luminance the light may have behind text: white on it is 4.5:1 ((1 + 0.05) / (0.18 + 0.05)), the
 * least the contrast rule allows. The rim at the card's edge, outside the text, keeps its full light.
 */
internal const val TEXT_LUMINANCE = 0.18f

/** How far the text area reaches past the padding into the card, and the ramp between full light and the cap, dp. */
private const val TEXT_REACH_DP = 4f
private const val TEXT_FEATHER_DP = 28f

/**
 * [src] with every pixel's relative luminance brought down to [TEXT_LUMINANCE] inside the rectangle [inset] px from
 * the edges, the cap easing in over [feather] px outside it along a smooth curve (round at the corners) so no edge
 * shows as a shape. Only light above the cap changes, and its colour stays (the RGB is scaled in linear light).
 */
internal fun limitLuminance(src: Bitmap, inset: Float, feather: Float): Bitmap {
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    for (y in 0 until h) {
        val dy = minOf(y + 0.5f - inset, h - inset - (y + 0.5f))
        for (x in 0 until w) {
            val dx = minOf(x + 0.5f - inset, w - inset - (x + 0.5f))
            // Distance in from the rectangle, negative outside it and measured round a corner.
            val inside = if (dx >= 0f && dy >= 0f) minOf(dx, dy) else -hypot(minOf(dx, 0f), minOf(dy, 0f))
            if (inside <= -feather) continue
            // 0 at the feather's outer edge, 1 from the rectangle inward, eased at both ends.
            val t = ((inside + feather) / feather).coerceIn(0f, 1f)
            val weight = t * t * (3f - 2f * t)
            px[y * w + x] = capPixel(px[y * w + x], 1f - weight * (1f - TEXT_LUMINANCE))
        }
    }
    src.setPixels(px, 0, w, 0, 0, w, h)
    return src
}

private const val BYTE_MASK = 0xFF
private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val LUMA_RED = 0.2126f
private const val LUMA_GREEN = 0.7152f
private const val LUMA_BLUE = 0.0722f

/** Where the compression starts, as a share of the cap: below it the light is untouched. */
private const val KNEE = 0.6f

/**
 * The luminance [lum] pressed under [cap] along a curve that keeps rising: untouched up to [KNEE] of the cap, then easing
 * toward it without ever flattening, so a gradient of light stays a gradient and no plateau shows as a shape.
 */
private fun compress(lum: Float, cap: Float): Float {
    val knee = cap * KNEE
    if (lum <= knee) return lum
    val room = cap - knee
    return knee + room * (1f - kotlin.math.exp(-(lum - knee) / room))
}

/** The ARGB pixel [c] with its relative luminance pressed under [cap], its colour kept, or as it is when under. */
private fun capPixel(c: Int, cap: Float): Int {
    val a = c ushr ALPHA_SHIFT
    val r = linear((c shr RED_SHIFT) and BYTE_MASK)
    val g = linear((c shr GREEN_SHIFT) and BYTE_MASK)
    val b = linear(c and BYTE_MASK)
    val lum = LUMA_RED * r + LUMA_GREEN * g + LUMA_BLUE * b
    val squeezed = compress(lum, cap)
    if (squeezed >= lum) return c
    val k = squeezed / lum
    return (a shl ALPHA_SHIFT) or (srgb(r * k) shl RED_SHIFT) or (srgb(g * k) shl GREEN_SHIFT) or srgb(b * k)
}

private const val BYTE_MAX = 255f
private const val SRGB_KNEE = 0.04045f
private const val LINEAR_KNEE = 0.0031308f
private const val SRGB_LINEAR_SLOPE = 12.92f
private const val SRGB_OFFSET = 0.055f
private const val SRGB_SCALE = 1.055f
private const val SRGB_OFFSET_D = 0.055
private const val SRGB_SCALE_D = 1.055
private const val SRGB_GAMMA = 2.4
private const val ROUND_HALF = 0.5f

private fun linear(v: Int): Float {
    val c = v / BYTE_MAX
    return if (c <= SRGB_KNEE) c / SRGB_LINEAR_SLOPE else Math.pow(((c + SRGB_OFFSET) / SRGB_SCALE).toDouble(), SRGB_GAMMA).toFloat()
}

private fun srgb(l: Float): Int {
    val c = if (l <= LINEAR_KNEE) {
        l * SRGB_LINEAR_SLOPE
    } else {
        (SRGB_SCALE_D * Math.pow(l.toDouble(), 1 / SRGB_GAMMA) - SRGB_OFFSET_D).toFloat()
    }
    return (c * BYTE_MAX + ROUND_HALF).toInt().coerceIn(0, BYTE_MASK)
}

/** The launcher's widget corner, dp, on Android 12 and later, and null before or when the system doesn't say. */
private fun systemCorner(context: Context): Float? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    runCatching { context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) / context.resources.displayMetrics.density }.getOrNull()
} else null

/**
 * The cell sizes the launcher gave the widget, dp ([reportedSizes]): the launcher's own now, or the session's
 * [options] when it can't be asked (the picker's preview has no widget). The session's alone can be stale: a session
 * started before the launcher set them keeps them empty.
 */
private fun cellSizes(options: Bundle, id: GlanceId?, context: Context): List<Pair<Float, Float>> {
    fun real(sizes: List<Pair<Float, Float>>) = sizes.filter { (w, h) -> w > 0f && h > 0f }
    val now = id?.let { runCatching {
        val appWidgetId = androidx.glance.appwidget.GlanceAppWidgetManager(context).getAppWidgetId(id)
        AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
    }.getOrNull() }
    return now?.let { real(reportedSizes(it, context)) }?.takeIf { it.isNotEmpty() } ?: real(reportedSizes(options, context))
}

/**
 * The sizes the launcher says the widget has, dp, the one for the current orientation first: its list (Android 12+),
 * or the portrait (min width, max height) and landscape (max width, min height) pair when it gives none.
 */
private fun reportedSizes(options: Bundle, context: Context): List<Pair<Float, Float>> {
    val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        if (!sizes.isNullOrEmpty()) {
            val all = sizes.map { it.width to it.height }
            return if (portrait) all.sortedByDescending { it.second / it.first } else all.sortedBy { it.second / it.first }
        }
    }
    val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
    val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
    val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
    val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
    val p = minW to maxH
    val l = maxW to minH
    return if (portrait) listOf(p, l) else listOf(l, p)
}

/* ------------------------------------------------------------------------------------------------ */
/* Type, title, number                                                                               */
/* ------------------------------------------------------------------------------------------------ */

/**
 * The [TypeScale] tokens the widgets use, in the system sans (board HaloTypeScale): sizes as the app's, colours as its
 * alphas. Glance asks the system font for 400, 500 or 700 only, and a phone's font without a 500 (Samsung's) draws
 * Medium as regular, so the 600 tokens take the system's medium face ([STRONG_FAMILY]) instead of a weight.
 */
internal object WidgetType {
    /** The face the 600 tokens draw in: a real family, so no weight is synthesised or dropped. */
    const val STRONG_FAMILY = "sans-serif-medium"

    private val Strong = FontFamily(STRONG_FAMILY)

    /**
     * Every other word: the system sans by name, not the theme's default face, so One UI draws it in the same Roboto
     * as the [Strong] words and the timer rather than its own font.
     */
    val Sans = FontFamily.SansSerif

    val title = TextStyle(color = ColorProvider(Color.White), fontSize = WidgetText.TITLE_SP.sp, fontFamily = Strong)
    val hero = TextStyle(color = ColorProvider(Color.White), fontSize = WidgetText.HERO_SP.sp, fontFamily = FontFamily("sans-serif-light"))
    val cardTitle = TextStyle(color = ColorProvider(Color.White), fontSize = WidgetText.CARD_TITLE_SP.sp, fontFamily = Strong)
    val body = TextStyle(color = ColorProvider(Color.White), fontSize = WidgetText.BODY_SP.sp, fontFamily = Sans)
    val button = TextStyle(color = ColorProvider(Color.Black), fontSize = WidgetText.BUTTON_SP.sp, fontFamily = Strong)
    val word = TextStyle(color = ColorProvider(Ink.Secondary), fontSize = WidgetText.BODY_SP.sp, fontFamily = Sans)
    val secondary = TextStyle(color = ColorProvider(Ink.Secondary), fontSize = WidgetText.SECONDARY_SP.sp, fontFamily = Sans)
    val secondaryShown = secondary.copy(color = ColorProvider(Color.White))
    val note = TextStyle(color = ColorProvider(Color.White), fontSize = WidgetText.NOTE_SP.sp, fontFamily = Sans)
    val caption = TextStyle(color = ColorProvider(Ink.Tertiary), fontSize = WidgetText.CAPTION_SP.sp, fontFamily = Sans)
    val captionShown = caption.copy(color = ColorProvider(Color.White))
}

/**
 * The top row as [top] lays it out (spec 5): [title] in [titleStyle] at the row's size, then on the right the strap
 * status button with its words when the strap needs something, else [note] when it fits. [above] is the room over the
 * row in the content, dp, so the card can put the button's tap target over it.
 */
@Composable
internal fun TopRowView(title: String, note: String?, top: TopRow, f: WidgetFrame, above: Float, titleStyle: TextStyle = WidgetType.title) {
    val line = top.status
    if (line != null) f.spot.put(above + (top.height - StatusButton.SIZE_DP) / 2, line)
    Row(GlanceModifier.fillMaxWidth().height(top.height.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = titleStyle.copy(fontSize = top.titleSp.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight())
        if (note != null && top.note) {
            Text(note, style = WidgetType.secondary, maxLines = 1)
            if (line != null) Spacer(GlanceModifier.width(StatusButton.WORDS_GAP_DP.dp))
        }
        if (line != null) {
            top.words?.let {
                Spacer(GlanceModifier.width(StatusButton.TITLE_GAP_DP.dp))
                Text(it, style = StatusWords, maxLines = 1)
                Spacer(GlanceModifier.width(StatusButton.WORDS_GAP_DP.dp))
            }
            StatusButtonView(line, f)
        }
    }
}

/**
 * What a Small says when the strap needs something ([f]'s status that isn't the quiet synced line or a running sync):
 * the first wording of the line that fits the content's width ("Pair your strap"), or null. The Small's top row has no
 * room for words beside the button, so the Small says it in its own last line.
 */
internal fun attentionWords(f: WidgetFrame): String? {
    val line = f.status ?: return null
    val quiet = line.status is StrapStatus.Synced || line.status == StrapStatus.Syncing
    return if (quiet) null else StatusButton.words(line, f.contentWidth, f.fontScale)
}

/** [words] ([attentionWords]) as the status words: Secondary in amber. */
@Composable
internal fun AttentionText(words: String) = Text(words, style = StatusWords, maxLines = 1)

/** The status words: Secondary in amber, the strap and sync colour (v2 spec: amber is for those only). */
private val StatusWords =
    TextStyle(color = ColorProvider(MetricColors.warn), fontSize = StatusButton.WORDS_SP.sp, fontFamily = WidgetType.Sans)

/**
 * The status button (spec 5): a [StatusButton.SIZE_DP] circle in the Control surface Start's tiles wear, the state's
 * icon in it: the sync arrows in amber for a stale sync, a spinner while it syncs, the strap for pairing, a low
 * battery in amber. Its tap, read out as the whole line, is [StatusTapTarget]'s (while it syncs, the spinner reads it).
 */
@Composable
private fun StatusButtonView(line: StatusLine, f: WidgetFrame) {
    val status = line.status
    val size = GlanceModifier.size(StatusButton.SIZE_DP.dp)
    if (status == StrapStatus.Syncing) {
        Box(
            size.background(ImageProvider(statusButtonBitmap(null, Color.White, f.density)), ContentScale.FillBounds)
                .semantics { contentDescription = line.full },
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(GlanceModifier.size(StatusButton.ICON_DP.dp), color = ColorProvider(Color.White)) }
        return
    }
    val (icon, color) = when (status) {
        is StrapStatus.StaleSync, StrapStatus.SyncFailed -> AppIcons.Refresh04 to MetricColors.warn
        is StrapStatus.Synced -> AppIcons.Refresh04 to Ink.Secondary
        StrapStatus.BluetoothOff -> AppIcons.Bluetooth to MetricColors.warn
        is StrapStatus.LowBattery -> AppIcons.BatteryLow to MetricColors.warn
        else -> AppIcons.Watch to Color.White
    }
    // The tap target over it reads the line out, so the circle doesn't as well.
    Image(
        ImageProvider(statusButtonBitmap(icon, color, f.density)),
        contentDescription = null,
        modifier = size,
        contentScale = ContentScale.FillBounds,
    )
}

/** The button's circle in the Control surface with [icon] in [color] in the middle, or none. */
private fun statusButtonBitmap(icon: ImageVector?, color: Color, density: Float): Bitmap {
    val s = StatusButton.SIZE_DP * density
    val i = StatusButton.ICON_DP * density
    return renderToBitmap(s, s) { c ->
        c.drawCircle(s / 2, s / 2, s / 2, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = ControlSurface.toArgb() })
        icon?.let { drawIcon(c, it, color, (s - i) / 2, (s - i) / 2, i) }
    }
}

/**
 * [draw] as the app's Compose pictures draw, into a bitmap [w] by [h] px at [density] px per dp: so a widget shows
 * the very chart Today does (Steps' hour dots, Your week's rings).
 */
internal fun renderDrawScope(w: Float, h: Float, density: Float, draw: DrawScope.() -> Unit): Bitmap = renderToBitmap(w, h) { c ->
    CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(c), Size(w, h), draw)
}

/** [icon] alone in [color], [sizeDp] square. */
internal fun iconBitmap(icon: ImageVector, color: Color, sizeDp: Float, density: Float): Bitmap {
    val s = sizeDp * density
    return renderToBitmap(s, s) { c -> drawIcon(c, icon, color, 0f, 0f, s) }
}

/** The gap between blocks: one grid token ([WidgetGrid.GAP_DP]), the same in every widget. */
@Composable
internal fun ColumnScope.Gap(dp: Float = WidgetGrid.GAP_DP) = Spacer(GlanceModifier.height(dp.dp))

/** The card's one flexible space: what the cell has over what the blocks take, in a single place. */
@Composable
internal fun ColumnScope.Flex() = Spacer(GlanceModifier.defaultWeight())

/** Between a figure's Caption and its Body. */
internal const val FIGURE_LINE_GAP_DP = 4f

/** A figure: its [label] in Caption over its [value] in Body, the Caption white on a [lit] card (the grey fails 4.5:1 on its light). */
@Composable
internal fun FigureCell(
    label: String, value: String, modifier: GlanceModifier = GlanceModifier, lit: Boolean = false, valueSp: Float = WidgetText.BODY_SP,
) {
    Column(modifier) {
        Text(label, style = if (lit) WidgetType.captionShown else WidgetType.caption, maxLines = 1)
        Spacer(GlanceModifier.height(FIGURE_LINE_GAP_DP.dp))
        Text(value, style = WidgetType.body.copy(fontSize = valueSp.sp), maxLines = 1)
    }
}

/**
 * Before there's anything to show: the top row (with [f]'s status button when it has one, its words on the Wide and
 * Large), then why in Secondary ("After your first night"), on as many lines as it needs.
 */
@Composable
internal fun WaitingContent(title: String, line: String?, f: WidgetFrame) {
    TopRowView(title, null, TopRow.of(title, null, f.status, f.contentWidth, f.fontScale, withWords = f.bucket != WidgetSizes.Small), f, above = 0f)
    Spacer(GlanceModifier.height(6.dp))
    line?.let { Text(it, style = WidgetType.secondary, maxLines = 4) }
}

/**
 * [text] in white dots [dot] dp across, read out as [description]: the widget's one dotted number (spec 3). Plain
 * digits in the same box with [LocalPlainNumbers].
 */
@Composable
internal fun DotNumber(text: String, dot: Float, density: Float, description: String?) {
    val layout = dotLayout(text, dot, 1f)
    val bitmap = if (LocalPlainNumbers.current) renderPlainNumber(LocalContext.current, text, layout, density) else null
    Image(
        ImageProvider(bitmap ?: renderDots(text, dot, density)),
        contentDescription = description,
        modifier = GlanceModifier.size(bitmap?.let { (it.width / density).dp } ?: layout.width.dp, layout.height.dp),
        contentScale = ContentScale.FillBounds,
    )
}

/**
 * A week's bars ([bars], drawn [WeekBarsLook.width] by [WeekBarsLook.HEIGHT_DP] dp for columns [column] dp wide),
 * read out as [description], with each day's letter under its column as a Caption, white where it's lit.
 */
@Composable
internal fun WeekChart(bars: ImageProvider, description: String, letters: List<Pair<String, Boolean>>, column: Float, height: Float = WeekBarsLook.HEIGHT_DP) {
    val width = WeekBarsLook.width(letters.size, column)
    Column {
        Image(
            bars,
            contentDescription = description,
            modifier = GlanceModifier.size(width.dp, height.dp),
            contentScale = ContentScale.FillBounds,
        )
        Spacer(GlanceModifier.height(4.dp))
        // A letter a column, the gap as padding rather than a Spacer: Glance drops a row's children past ten.
        Row {
            letters.forEachIndexed { i, (letter, lit) ->
                val gap = if (i < letters.lastIndex) WeekBarsLook.GAP_DP else 0f
                Box(GlanceModifier.width((column + gap).dp).padding(end = gap.dp), contentAlignment = Alignment.Center) {
                    Text(letter, style = (if (lit) WidgetType.captionShown else WidgetType.caption).copy(textAlign = TextAlign.Center), maxLines = 1)
                }
            }
        }
    }
}
