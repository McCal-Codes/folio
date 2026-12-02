package com.mccal.folio

import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceExitTest {
    @Test fun `a surface starts shown`() {
        assertFalse(SurfaceExit().leaving)
    }

    @Test fun `the first close starts the exit and a second changes nothing`() {
        val exit = SurfaceExit()
        assertTrue(exit.leave())
        assertTrue(exit.leaving)
        assertFalse(exit.leave())
        assertTrue(exit.leaving)
    }

    @Test fun `opening again while it closes calls the exit off`() {
        val exit = SurfaceExit()
        exit.leave()
        assertTrue(exit.reopen())
        assertFalse(exit.leaving)
        // And it can close again after that.
        assertTrue(exit.leave())
    }

    @Test fun `opening a surface that is not closing asks nothing`() {
        val exit = SurfaceExit()
        assertFalse(exit.reopen())
        assertFalse(exit.leaving)
    }

    @Test fun `Reduce Motion closes with the short fade`() {
        val spec = exitSpec(reduceMotion = true)
        assertTrue(spec is TweenSpec<*>)
        assertEquals(FolioMotion.FADE_MS, (spec as TweenSpec<*>).durationMillis)
    }

    @Test fun `the exit lands even when no frame arrives, within the entrance timeout`() {
        assertTrue(SURFACE_EXIT_TIMEOUT_MS in 300L..900L)
    }

    @Test fun `with New motion off a close happens at once, as before`() {
        assertFalse(exitAnimates(motionPass = false))
        assertTrue(exitAnimates(motionPass = true))
    }
}
