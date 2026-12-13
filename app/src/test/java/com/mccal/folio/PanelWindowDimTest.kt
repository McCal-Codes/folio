package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Beta 9, after Settings (see [SettingsPageDimTest]): every panel that is its own window turned Android's dim off in a LaunchedEffect,
 * a frame after the window was shown, so the system dim showed first and was then taken away, and the panel's own scrim faded in after
 * it: dark, bright, dark. The owner is photosensitive, so no such window may have a dim of its own before its first frame.
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w832dp-h750dp")
class PanelWindowDimTest {
    // Effect coroutines wait for a dispatcher nobody runs, as on a phone they wait for the next frame: the window's dim is then what
    // composing it set, which is what the person sees first.
    @get:Rule val compose = createComposeRule(effectContext = kotlinx.coroutines.test.StandardTestDispatcher())

    private val icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val camera = AppEntry("com.example.camera/.Main", "Camera", icon)
    private val maps = AppEntry("com.example.maps/.Main", "Maps", icon)

    private fun assertNoDimFromTheStart(content: @Composable () -> Unit) {
        compose.setContent { MaterialTheme { content() } }
        compose.waitForIdle()
        assertEquals("dim before the first frame", 0f, ShadowDialog.getLatestDialog()!!.window!!.attributes.dimAmount, 0f)
    }

    @Test fun `a folder`() = assertNoDimFromTheStart {
        FolderPanel(FolderEntry("folder:11111111-1111-1111-1111-111111111111", "Folder", listOf(camera.id, maps.id)),
            mapOf(camera.id to camera, maps.id to maps), HomeDragState(), 0, emptyList(), emptyList(), onDismiss = {},
            onRename = {}, onLaunch = { _, _ -> }, onMoveOut = { _, _ -> })
    }

    @Test fun `an app's panel`() = assertNoDimFromTheStart { AppPanel(camera, onDismiss = {}, onOpen = {}) }

    @Test fun `a notification's options`() = assertNoDimFromTheStart {
        NotificationOptions(NotificationItem("k", "com.example.camera", "Camera", null, "Title", "Text", 0L, true, null),
            android.graphics.Rect(0, 0, 400, 120)) {}
    }

    @Test fun `the island's adjust dialog`() = assertNoDimFromTheStart { IslandAdjustDialog {} }

    @Test fun `a widget's menu`() = assertNoDimFromTheStart {
        WidgetContextMenu(WidgetPlacement(0, 41, 0, 0, 0, 2, 2), null, false, {}, { _, _ -> true }, { _, _ -> }, { _, _ -> },
            { true }, 1, {}, {}, {}, {})
    }

    @Test fun `a Simple question`() = assertNoDimFromTheStart { SimpleDialog("Title", "Body", onCancel = {}) { Text("OK") } }

    @Test fun `Simple's own window, opaque as it is`() = assertNoDimFromTheStart { SimpleWindow { Text("Simple") } }
}
