package com.mccal.folio

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Owner decision for beta 9: a dock of four with an empty place shows no "+" on the everyday Home, and shows it while Home is being
 * edited, where it says an app can go there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DockEmptyPlaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
    private val app = AppEntry("com.example.app/.Main", "App", bitmap)
    private val dock = listOf(app.id, null, null, null)
    private val edit = HomeEditMode()

    private fun show() = compose.setContent {
        MaterialTheme {
            CompositionLocalProvider(LocalHomeEdit provides edit) {
                Column { DockAppColumn(dock, dock, mapOf(app.id to app), 60f, 44f, HomeDragState(), null, onLaunch = { _, _ -> }, onChoose = {}, horizontal = true) }
            }
        }
    }

    private fun plusCount() = compose.onAllNodes(hasTestTag("dock-empty-1") or hasTestTag("dock-empty-2") or hasTestTag("dock-empty-3"),
        useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun emptyPlacesShowNoPlusOutsideEditing() {
        show()
        compose.waitForIdle()
        assertEquals("an empty dock place drew a + outside editing", 0, plusCount())
    }

    @Test fun emptyPlacesShowPlusWhileEditing() {
        show()
        compose.runOnIdle { edit.start() }
        compose.waitForIdle()
        assertEquals("a + on each of the 3 empty dock places while editing", 3, plusCount())
    }

    @Test fun plusGoesAwayWhenEditingEnds() {
        show()
        compose.runOnIdle { edit.start() }
        compose.waitForIdle()
        compose.runOnIdle { edit.stop() }
        compose.waitForIdle()
        assertEquals("the + stayed after editing ended", 0, plusCount())
    }
}
