package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungMakerTest {
    @Test fun `the Good Lock note is for Samsung phones only`() {
        assertTrue(samsungMaker("samsung"))
        assertTrue(samsungMaker("Samsung"))
        assertFalse(samsungMaker("Google"))
        assertFalse(samsungMaker(""))
    }
}
