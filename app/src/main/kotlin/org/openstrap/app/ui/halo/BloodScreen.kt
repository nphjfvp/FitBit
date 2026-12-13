@file:Suppress("ViewModelForwarding", "ComposeViewModelForwarding")

package org.openstrap.app.ui.halo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstrap.app.R
import org.openstrap.app.halo.Blood
import org.openstrap.app.halo.Coach
import org.openstrap.app.ui.glow.ActionRow
import org.openstrap.app.ui.glow.BannerKind
import org.openstrap.app.ui.glow.ButtonPair
import org.openstrap.app.ui.glow.HaloBanner
import org.openstrap.app.ui.glow.HaloNote
import org.openstrap.app.ui.glow.HaloPageHeader
import org.openstrap.app.ui.glow.HaloPageList
import org.openstrap.app.ui.glow.ItemRow
import org.openstrap.app.ui.glow.LineDots
import org.openstrap.app.ui.glow.NavRow
import org.openstrap.app.ui.glow.PageField
import org.openstrap.app.ui.glow.PageGroup
import org.openstrap.app.ui.glow.PageVariant
import org.openstrap.app.ui.glow.PlainLine
import org.openstrap.app.ui.theme.Space
import java.io.ByteArrayOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Blood values: read a report from photos, check what was read, and each value's history. */
@Composable
internal fun BloodScreen(vm: BloodViewModel, contentPadding: PaddingValues, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        if (uris.isNotEmpty()) vm.read(uris.map { u -> { shrink(resolver, u) } })
    }
    HaloPageList(contentPadding, variant = PageVariant.Settings) {
        item { HaloPageHeader(stringResource(R.string.halo_blood_title), onBack) }
        problem?.let { item { HaloBanner(BannerKind.Warn, stringResource(it)) } }
        error?.let { e ->
            item {
                HaloBanner(
                    BannerKind.Warn,
                    if (e == Coach.SETUP) stringResource(R.string.halo_coach_error_setup) else stringResource(R.string.halo_coach_error, e),
                )
            }
        }
        if (review != null) {
            item { ReviewGroup(vm) }
        } else {
            item {
                PageGroup(
                    heading = stringResource(R.string.halo_blood_read_group), footnote = stringResource(R.string.halo_blood_read_note),
                ) {
                    ActionRow(
                        stringResource(R.string.halo_blood_pick),
                        { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        busy = busy, enabled = !busy, divider = false,
                    )
                }
            }
        }
        item { ValuesGroup(vm) }
    }
}

@Composable
private fun ReviewGroup(vm: BloodViewModel) {
    val review by vm.review.collectAsStateWithLifecycle()
    val read = review ?: return
    var date by rememberSaveable { mutableStateOf(read.first().date.format(DAY)) }
    val parsed = runCatching { LocalDate.parse(date.trim(), DAY) }.getOrNull()
    Column {
        PageGroup(
            heading = stringResource(R.string.halo_blood_review_group), footnote = stringResource(R.string.halo_blood_review_note),
        ) {
            PageField(
                date, { text ->
                    date = text
                    runCatching { LocalDate.parse(text.trim(), DAY) }.getOrNull()?.let(vm::setDate)
                },
                label = stringResource(R.string.halo_blood_date), error = parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.padding(vertical = Space.S8),
            )
            for (v in read) {
                ItemRow(v.name, valueText(v), action = stringResource(R.string.halo_blood_drop), onAction = { vm.drop(v) })
            }
        }
        ButtonPair(
            stringResource(R.string.you_action_cancel), vm::cancel, stringResource(R.string.you_action_save), vm::save,
            modifier = Modifier.padding(top = Space.S8),
        )
    }
}

@Composable
private fun ValuesGroup(vm: BloodViewModel) {
    val values by vm.values.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    PageGroup(
        heading = stringResource(R.string.halo_blood_values_group), footnote = stringResource(R.string.halo_blood_values_note),
    ) {
        val groups = Blood.byName(values)
        if (groups.isEmpty()) HaloNote(stringResource(R.string.halo_blood_none))
        groups.forEachIndexed { i, g ->
            val last = g.last()
            val key = last.name.lowercase()
            NavRow(last.name, valueText(last), onClick = { open = key.takeIf { it != open } }, divider = i > 0, selected = open == key)
            if (open == key) {
                // shortcut: readings are spaced evenly, not by date; draw them on a time axis once there are many.
                if (g.size > 1) {
                    val line = g.map { it.value.toFloat() }
                    PlainLine(line, Color.White, CHART_HEIGHT.dp, Modifier.padding(vertical = Space.S8), dots = LineDots.Ends)
                }
                rangeText(last)?.let { HaloNote(it) }
                for (v in g.asReversed()) {
                    val delete = stringResource(R.string.halo_med_delete)
                    ItemRow(v.date.format(DAY), valueText(v), action = delete, onAction = { vm.remove(v) })
                }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun valueText(v: Blood.Value): String {
    val shown = stringResource(R.string.halo_blood_value, bloodNumber(v.value), v.unit).trim()
    return when (v.flag) {
        Blood.Flag.High -> stringResource(R.string.halo_blood_high, shown)
        Blood.Flag.Low -> stringResource(R.string.halo_blood_low, shown)
        null -> shown
    }
}

@Composable
@ReadOnlyComposable
private fun rangeText(v: Blood.Value): String? {
    val low = v.low
    val high = v.high
    return when {
        low != null && high != null -> stringResource(R.string.halo_blood_range, bloodNumber(low), bloodNumber(high))
        low != null -> stringResource(R.string.halo_blood_range_low, bloodNumber(low))
        high != null -> stringResource(R.string.halo_blood_range_high, bloodNumber(high))
        else -> null
    }
}

/** A lab number as the phone writes numbers, up to two decimals. */
internal fun bloodNumber(v: Double): String = DecimalFormat("0.##", DecimalFormatSymbols(Locale.getDefault())).format(v)

/** The photo at [uri] as a JPEG no longer than [MAX_EDGE] on its long side, enough to read a report's small print. */
internal fun shrink(resolver: ContentResolver, uri: Uri): ByteArray? = runCatching {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        val scale = MAX_EDGE.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
}.getOrNull()

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M.uuuu")
private const val MAX_PHOTOS = 5
private const val MAX_EDGE = 2000
private const val JPEG_QUALITY = 85
private const val CHART_HEIGHT = 72
