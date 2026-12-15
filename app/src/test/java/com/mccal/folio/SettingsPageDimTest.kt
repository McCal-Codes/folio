package com.mccal.folio

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Beta 9 (emulator, Folio Settings from Home's Edit menu): Home dimmed, popped bright again, then went dark as the page came in, about
 * 0.6 s, once. The page is its own window, and its dim and window animation were turned off a frame after the window was shown, so
 * Android's default dim showed first and was then taken away. The owner is photosensitive: the page's slide must be the only change, so
 * the window has no dim of its own and no window animation before its first frame.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w832dp-h750dp")
class SettingsPageDimTest {
    // Effect coroutines wait for a dispatcher nobody runs, as on a phone they wait for the next frame: what a window has before its
    // first frame is then exactly what composing it set, which is what the person sees first.
    @get:Rule val compose = createComposeRule(effectContext = kotlinx.coroutines.test.StandardTestDispatcher())

    /** The page window's dim and window animation as its content first composes, before any frame (and any effect coroutine) has run. */
    private var atFirstComposition: Pair<Float, Int>? = null

    @androidx.compose.runtime.Composable
    private fun Probe() {
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.DisposableEffect(Unit) {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.attributes?.let { atFirstComposition = it.dimAmount to it.windowAnimations }
            onDispose { }
        }
        Text("Settings")
    }

    @Test fun `the Settings page's window has no system dim or window animation from the start`() {
        compose.setContent { ModalBottomSheet(onDismissRequest = {}, fullScreen = true) { Probe() } }
        compose.waitForIdle()
        assertEquals("dim before the first frame", 0f, atFirstComposition!!.first, 0f)
        assertEquals("window animation before the first frame", 0, atFirstComposition!!.second)
        val window = ShadowDialog.getLatestDialog()!!.window!!
        assertEquals("dim", 0f, window.attributes.dimAmount, 0f)
    }

    @Test fun `and neither has a form sheet's`() {
        compose.setContent { ModalBottomSheet(onDismissRequest = {}) { Probe() } }
        compose.waitForIdle()
        assertEquals("dim before the first frame", 0f, atFirstComposition!!.first, 0f)
        assertEquals("window animation before the first frame", 0, atFirstComposition!!.second)
    }
}
