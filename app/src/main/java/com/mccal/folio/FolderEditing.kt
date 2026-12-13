package com.mccal.folio

import java.util.UUID

private const val FOLDER_PREFIX = "folder:"

data class FolderEntry(val id: String, val title: String, val appIds: List<String>)

fun newFolderId(): String = FOLDER_PREFIX + UUID.randomUUID()
fun isReservedFolderId(id: String) = id.startsWith(FOLDER_PREFIX)
fun isFolderId(id: String) = id.startsWith(FOLDER_PREFIX) &&
    runCatching { UUID.fromString(id.removePrefix(FOLDER_PREFIX)) }.isSuccess

private fun HomeLayout.withoutShortcut(id: String) = copy(
    slots = slots.map { it?.takeUnless(id::equals) }.dropLastWhile { it == null },
    leadingSlots = leadingSlots.map { it?.takeUnless(id::equals) },
    dock = dock.map { it?.takeUnless(id::equals) },
)

fun createFolder(
    layout: HomeLayout,
    folder: FolderEntry,
    firstAppId: String,
    secondAppId: String,
    targetIndex: Int,
): HomeLayout {
    if (!isFolderId(folder.id) || layout.indexOfShortcut(folder.id) != null || layout.folder(folder.id) != null ||
        folder.title.isBlank() || firstAppId == secondAppId || listOf(firstAppId, secondAppId).any { it.isBlank() || isReservedFolderId(it) } ||
        layout.folders.any { existing -> firstAppId in existing.appIds || secondAppId in existing.appIds } ||
        homeCellPage(targetIndex) !in -1..layout.pageCount || targetIndex in widgetCellsForFolders(layout)) return layout
    val target = layout.slotAt(targetIndex)
    if (target != null && target != firstAppId && target != secondAppId) return layout
    var next = layout.withoutShortcut(firstAppId).withoutShortcut(secondAppId)
    next = next.withSlot(targetIndex, folder.id)
    return next.copy(
        folders = next.folders + folder.copy(appIds = listOf(firstAppId, secondAppId)))
}

/**
 * Where Create Folder puts a new folder: the first free cell on [preferredPage], then on the other [pages] in order,
 * then the first cell of a new page at the end (as iOS does when Home is full), so picking the second app never does
 * nothing. A cell is free when no widget covers it ([blocked]), Home shows it ([shown]) and it holds nothing or one
 * of the two apps.
 */
fun newFolderCell(layout: HomeLayout, firstAppId: String, secondAppId: String, preferredPage: Int, pages: List<Int>,
                  blocked: Set<Int>, shown: (Int) -> Boolean): Int =
    (listOf(preferredPage) + pages.filter { it != preferredPage }).firstNotNullOfOrNull { page ->
        (0 until HOME_CELLS).map { homeCellIndex(page, it) }
            .firstOrNull { it !in blocked && shown(it) && layout.slotAt(it) in listOf(null, firstAppId, secondAppId) }
    } ?: homeCellIndex(layout.pageCount, 0)

/** Whether [appId] can go into a new folder: an app already in a folder can't, so Create Folder doesn't offer it. */
fun canStartFolderWith(layout: HomeLayout, appId: String) = layout.folders.none { appId in it.appIds }

fun renameFolder(layout: HomeLayout, folderId: String, title: String): HomeLayout {
    if (title.isBlank() || layout.folder(folderId) == null) return layout
    return layout.copy(folders = layout.folders.map { if (it.id == folderId) it.copy(title = title.trim()) else it })
}

fun addAppToFolder(layout: HomeLayout, folderId: String, appId: String, index: Int? = null): HomeLayout {
    if (appId.isBlank() || isReservedFolderId(appId)) return layout
    val sourceFolder = layout.folders.firstOrNull { appId in it.appIds }
    if (sourceFolder?.id == folderId) return layout
    if (layout.folder(folderId) == null) return layout
    val cleared = if (sourceFolder != null) removeAppFromFolder(layout, sourceFolder.id, appId, DropTarget.Remove)
        else layout.withoutShortcut(appId)
    val folder = cleared.folder(folderId) ?: return layout
    val insertion = (index ?: folder.appIds.size).coerceIn(0, folder.appIds.size)
    val members = folder.appIds.toMutableList().apply { add(insertion, appId) }
    return cleared.copy(folders = cleared.folders.map { if (it.id == folderId) it.copy(appIds = members) else it })
}

/**
 * [appIds] into the folder, in the order given and after what is there, as one change: each is taken out of Home, the
 * dock or the folder it was in by [addAppToFolder], so apps already in this folder, ones that aren't real, and
 * repeats are skipped rather than moved or doubled.
 */
fun addAppsToFolder(layout: HomeLayout, folderId: String, appIds: List<String>): HomeLayout {
    if (layout.folder(folderId) == null) return layout
    return appIds.distinct().fold(layout) { current, appId -> addAppToFolder(current, folderId, appId) }
}

