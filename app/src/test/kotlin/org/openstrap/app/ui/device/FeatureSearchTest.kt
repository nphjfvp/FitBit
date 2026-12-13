package org.openstrap.app.ui.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.ui.root.Page

class FeatureSearchTest {
    @Test fun `every word has to be there, in any case and with or without umlauts`() {
        assertTrue(FeatureSearch.matches("handy FIND", "Handy finden", "verloren"))
        assertTrue(FeatureSearch.matches("ubernehmen", "Aus Zepp übernehmen", ""))
        assertTrue(FeatureSearch.matches("akku", "Your strap", "Band, Akku, Batterie"))
        assertFalse(FeatureSearch.matches("handy wecker", "Handy finden", "verloren"))
    }

    @Test fun `a blank query finds nothing`() {
        assertFalse(FeatureSearch.matches("  ", "Handy finden", ""))
    }

    @Test fun `every entry opens a page that exists`() {
        for (e in FeatureSearch.entries) assertTrue(e.page, e.page == PageRowKeys.STRAP || Page.entries.any { it.row == e.page })
    }
}
