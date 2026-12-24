package com.mccal.folio

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared fade: 180 ms in, 120 ms out, a snap under Reduce Motion, and never shorter than that at any Animation Speed. */
class SharedFadeTest {
    @Test fun `a fade snaps under Reduce Motion`() {
        assertTrue(FolioMotion.fadeInSpec(true) is SnapSpec)
        assertTrue(FolioMotion.fadeOutSpec(true) is SnapSpec)
        assertTrue(FolioMotion.fade(true, 350) is SnapSpec)
    }

    @Test fun `a fade is 180 in and 120 out otherwise`() {
        assertEquals(180, (FolioMotion.fade(false, FolioMotion.FADE_IN_MS, MotionSpeed.STANDARD) as TweenSpec).durationMillis)
        assertEquals(120, (FolioMotion.fade(false, FolioMotion.FADE_OUT_MS, MotionSpeed.STANDARD) as TweenSpec).durationMillis)
    }

    @Test fun `Animation Speed lengthens a fade but never shortens it`() {
        assertTrue(FolioMotion.fadeMs(180, MotionSpeed.RELAXED) > 180)
        assertEquals(180, FolioMotion.fadeMs(180, MotionSpeed.SNAPPY))
        assertEquals(180, FolioMotion.fadeMs(180, MotionSpeed.STANDARD))
    }
}
