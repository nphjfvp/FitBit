package org.openstrap.app.ui.glow.draw

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.ui.glow.GlowLayout
import org.openstrap.app.ui.theme.MetricColors

/** The glow light's shared spec (widgets spec 6.2): what the cards and a widget's background are drawn with. */
class LightSpecTest {
    private val density = 2.75f
    private val w = 358f * density
    private val h = 176f * density

    @Test fun `a hero lit from below fades from the light to the body by 45 percent`() {
        val style = GlowStyle(MetricColors.readiness, lightAngle = LightAngle.Below)
        val p = glowPaint(style, w, h, density)
        val palette = GlowPalette(style)
        assertEquals(listOf(0f, 0.16f, 0.45f, 1f), p.fill.stops)
        assertEquals(palette.light, p.fill.colors.first())
        assertEquals(palette.mid, p.fill.colors[2])
        assertEquals(palette.mid, p.fill.colors.last())
        // From the bottom edge up the middle.
        assertEquals(w / 2, p.fill.x0, 1e-3f)
        assertEquals(w / 2, p.fill.x1, 1e-3f)
        assertEquals(h, p.fill.y0, 1e-3f)
        assertEquals(0f, p.fill.y1, 1e-3f)
        // One rim at full, leaning to the light: the hole moves up, away from it.
        assertEquals(1, p.rims.size)
        assertEquals(1f, p.rims[0].color.alpha, 1f / 255)
        assertTrue(p.rims[0].dy < 0f)
        assertNull(p.rimClip)
        assertTrue(p.core is GlowCore.Shapes)
        assertEquals(GlowLayout.CardCorner.value * density, p.radius, 1e-3f)
    }

    @Test fun `the second glow starts at 70 percent and reaches the body by 28 percent`() {
        val p = glowPaint(GlowStyle(MetricColors.readiness, lightAngle = LightAngle.Below, second = true), w, h, density)
        assertEquals(listOf(0f, 0.28f, 1f), p.fill.stops)
        assertEquals(0.7f, p.rims[0].color.alpha, 1f / 255)
    }

    @Test fun `a level's rim and core fade out across the level`() {
        val style = GlowStyle.level(MetricColors.steps, 0.3f)
        val p = glowPaint(style, w, h, density)
        val clip = p.rimClip
        assertNotNull(clip)
        clip!!
        // The rim stops where the card is fully dark: 11% of the card past the value, or 22 dp before the fade clears.
        val dark = minOf((levelEdge(0.3f) - 0.11f) * h, (1f - 0.85f * 0.3f) * h - 22f * density)
        assertEquals(dark, clip.top, 1e-3f)
        assertEquals(h, clip.bottom, 1e-3f)
        val core = p.core as GlowCore.Level
        // Dark from above the card, transparent below it, across the layer's margin.
        assertEquals(-p.coreMargin, core.gradient.y0, 1e-3f)
        assertEquals(h + p.coreMargin, core.gradient.y1, 1e-3f)
        assertEquals(1f, core.gradient.colors.first().alpha, 1f / 255)
        assertEquals(0f, core.gradient.colors.last().alpha, 1f / 255)
        // Glossy along the lit (bottom) edge.
        assertEquals(0.35f, p.gloss.stops.last().second.alpha, 1f / 255)
    }

    @Test fun `a level from the left fills across`() {
        val p = glowPaint(GlowStyle.Ember.copy(lightLevel = 0.6f, lightAngle = LightAngle.Left, second = true), w, h, density)
        val core = p.core as GlowCore.Level
        assertEquals(0f, core.gradient.y0, 0f)
        assertEquals(w + p.coreMargin, core.gradient.x0, 1e-3f)
        assertTrue(p.gloss.across)
        // A level ignores second: always at full.
        assertEquals(1f, p.rims[0].color.alpha, 1f / 255)
        assertEquals(listOf(0f, 0.35f * 0.6f, 0.85f * 0.6f, 1f), p.fill.stops)
    }

    @Test fun `the night mood lights from below and dims`() {
        val day = glowPaint(GlowStyle(MetricColors.readiness, lightAngle = LightAngle.UpperRight), w, h, density)
        val night = glowPaint(GlowStyle(MetricColors.readiness, lightAngle = LightAngle.UpperRight, mood = GlowMood.Night), w, h, density)
        assertTrue(day.fill.y0 < h / 2)
        assertEquals(h, night.fill.y0, 1e-3f)
        assertTrue(night.fill.colors.first().red + night.fill.colors.first().green < day.fill.colors.first().red + day.fill.colors.first().green)
    }

    @Test fun `on hold only the outline`() {
        val p = glowPaint(GlowStyle(MetricColors.heart, outline = true), w, h, density)
        assertEquals(MetricColors.heart.copy(alpha = 0.7f), p.outline)
        assertEquals(1.5f * density, p.outlineWidth, 1e-4f)
        assertNull(glowPaint(GlowStyle(MetricColors.heart), w, h, density).outline)
    }

    @Test fun `grain and hairline`() {
        val p = glowPaint(GlowStyle(MetricColors.heart), w, h, density)
        assertEquals((0.06f * 255).toInt(), p.grainAlpha)
        assertEquals(Color.White.copy(alpha = GlowLayout.CardEdgeAlpha), p.hairline)
        assertEquals(0, glowPaint(GlowStyle(MetricColors.heart, grain = 0f), w, h, density).grainAlpha)
    }
}
