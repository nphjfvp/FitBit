package org.openstrap.app.ui.glow

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * The middle tier (Picture card): a solid squircle card that draws its metric's picture in the ink, always unlit.
 */

/** A cool soft white for things that speak for no one metric: info sheets, the zone dots with no reading. */
val EdgeNeutral = Color.hsl(220f, 0.10f, 0.55f)

/**
 * A screen's say over the next picture card: [plain] draws it as a list panel,
 * for a card [varyLooks] moved to another look.
 */
@Immutable
data class CardOverride(val plain: Boolean = false)

// A layout's say over whichever card it places, several composables down: passing it would thread a parameter
// through every card, for the few a screen moves to another look.
@Suppress("CompositionLocalAllowlist", "ComposeCompositionLocalUsage")
val LocalCardOverride = staticCompositionLocalOf { CardOverride() }
