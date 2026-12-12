package org.openstrap.app.ui.dashboard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.openstrap.app.presentation.ChartPoint

/** Counts taps on the tab that's showing; each new count scrolls the [ScreenList]s on that tab to the top. */
val LocalScrollToTop = androidx.compose.runtime.compositionLocalOf { 0 }

fun List<ChartPoint>.avg(): Int? = if (isEmpty()) null else Math.round(map { it.y }.average()).toInt()
