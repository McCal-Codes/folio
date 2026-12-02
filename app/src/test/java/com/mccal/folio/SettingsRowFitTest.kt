package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Settings row's value moves under its label before the label would break inside a word, and a back link never shows a cut name. */
class SettingsRowFitTest {
    @Test fun `a value that leaves room for the label's widest word stays beside it`() =
        assertFalse(valueGoesUnder(labelLongestWord = 120, value = 200, room = 400))

    @Test fun `a value that would split the label's widest word goes under it`() =
        // "Search" is 150 px at 200%, "Google (no AI)" 300 px, on a 400 px line: "Searc" / "h" would follow.
        assertTrue(valueGoesUnder(labelLongestWord = 150, value = 300, room = 400))

    @Test fun `exactly enough room keeps the value beside the label`() =
        assertFalse(valueGoesUnder(labelLongestWord = 100, value = 300, room = 400))

    @Test fun `a row with no value never moves anything`() =
        assertFalse(valueGoesUnder(labelLongestWord = 900, value = 0, room = 400))

    @Test fun `the back link keeps its name when the whole name fits`() =
        assertTrue(backLabelFits(label = 300, chrome = 32, room = 340))

    @Test fun `the back link drops to its chevron rather than cutting the name`() =
        assertFalse(backLabelFits(label = 520, chrome = 32, room = 340))
}
