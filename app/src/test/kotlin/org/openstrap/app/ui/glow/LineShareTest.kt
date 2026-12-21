package org.openstrap.app.ui.glow

import org.junit.Assert.assertEquals
import org.junit.Test

class LineShareTest {
    @Test fun `readings stand at their own day, or evenly without days`() {
        val days = longArrayOf(100L, 110L, 200L)
        assertEquals(listOf(0f, 0.1f, 1f), days.indices.map { lineShare(it, days.size, days) })
        assertEquals(listOf(0f, 0.5f, 1f), days.indices.map { lineShare(it, days.size, null) })
        assertEquals("all on one day", listOf(0f, 1f), List(2) { lineShare(it, 2, longArrayOf(7L, 7L)) })
    }
}
