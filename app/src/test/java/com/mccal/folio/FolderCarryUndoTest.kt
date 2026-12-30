package com.mccal.folio

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.MutableCreationExtras
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Beta 9: the whole transition when a folder's second to last app is carried out of it, through the model the drop uses. The drop
 * turns the folder into the app left, in the folder's own place, and puts the carried app where it was let go; Undo brings the folder
 * back in that place with both apps in their order, and the carried app's place is empty again. On Home and in the dock alike.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderCarryUndoTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences(SettingKeys.PREFS, 0)
    private val store = ViewModelStore()
    private val camera = "com.example.camera/.Main"
    private val maps = "com.example.maps/.Main"
    private val folderId = "folder:11111111-1111-1111-1111-111111111111"
    private val folderCell = 5

    @After fun clear() { store.clear(); FolioSettingsBridge.liveModel = null }

    /** Home holds only the folder (Camera, Maps) at [folderCell]; the dock is empty. */
    private fun home(): LauncherModel {
        val slots = JSONArray().apply { repeat(HOME_CELLS) { put(if (it == folderCell) folderId else JSONObject.NULL) } }
        val empty = JSONArray().apply { repeat(HOME_CELLS) { put(JSONObject.NULL) } }
        val folders = JSONArray().put(JSONObject().put("id", folderId).put("title", "Folder").put("apps", JSONArray().put(camera).put(maps)))
        val saved = JSONObject().put("schema", 9).put("pinned", JSONArray()).put("homeSlots", slots).put("leadingSlots", empty)
            .put("dock", JSONArray()).put("folders", folders).put("widgets", JSONArray())
        prefs.edit().clear().putString(SettingKeys.STATE, saved.toString()).commit()
        return ViewModelProvider.create(store, ViewModelProvider.AndroidViewModelFactory(), MutableCreationExtras().apply {
            set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, context)
        })[LauncherModel::class]
    }

    private fun assertFolderBack(model: LauncherModel) {
        val layout = model.state.value.layout
        assertEquals("the folder is back in its own place", folderId, layout.slots.getOrNull(folderCell))
        assertEquals("with both apps, in their order", listOf(camera, maps), model.folder(folderId)?.appIds)
        assertTrue("and neither app is anywhere else", layout.slots.none { it == camera || it == maps } && layout.dock.none { it == camera || it == maps })
    }

    @Test fun `carried onto Home, the folder becomes the app left, and Undo brings the folder back where it was`() {
        val model = home()
        assertTrue(model.removeAppFromFolder(folderId, camera, DropTarget.Home(9)))
        val dropped = model.state.value.layout
        assertNull("the folder is gone", model.folder(folderId))
        assertEquals("the app left takes the folder's place", maps, dropped.slots.getOrNull(folderCell))
        assertEquals("the carried app is where it was let go", camera, dropped.slots.getOrNull(9))
        assertTrue(model.state.value.canUndoEdit)

        assertTrue(model.undoEdit())
        assertFolderBack(model)
        assertNull("the carried app's place is empty again", model.state.value.layout.slots.getOrNull(9))
    }

    @Test fun `carried into the dock, the same, and Undo takes it out of the dock again`() {
        val model = home()
        assertTrue(model.removeAppFromFolder(folderId, camera, DropTarget.Dock(0)))
        val dropped = model.state.value.layout
        assertNull(model.folder(folderId))
        assertEquals(maps, dropped.slots.getOrNull(folderCell))
        assertEquals(camera, dropped.dock[0])

        assertTrue(model.undoEdit())
        assertFolderBack(model)
    }

    @Test fun `a drop back on the folder's own place changes nothing, so there is nothing to undo`() {
        val model = home()
        assertTrue(!model.removeAppFromFolder(folderId, camera, DropTarget.Home(folderCell)))
        assertTrue(!model.state.value.canUndoEdit)
        assertEquals(listOf(camera, maps), model.folder(folderId)?.appIds)
    }

    /**
     * A cancel, the way a drop ends (finishDrag): the carry's destination comes from [HomeDragState.dropTarget], which a cancel makes
     * null, and [LauncherModel.finishFolderCarry] then leaves the folder alone. Held over the same cell without a cancel, the same path
     * drops the app there, so the cancel is what kept the folder.
     */
    @Test fun `a cancelled carry leaves the folder as it was, with no Undo, through the path a drop takes`() {
        val model = home()
        val drag = HomeDragState()
        drag.register(Any(), DragRegion(DropTarget.Home(9), androidx.compose.ui.geometry.Rect(0f, 0f, 100f, 100f), null, 0))
        drag.source = DragRegion(DropTarget.Library(camera), androidx.compose.ui.geometry.Rect(0f, 0f, 10f, 10f), camera, 0,
            folderId = folderId, scope = folderId)
        drag.moved = true
        drag.pointer = androidx.compose.ui.geometry.Offset(50f, 50f)
        val source = drag.source!!
        assertEquals("letting go here would drop on the cell", DropTarget.Home(9), drag.dropTarget(cancelled = false, pages = setOf(0)))

        val cancelled = drag.dropTarget(cancelled = true, pages = setOf(0))
        assertNull(cancelled)
        assertNull("a cancel leaves the folder to the rest of the drag, which does nothing without a destination",
            model.finishFolderCarry(source, cancelled))
        assertEquals(listOf(camera, maps), model.folder(folderId)?.appIds)
        assertEquals(folderId, model.state.value.layout.slots.getOrNull(folderCell))
        assertTrue("and there is nothing to undo", !model.state.value.canUndoEdit)

        assertEquals(true, model.finishFolderCarry(source, drag.dropTarget(cancelled = false, pages = setOf(0))))
        assertEquals(camera, model.state.value.layout.slots.getOrNull(9))
    }
}
