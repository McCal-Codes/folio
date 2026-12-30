package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Beta 9: while the last apps were carried out of a folder, its place on Home showed the name "Folder" with no tile at all. The tile
 * was hidden for as long as the folder counted as open, which a carry kept it (see [FolderCarryLayerTest]); now it comes back as the
 * panel fades. What it shows during the carry: the apps that stay, never the one under the finger; while the last one is carried, an
 * empty tile. Let go and the folder becomes the app left (or goes); cancel and the carried app is back in the tile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class FolderTileCarryTest {
    @get:Rule val compose = createComposeRule()

    private val icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val camera = AppEntry("com.example.camera/.Main", "Camera", icon)
    private val maps = AppEntry("com.example.maps/.Main", "Maps", icon)
    private val apps = mapOf(camera.id to camera, maps.id to maps)
    private val folderId = "folder:11111111-1111-1111-1111-111111111111"
    private val drag = HomeDragState()

    private fun show(folder: FolderEntry) = compose.setContent {
        MaterialTheme { FolderTile(folder, apps, 56f, true, drag, 0, Modifier.width(80.dp), onClick = {}) }
    }

    private fun carry(appId: String) = compose.runOnIdle {
        drag.source = DragRegion(DropTarget.Library(appId), Rect(0f, 0f, 10f, 10f), appId, 0, folderId = folderId, scope = folderId)
        drag.moved = true
    }

    private fun shown(appId: String) = compose.onNodeWithTag("folder-tile-app-$appId", useUnmergedTree = true)

    @Test fun `the tile shows the apps that stay while one is carried out, and all of them again on a cancel`() {
        show(FolderEntry(folderId, "Folder", listOf(camera.id, maps.id)))
        shown(camera.id).assertExists(); shown(maps.id).assertExists()
        carry(camera.id)
        shown(camera.id).assertDoesNotExist()
        shown(maps.id).assertExists()
        compose.runOnIdle { drag.clear() }
        shown(camera.id).assertExists(); shown(maps.id).assertExists()
    }

    @Test fun `the last app carried out leaves an empty tile, not a name with nothing above it`() {
        show(FolderEntry(folderId, "Folder", listOf(camera.id)))
        carry(camera.id)
        shown(camera.id).assertDoesNotExist()
        compose.onNodeWithTag("folder-drop-$folderId", useUnmergedTree = true).assertExists()
    }

    @Test fun `an app carried out of another folder leaves this tile alone`() {
        show(FolderEntry(folderId, "Folder", listOf(camera.id, maps.id)))
        compose.runOnIdle {
            drag.source = DragRegion(DropTarget.Library(camera.id), Rect(0f, 0f, 10f, 10f), camera.id, 0,
                folderId = "folder:22222222-2222-2222-2222-222222222222", scope = null)
            drag.moved = true
        }
        shown(camera.id).assertExists()
    }
}
