package com.mccal.folio

import android.content.ComponentName
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.util.zip.ZipInputStream

/*
 * Import from Nova Launcher (0.7.0 beta 7).
 *
 * A `.novabackup` is a zip holding `nova.db`, a SQLite file with a Launcher3-style `favorites` table, beside Nova's own
 * settings (`nova.xml`), which Folio does not read. Each row is an app, a shortcut, a folder or a widget, with the
 * container it sits in (-100 Home, -101 the dock, a folder's own row id, -200 and below Nova's drawer groups), its page
 * and its cell.
 *
 * What comes across: apps on Home pages in reading order, page by page; folders with their names (a folder left with one
 * app becomes that app, as a Folio backup does it); the dock in slot order; and Android widgets as "tap to place again"
 * stand-ins at about their size. What does not: Nova's settings, gestures, icon packs, drawer groups, deep shortcuts and
 * custom icons. The preview says how many items were left out.
 *
 * The result is written as a Folio layout backup, so it goes through the same review, the same checks, the same
 * Restore and the same Undo as any backup. Nothing is applied until the person chooses Restore.
 */

/** One row of Nova's `favorites` table, with only the columns Folio uses. */
internal data class NovaItem(
    val id: Long,
    val title: String?,
    val intent: String?,
    val container: Long,
    val screen: Int,
    val cellX: Int,
    val cellY: Int,
    val spanX: Int,
    val spanY: Int,
    val itemType: Int,
    val widgetProvider: String? = null,
    val rank: Int = 0,
)

internal object NovaItemType {
    const val APP = 0
    const val SHORTCUT = 1
    const val FOLDER = 2
    const val WIDGET = 4
    const val CUSTOM_WIDGET = 5
}

private const val NOVA_HOME = -100L
private const val NOVA_DOCK = -101L
private const val NOVA_PAGES = 100
/** What a layout backup holds at most, so the review never refuses a file Folio wrote itself. */
private const val MAX_NOVA_WIDGETS = 500

/** The layout a Nova backup describes, on this phone, and how many of its items had no place in Folio. */
internal data class NovaLayout(val state: LauncherState, val leftOut: Int)

/** The app an item launches, from the `component=` part of its saved intent. */
internal fun novaComponent(intent: String?): ComponentName? {
    val text = intent ?: return null
    val component = Regex("""(?:^|;)component=([^;]+)""").find(text)?.groupValues?.get(1) ?: return null
    return ComponentName.unflattenFromString(component)?.takeIf { it.packageName.isNotBlank() && it.className.isNotBlank() }
}

/**
 * [items] laid out on Folio's Home: [current] supplies this phone's apps, profiles and look (a Nova backup has none of
 * Folio's settings). An app Nova had that this phone doesn't is named with [standIn], so the review lists it as missing.
 */
