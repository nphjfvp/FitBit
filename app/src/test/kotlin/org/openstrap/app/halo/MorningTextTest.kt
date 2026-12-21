package org.openstrap.app.halo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Morning.Hint
import org.openstrap.app.halo.Morning.Span
import org.openstrap.app.halo.Morning.Tip

class MorningTextTest {
    @Test fun `every tip has its words and numbers`() {
        for (tip in Tip.entries) for (span in Span.entries) {
            // As many numbers as any tip takes; a muscle's ordinal is one of them.
            val text = tipText(Hint(span, tip, listOf(7, 8, 9)))
            assertTrue("$tip: $text", text.endsWith(".") && '%' !in text)
        }
    }

    @Test fun `thousands are grouped`() =
        assertEquals("Es waren 3.200 Schritte, dein Ziel ist 8.000.", tipText(Hint(Span.Day, Tip.StepsLow, listOf(3_200, 8_000, 48))).substringBefore(" Dafür"))

    @Test fun `lengths leave out what is none`() {
        assertEquals("Du hast 6 h geschlafen, du brauchst etwa 8 h.", tipText(Hint(Span.Day, Tip.SleepShort, listOf(360, 480, 1_380))).substringBefore(" Geh"))
        assertEquals("Du bist 1 h 5 min später eingeschlafen als sonst.", tipText(Hint(Span.Day, Tip.BedLate, listOf(65, 1_380))).substringBefore(" Heute"))
        assertEquals("Du bist 50 min später eingeschlafen als sonst.", tipText(Hint(Span.Day, Tip.BedLate, listOf(50, 1_380))).substringBefore(" Heute"))
    }
}