fun moveFolderApp(layout: HomeLayout, folderId: String, appId: String, index: Int): HomeLayout {
    val folder = layout.folder(folderId) ?: return layout
    val from = folder.appIds.indexOf(appId)
    if (from < 0 || index !in folder.appIds.indices || from == index) return layout
    val members = folder.appIds.toMutableList().apply { add(index, removeAt(from)) }
    return layout.copy(folders = layout.folders.map { if (it.id == folderId) it.copy(appIds = members) else it })
}

/** Replaces a folder's whole member order at once, e.g. for a "Sort A-Z" action - [appIds] must be exactly the
 * folder's own members, reordered, so this can never add, drop, or duplicate one. */
fun reorderFolder(layout: HomeLayout, folderId: String, appIds: List<String>): HomeLayout {
    val folder = layout.folder(folderId) ?: return layout
    if (appIds.size != folder.appIds.size || appIds.toSet() != folder.appIds.toSet()) return layout
    return layout.copy(folders = layout.folders.map { if (it.id == folderId) it.copy(appIds = appIds) else it })
}

fun removeAppFromFolder(layout: HomeLayout, folderId: String, appId: String, target: DropTarget, appRows: Int = MAX_APP_ROWS,
    dockCapacity: Int = STANDARD_DOCK_SLOTS): HomeLayout {
    val folder = layout.folder(folderId) ?: return layout
    if (appId !in folder.appIds || target is DropTarget.Widget || target is DropTarget.Library) return layout
    val folderCell = layout.indexOfShortcut(folderId)
    val remaining = folder.appIds.filterNot(appId::equals)
    var next = when (remaining.size) {
        0 -> layout.withoutShortcut(folderId).copy(folders = layout.folders.filterNot { it.id == folderId })
        1 -> (folderCell?.let { layout.withSlot(it, remaining.single()) } ?: layout)
            .copy(folders = layout.folders.filterNot { it.id == folderId })
        else -> layout.copy(folders = layout.folders.map { if (it.id == folderId) it.copy(appIds = remaining) else it })
    }
    if (target == DropTarget.Remove) return next
    if (target is DropTarget.Home && target.index == folderCell) return layout
    val placed = dropApp(next, appId, target, appRows, dockCapacity)
    return if (placed == next) layout else placed
}

/**
 * Where everything is if the app being carried is let go on [target]: out of [folderId] when it was picked up in a folder, else
 * by [dropApp]. The live preview asks this, so the apps that make room are the ones the drop then moves.
 */
fun carriedLayout(layout: HomeLayout, appId: String, folderId: String?, target: DropTarget, appRows: Int, dockCapacity: Int): HomeLayout =
    if (folderId != null) removeAppFromFolder(layout, folderId, appId, target, appRows, dockCapacity)
    else dropApp(layout, appId, target, appRows, dockCapacity)

/**
 * Why the dock turns away the app being carried, or null when it takes it: [dockRefusal] asked of the layout the drop starts from,
 * which for an app carried out of [folderId] is the layout with the app already out of it (as [removeAppFromFolder] places it).
 * "Dock full" while dragging and the drop itself then give the same answer, a dock that can still grow included.
 */
fun carriedDockRefusal(layout: HomeLayout, appId: String, folderId: String?, capacity: Int): DockRefusal? {
    val from = if (folderId == null) layout
        else layout.copy(folders = layout.folders.map { if (it.id == folderId) it.copy(appIds = it.appIds - appId) else it })
    return dockRefusal(from, appId, capacity)
}

/**
 * Takes a folder off Home (the minus on its corner while icons wiggle): its place empties and the folder goes, while its apps
 * stay installed and in the App Library, as removing a single app from Home does. Undo brings the folder back whole.
 */
fun removeFolder(layout: HomeLayout, folderId: String): HomeLayout {
    if (layout.folder(folderId) == null) return layout
    return layout.withoutShortcut(folderId).copy(folders = layout.folders.filterNot { it.id == folderId })
}

fun reconcileFolders(layout: HomeLayout, removedAppIds: Set<String>): HomeLayout {
    var next = layout
    removedAppIds.forEach { appId ->
        next.folders.firstOrNull { appId in it.appIds }?.let { folder ->
            next = removeAppFromFolder(next, folder.id, appId, DropTarget.Remove)
        }
    }
    // Dissolving a folder can promote its final child back into the folder's cell. When
    // several children disappear in the same refresh, remove every authoritative ID once
    // more after all folder transitions so iteration order cannot resurrect a shortcut.
    return removedAppIds.fold(next) { current, appId -> current.withoutShortcut(appId) }
}

private fun widgetCellsForFolders(layout: HomeLayout) = layout.widgetPlacements
    .flatMapTo(mutableSetOf()) { it.coveredIndices() }