internal fun novaLayout(
    items: List<NovaItem>,
    current: LauncherState,
    /** A folder Nova left unnamed, and the profile its widgets belong to, in this phone's language. */
    folderName: String,
    personalLabel: String,
    standIn: (ComponentName, String) -> AppEntry,
): NovaLayout {
    val personal = current.apps.filter { !it.isWork }.associateBy { it.component }
    val standIns = linkedMapOf<String, AppEntry>()
    var leftOut = 0
    fun appFor(item: NovaItem): String? {
        val component = novaComponent(item.intent) ?: return null
        personal[component]?.let { return it.id }
        val id = component.flattenToString()
        return standIns.getOrPut(id) { standIn(component, item.title?.takeIf { it.isNotBlank() }?.take(60) ?: component.packageName) }.id
    }
    val folderRows = items.filter { it.itemType == NovaItemType.FOLDER }.associateBy { it.id }
    val folderChildren = items.filter { it.container in folderRows.keys }.groupBy { it.container }
        .mapValues { (_, children) -> children.sortedWith(compareBy({ it.rank }, { it.cellY }, { it.cellX })) }

    // The dock first: Folio allows an app on Home and in the dock, but not in a folder and in the dock.
    val dock = mutableListOf<String>()
    val dockFolders = mutableListOf<NovaItem>()
    items.filter { it.container == NOVA_DOCK }.sortedWith(compareBy({ it.cellX }, { it.screen }, { it.cellY })).forEach { item ->
        when (item.itemType) {
            NovaItemType.APP -> appFor(item)?.takeIf { it !in dock }?.let { if (dock.size < MAX_DOCK_SLOTS) dock += it else leftOut++ } ?: leftOut++
            // Folio's dock holds apps only, so a docked folder moves to the first page.
            NovaItemType.FOLDER -> dockFolders += item
            else -> leftOut++
        }
    }

    val rows = current.homeAppRows.coerceIn(1, GRID_ROWS)
    val slots = mutableListOf<String?>()
    val placements = mutableListOf<WidgetPlacement>()
    val restores = mutableListOf<WidgetRestore>()
    val folders = mutableListOf<FolderEntry>()
    val used = mutableSetOf<String>()
    var page = -1
    var taken = BooleanArray(GRID_COLUMNS * rows)
    fun newPage(): Boolean {
        if (page + 1 >= NOVA_PAGES) return false
        page++
        taken = BooleanArray(GRID_COLUMNS * rows)
        while (slots.size < (page + 1) * HOME_CELLS) slots += null
        return true
    }
    fun fits(column: Int, row: Int, spanX: Int, spanY: Int) = row + spanY <= rows && column + spanX <= GRID_COLUMNS &&
        (row until row + spanY).all { r -> (column until column + spanX).none { c -> taken[r * GRID_COLUMNS + c] } }
    /** The first place on this page (or a new one) with room for [spanX] by [spanY], marked as taken. */
    fun claim(spanX: Int, spanY: Int): Pair<Int, Int>? {
        repeat(2) {
            for (row in 0 until rows) for (column in 0 until GRID_COLUMNS) if (fits(column, row, spanX, spanY)) {
                for (r in row until row + spanY) for (c in column until column + spanX) taken[r * GRID_COLUMNS + c] = true
                return column to row
            }
            if (!newPage()) return null
        }
        return null
    }
    fun placeCell(id: String): Boolean {
        val (column, row) = claim(1, 1) ?: return false
        slots[page * HOME_CELLS + row * GRID_COLUMNS + column] = id
        return true
    }
    fun placeApp(id: String?) {
        if (id == null || id in used || !placeCell(id)) { leftOut++; return }
        used += id
    }
    fun placeFolder(item: NovaItem) {
        val apps = folderChildren[item.id].orEmpty().mapNotNull { child ->
            if (child.itemType != NovaItemType.APP) { leftOut++; null } else appFor(child)
        }.distinct().filter { it !in used && it !in dock }
        when (apps.size) {
            0 -> leftOut++
            1 -> placeApp(apps.single())
            else -> {
                val folder = FolderEntry(newFolderId(), item.title?.trim()?.takeIf { it.isNotBlank() }?.take(60) ?: folderName, apps)
                if (placeCell(folder.id)) { folders += folder; used += apps } else leftOut++
            }
        }
    }

    // Nova's own grid, so a widget keeps about the share of the page it had. Subgrid positioning doubles the numbers,
    // which this reads the same way.
    val home = items.filter { it.container == NOVA_HOME }
    val novaColumns = (home.maxOfOrNull { it.cellX + it.spanX } ?: GRID_COLUMNS).coerceAtLeast(1)
    val novaRows = (home.maxOfOrNull { it.cellY + it.spanY } ?: rows).coerceAtLeast(1)
    val personalSerial = current.profiles.firstOrNull { it.isPersonal }?.userSerial ?: 0L
    fun placeWidget(item: NovaItem) {
        val provider = item.widgetProvider?.let(ComponentName::unflattenFromString)
        if (item.itemType != NovaItemType.WIDGET || provider == null || placements.size >= MAX_NOVA_WIDGETS) { leftOut++; return }
        val spanX = Math.round(item.spanX.coerceAtLeast(1) * GRID_COLUMNS / novaColumns.toFloat()).coerceIn(1, GRID_COLUMNS)
        val spanY = Math.round(item.spanY.coerceAtLeast(1) * rows / novaRows.toFloat()).coerceIn(1, rows)
        val (column, row) = claim(spanX, spanY) ?: run { leftOut++; return }
        val slot = placements.size
        placements += WidgetPlacement(slot, NEEDS_BINDING_WIDGET, page, column, row, spanX, spanY)
        val title = current.apps.firstOrNull { it.component.packageName == provider.packageName && !it.isWork }?.label ?: provider.packageName
        restores += WidgetRestore(slot, provider.flattenToString(), personalSerial, title, personalLabel, false, null)
    }

    val pages = home.groupBy { it.screen }.toSortedMap()
    if (pages.isEmpty() && dockFolders.isNotEmpty()) pages[0] = emptyList()
    pages.entries.forEachIndexed { index, (_, pageItems) ->
        if (!newPage()) { leftOut += pageItems.size; return@forEachIndexed }
        // Widgets first on each page, so the apps fill in around them, then everything in Nova's reading order.
        val ordered = pageItems.sortedWith(compareBy({ it.itemType != NovaItemType.WIDGET && it.itemType != NovaItemType.CUSTOM_WIDGET }, { it.cellY }, { it.cellX }))
        ordered.forEach { item ->
            when (item.itemType) {
                NovaItemType.APP -> placeApp(appFor(item))
                NovaItemType.FOLDER -> placeFolder(item)
                NovaItemType.WIDGET, NovaItemType.CUSTOM_WIDGET -> placeWidget(item)
                else -> leftOut++
            }
        }
        if (index == 0) dockFolders.forEach(::placeFolder)
    }
    // Anything else (drawer groups, items in a folder no row describes) never had a place on Home and is not counted.

    val state = current.copy(
        apps = current.apps + standIns.values,
        homeSlots = slots.dropLastWhile { it == null },
        leadingSlots = List(HOME_CELLS) { null },
        dock = dock.plus(List((MIN_DOCK_SLOTS - dock.size).coerceAtLeast(0)) { null }),
        folders = folders,
        widgetPlacements = placements,
        widgetRestores = restores,
        // Nova has none of these: what this phone has stays.
        appNames = emptyMap(), appIconStyles = emptyMap(), iconActions = emptyMap(),
    )
    return NovaLayout(state, leftOut)
}

