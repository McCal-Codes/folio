package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * The id Home's own icons and the dock compare against to lift and show their menu, given the open menu ([menu]) and the
 * app whose menu the App Library opened ([libraryMenu]). A hold in the library opens the library's menu at the held icon;
 * the same app on Home or in the dock must not lift or claim it, so the library's menu hands Home nothing.
 */
internal fun homeLiftedMenuId(menu: String?, libraryMenu: String?): String? = menu.takeUnless { it != null && it == libraryMenu }

/**
 * What is open over Home: the context menu on an icon, the rename alert, an App Panel, an Icon Stack's fan or its
 * editor, a folder, the "which folder?" alert a new folder starts with, and the menu an empty cell opens.
 *
 * Each is the id of the thing it belongs to, or null when that overlay is closed — eight separate pieces of state
 * in [LauncherScreen] before this. They are saved, so a long press survives a fold or a rotation the way it always
 * did; nothing here decides which of them may be open at once, because nothing did before.
 */
@Stable
internal class HomeOverlays(
    menu: String? = null,
    rename: String? = null,
    panel: String? = null,
    stackFan: String? = null,
    stackEditor: String? = null,
    folder: String? = null,
    newFolder: String? = null,
    emptyCell: Int? = null,
    addToFolder: String? = null,
    iconEditor: String? = null,
    removeApp: String? = null,
) {
    /** The icon whose context menu is showing. */
    var menu by mutableStateOf(menu)

    /**
     * The app whose menu was opened from the App Library, which adds Change Category ([FeatureGate.LIBRARY_REVAMP]). Cleared with [menu].
     * While it is set the held icon's place is kept ([IconBounds.hold]), so the menu stays at the library icon when the same app is
     * also in the dock or on Home.
     */
    var libraryMenu: String?
        get() = libraryMenuState
        set(value) { libraryMenuState = value; IconBounds.hold(value) }
    private var libraryMenuState by mutableStateOf<String?>(null)

    /** The app being given a name of your own. */
    var rename by mutableStateOf(rename)

    /** The app whose App Panel is open. */
    var panel by mutableStateOf(panel)

    /** The Icon Stack anchor whose apps are fanned out, and the one whose contents are being chosen. */
    var stackFan by mutableStateOf(stackFan)
    var stackEditor by mutableStateOf(stackEditor)

    /** The open folder, and the app waiting to be put in one. */
    var folder by mutableStateOf(folder)
    var newFolder by mutableStateOf(newFolder)

    /** The folder whose apps are being added to, from the folder itself. */
    var addToFolder by mutableStateOf(addToFolder)

    /** The app whose own icon look is being chosen. */
    var iconEditor by mutableStateOf(iconEditor)

    /** The app whose Remove App choice (Delete App, Remove from Home, Cancel) is open. */
    var removeApp by mutableStateOf(removeApp)

    /** The empty Home cell whose menu is open. */
    var emptyCell by mutableStateOf(emptyCell)

    /** Whether any of these is open. */
    val anyOpen: Boolean
        get() = menu != null || rename != null || panel != null || stackFan != null || stackEditor != null || folder != null ||
            newFolder != null || emptyCell != null || addToFolder != null || iconEditor != null || removeApp != null

    /** Counts the times something other than the folder itself asked the open folder to close, so its panel can zoom back into its tile. */
    var folderCloseRequests by mutableIntStateOf(0)
        private set

    /**
     * Closes every one of them, except that an open folder is asked to close itself: its panel runs its own zoom back into the
     * tile and clears [folder] when that ends (a Home press, say). Everything else closes at once, as in [closeAll].
     */
    fun closeAllAnimatingFolder() {
        val keep = folder
        closeAll()
        if (keep != null) { folder = keep; folderCloseRequests++ }
    }

    /** Closes every one of them. */
    fun closeAll() {
        menu = null; rename = null; panel = null; stackFan = null; stackEditor = null; folder = null
        newFolder = null; emptyCell = null; addToFolder = null; iconEditor = null; removeApp = null
    }

    companion object {
        val Saver = listSaver<HomeOverlays, Any?>(
            save = { listOf(it.menu, it.rename, it.panel, it.stackFan, it.stackEditor, it.folder, it.newFolder, it.emptyCell, it.addToFolder, it.iconEditor, it.removeApp) },
            restore = {
                HomeOverlays(it[0] as String?, it[1] as String?, it[2] as String?, it[3] as String?,
                    it[4] as String?, it[5] as String?, it[6] as String?, it[7] as Int?, it.getOrNull(8) as String?, it.getOrNull(9) as String?, it.getOrNull(10) as String?)
            },
        )
    }
}

@Composable
internal fun rememberHomeOverlays(): HomeOverlays = rememberSaveable(saver = HomeOverlays.Saver) { HomeOverlays() }
