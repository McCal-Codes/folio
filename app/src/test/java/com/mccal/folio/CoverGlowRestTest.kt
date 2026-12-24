package com.mccal.folio

import android.os.PowerManager
import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverGlowRestTest {
    @Test fun `the glow shows when nothing asks it to rest`() {
        assertFalse(coverGlowRests(batterySaver = false, thermalStatus = PowerManager.THERMAL_STATUS_MODERATE, camerasInUse = 0))
    }

    @Test fun `Battery Saver, a hot phone and an open camera each rest it`() {
        assertTrue(coverGlowRests(batterySaver = true, thermalStatus = PowerManager.THERMAL_STATUS_NONE, camerasInUse = 0))
        assertTrue(coverGlowRests(batterySaver = false, thermalStatus = PowerManager.THERMAL_STATUS_SEVERE, camerasInUse = 0))
        assertTrue(coverGlowRests(batterySaver = false, thermalStatus = PowerManager.THERMAL_STATUS_SHUTDOWN, camerasInUse = 0))
        assertTrue(coverGlowRests(batterySaver = false, thermalStatus = PowerManager.THERMAL_STATUS_NONE, camerasInUse = 1))
    }

    private val trustedCover = GlowDisplay(1, valid = true, flags = Display.FLAG_PRESENTATION or Display.FLAG_SECURE)

    @Test fun `the Fold's own cover is chosen though it carries the presentation flag`() {
        val inner = GlowDisplay(0, valid = true, flags = Display.FLAG_SECURE)
        assertEquals(1, glowDisplayId(listOf(inner, trustedCover), currentId = 0, builtInIds = null))
        assertEquals(1, glowDisplayId(listOf(inner, trustedCover), currentId = 0, builtInIds = setOf(0, 1)))
    }

    @Test fun `never the screen StandBy is on, a screen that went away, or another app's display`() {
        assertNull(glowDisplayId(listOf(trustedCover), currentId = 1, builtInIds = null))
        assertNull(glowDisplayId(listOf(trustedCover.copy(valid = false)), currentId = 0, builtInIds = null))
        // A screen recorder's or a casting app's virtual display: not secure, or private.
        assertNull(glowDisplayId(listOf(GlowDisplay(7, valid = true, flags = Display.FLAG_PRESENTATION)), currentId = 0, builtInIds = null))
        assertNull(glowDisplayId(listOf(GlowDisplay(8, valid = true, flags = Display.FLAG_SECURE or Display.FLAG_PRIVATE)), currentId = 0, builtInIds = null))
    }

    @Test fun `with Android 17's list of the phone's own screens, a TV is passed over`() {
        val tv = GlowDisplay(2, valid = true, flags = Display.FLAG_SECURE or Display.FLAG_PRESENTATION)
        assertEquals(1, glowDisplayId(listOf(tv, trustedCover), currentId = 0, builtInIds = setOf(0, 1)))
        assertNull(glowDisplayId(listOf(tv), currentId = 0, builtInIds = setOf(0, 1)))
    }
}