/**
 * Reads the `favorites` table out of a `.novabackup`. Only `nova.db` is copied out of the zip, into Folio's cache, and it
 * is deleted again before this returns; nothing else in the file is read. The zip is held to a number of entries and
 * the database to a size, so a damaged or hostile file can't fill the phone.
 */
internal object NovaBackupReader {
    private const val MAX_ENTRIES = 256
    private const val MAX_DB_BYTES = 32L * 1024 * 1024
    /** Everything inflated on the way to `nova.db`, so a small file can't keep the reader busy unpacking gigabytes. */
    private const val MAX_SKIPPED_BYTES = 64L * 1024 * 1024
    private const val MAX_ROWS = 5_000
    /** Reading a few thousand rows takes milliseconds; anything still running after this is not a Nova backup. */
    private const val QUERY_LIMIT_MS = 5_000L
    const val NOT_A_NOVA_BACKUP = "Not a Nova Launcher backup"

    fun read(context: Context, uri: Uri): List<NovaItem> {
        val database = File(context.cacheDir, "nova-import-${java.util.UUID.randomUUID()}.db")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("The selected document could not be opened")
            var found = false
            ZipInputStream(input.buffered()).use { zip ->
                val buffer = ByteArray(64 * 1024)
                var entries = 0
                var skipped = 0L
                // Stops at nova.db: nothing after it is ever unpacked.
                while (!found) {
                    val entry = zip.nextEntry ?: break
                    require(++entries <= MAX_ENTRIES) { NOT_A_NOVA_BACKUP }
                    // Matched by its last name only; no path from the archive is ever used to write anything.
                    if (entry.isDirectory || entry.name.substringAfterLast('/') != "nova.db") {
                        // Read through here, counted, rather than by nextEntry, which would unpack it with no limit.
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            skipped += count
                            require(skipped <= MAX_SKIPPED_BYTES) { NOT_A_NOVA_BACKUP }
                        }
                        continue
                    }
                    database.outputStream().use { out ->
                        var total = 0L
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_DB_BYTES) { NOT_A_NOVA_BACKUP }
                            out.write(buffer, 0, count)
                        }
                    }
                    found = true
                }
            }
            require(found) { NOT_A_NOVA_BACKUP }
            return SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                // A table, not a view: a view is a query the file wrote, and one that never ends would hold the reader.
                db.rawQuery("SELECT type FROM sqlite_master WHERE name = 'favorites'", null).use { c ->
                    require(c.moveToFirst() && c.getString(0) == "table") { NOT_A_NOVA_BACKUP }
                }
                val cancel = android.os.CancellationSignal()
                val timer = java.util.Timer(true).apply { schedule(object : java.util.TimerTask() { override fun run() = cancel.cancel() }, QUERY_LIMIT_MS) }
                try { db.rawQuery("SELECT * FROM favorites LIMIT ${MAX_ROWS + 1}", null, cancel).use { cursor ->
                    require(cursor.count <= MAX_ROWS) { NOT_A_NOVA_BACKUP }
                    fun column(name: String) = cursor.getColumnIndex(name)
                    val id = column("_id"); val title = column("title"); val intent = column("intent"); val container = column("container")
                    val screen = column("screen"); val cellX = column("cellX"); val cellY = column("cellY"); val spanX = column("spanX")
                    val spanY = column("spanY"); val type = column("itemType"); val provider = column("appWidgetProvider"); val rank = column("rank")
                    require(id >= 0 && container >= 0 && type >= 0) { NOT_A_NOVA_BACKUP }
                    fun int(index: Int, default: Int = 0) = if (index < 0 || cursor.isNull(index)) default else cursor.getInt(index)
                    fun text(index: Int) = if (index < 0 || cursor.isNull(index)) null else cursor.getString(index)?.take(2_000)
                    buildList {
                        while (cursor.moveToNext()) add(NovaItem(cursor.getLong(id), text(title), text(intent), cursor.getLong(container),
                            int(screen), int(cellX), int(cellY), int(spanX, 1), int(spanY, 1), int(type, -1), text(provider), int(rank)))
                    }
                } } catch (_: android.os.OperationCanceledException) {
                    throw IllegalArgumentException(NOT_A_NOVA_BACKUP)
                } finally { timer.cancel() }
            }
        } finally {
            listOf("", "-journal", "-wal", "-shm").forEach { File(database.path + it).delete() }
        }
    }
}
