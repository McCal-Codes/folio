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
 * Lawnchair (14 and 15) is read the same way: its `.lawnchairbackup` is a plain zip whose `launcher.db` has the same
 * Launcher3 `favorites` table, beside `info.pb`, a screenshot and its settings, none of which Folio reads. Its smartspace
 * row only moves items down a row, which reading order ignores. Samsung's One UI Home, the Pixel Launcher and most others
 * keep their layout where no other app may read it, and Niagara, Kvaesitso and Smart Launcher use formats of their own.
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
    /** The profile's serial number on the phone Nova ran on; null when the backup has no such column. */
    val profileId: Long? = null,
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
internal const val MAX_LEFT_OUT_NAMES = 20

/** The layout a Nova backup describes, on this phone, and how many of its items had no place in Folio. */
/** [leftOutNames]: the names of up to [MAX_LEFT_OUT_NAMES] of the [leftOut] items, for the review to list. */
internal data class NovaLayout(val state: LauncherState, val leftOut: Int, val leftOutNames: List<String> = emptyList())

/** A saved intent, read the way Android writes it (`#Intent;...;end`, with its values encoded). */
private fun novaIntent(intent: String?): android.content.Intent? =
    intent?.let { runCatching { android.content.Intent.parseUri(it, 0) }.getOrNull() }

/** The app an item launches, from the component in its saved intent. */
internal fun novaComponent(intent: String?): ComponentName? =
    novaIntent(intent)?.component?.takeIf { it.packageName.isNotBlank() && it.className.isNotBlank() }

/** The app an item belongs to when its intent names only a package, or a component this phone may not have. */
internal fun novaPackage(intent: String?): String? =
    novaIntent(intent)?.let { it.component?.packageName ?: it.`package` }?.takeIf { it.isNotBlank() }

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
    val personal = current.apps.filter { !it.isWork && !it.isShortcut }
    val personalByComponent = personal.associateBy { it.component }
    val personalByPackage = personal.groupBy { it.component.packageName }
    val personalSerial = current.profiles.firstOrNull { it.isPersonal }?.userSerial ?: 0L
    val standIns = linkedMapOf<String, AppEntry>()
    var leftOut = 0
    val leftOutNames = mutableListOf<String>()
    /**
     * Counts [item] as left out, and keeps its name (Nova's title, or a widget's app) for the review to list; not for a
     * [duplicate], since that app is on Home already and naming it would read as if it were missing.
     */
    fun leaveOut(item: NovaItem, duplicate: Boolean = false) {
        leftOut++
        if (duplicate || leftOutNames.size >= MAX_LEFT_OUT_NAMES) return
        val provider = item.widgetProvider?.let(ComponentName::unflattenFromString)?.packageName
        val name = item.title?.let(::novaLabel)
            ?: provider?.let { pkg -> current.apps.firstOrNull { it.component.packageName == pkg && !it.isWork }?.label }
        if (name != null && name !in leftOutNames) leftOutNames += name
    }
    /** A work app, when Nova saved the item in a profile other than the personal one: that profile here, or else any work profile. */
    fun workApp(item: NovaItem, component: ComponentName?, pkg: String): AppEntry? {
        val serial = item.profileId?.takeIf { it != personalSerial && it != 0L } ?: return null
        val work = current.apps.filter { it.isWork && !it.isShortcut && (component?.let { c -> it.component == c } ?: (it.component.packageName == pkg)) }
        return work.firstOrNull { it.userSerial == serial } ?: work.firstOrNull()
    }
    fun appFor(item: NovaItem): String? {
        val component = novaComponent(item.intent)
        val pkg = component?.packageName ?: novaPackage(item.intent) ?: return null
        workApp(item, component, pkg)?.let { return it.id }
        component?.let { c -> personalByComponent[c]?.let { return it.id } }
        // The same app under another launcher activity (renamed in an update, or only its package saved): the one this phone lists.
        personalByPackage[pkg]?.singleOrNull()?.let { return it.id }
        val missing = component ?: return null
        val id = missing.flattenToString()
        return standIns.getOrPut(id) { standIn(missing, item.title?.takeIf { it.isNotBlank() }?.take(60) ?: missing.packageName) }.id
    }
    // One row per id, as in Nova's own table: a file with the same id twice can't place or count an item twice.
    val unique = items.distinctBy { it.id }
    val folderRows = unique.filter { it.itemType == NovaItemType.FOLDER }.associateBy { it.id }
    val folderChildren = unique.filter { it.container in folderRows.keys }.groupBy { it.container }
        .mapValues { (_, children) -> children.sortedWith(compareBy({ it.rank }, { it.cellY }, { it.cellX })) }

    // The dock first: Folio allows an app on Home and in the dock, but not in a folder and in the dock.
    val dock = mutableListOf<String>()
    val dockFolders = mutableListOf<NovaItem>()
    unique.filter { it.container == NOVA_DOCK }.sortedWith(compareBy({ it.screen }, { it.cellX }, { it.cellY })).forEach { item ->
        when (item.itemType) {
            NovaItemType.APP -> when (val id = appFor(item)) {
                null -> leaveOut(item)
                in dock -> leaveOut(item, duplicate = true)
                else -> if (dock.size < MAX_DOCK_SLOTS) dock += id else leaveOut(item)
            }
            // Folio's dock holds apps only, so a docked folder moves to the first page.
            NovaItemType.FOLDER -> dockFolders += item
            else -> leaveOut(item)
        }
    }

    // Every row a page shows: the two half-height widget rows on top, then the app rows.
    val rows = visibleHomeRows(current.homeAppRows)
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
    fun placeApp(id: String?, item: NovaItem) {
        if (id != null && id in used) { leaveOut(item, duplicate = true); return }
        if (id == null || !placeCell(id)) { leaveOut(item); return }
        used += id
    }
    fun placeFolder(item: NovaItem) {
        val found = folderChildren[item.id].orEmpty().mapNotNull { child ->
            if (child.itemType != NovaItemType.APP) { leaveOut(child); null } else appFor(child)?.let { child to it } ?: run { leaveOut(child); null }
        }
        // An app already on Home or in the dock stays where it is, and is counted like any other duplicate.
        val seen = mutableSetOf<String>()
        val kept = found.filter { (child, id) -> (id !in used && id !in dock && seen.add(id)).also { if (!it) leaveOut(child, duplicate = true) } }
        val apps = kept.map { it.second }
        when (apps.size) {
            0 -> if (found.isEmpty()) leaveOut(item)
            1 -> placeApp(apps.single(), kept.single().first)
            else -> {
                val folder = FolderEntry(newFolderId(), item.title?.trim()?.takeIf { it.isNotBlank() }?.take(60) ?: folderName, apps)
                if (placeCell(folder.id)) { folders += folder; used += apps } else leaveOut(item)
            }
        }
    }

    // Nova's own grid, so a widget keeps about the share of the page it had. Subgrid positioning doubles the numbers,
    // which this reads the same way.
    val home = unique.filter { it.container == NOVA_HOME }
    // In Long, and held to a sane grid, so a damaged row's huge numbers can't overflow into a negative size.
    val novaColumns = (home.maxOfOrNull { it.cellX.toLong() + it.spanX } ?: GRID_COLUMNS.toLong()).coerceIn(1, 1_000).toInt()
    val novaRows = (home.maxOfOrNull { it.cellY.toLong() + it.spanY } ?: rows.toLong()).coerceIn(1, 1_000).toInt()
    /** Folio's page in full-height rows: the two half-height rows on top count as one. */
    val fullRows = rows - 1
    /**
     * The first place with room for a widget [spanX] wide and [full] full rows tall, marked as taken: column, row and the
     * rows it covers. At the top it takes both half-height rows as its first row; it never starts between them.
     */
    fun claimWidget(spanX: Int, full: Int): Triple<Int, Int, Int>? {
        repeat(2) {
            for (row in 0 until rows) {
                if (row == 1) continue
                val spanY = if (row == 0) full + 1 else full
                for (column in 0 until GRID_COLUMNS) if (fits(column, row, spanX, spanY)) {
                    for (r in row until row + spanY) for (c in column until column + spanX) taken[r * GRID_COLUMNS + c] = true
                    return Triple(column, row, spanY)
                }
            }
            if (!newPage()) return null
        }
        return null
    }
    fun placeWidget(item: NovaItem) {
        val provider = item.widgetProvider?.let(ComponentName::unflattenFromString)
        if (item.itemType != NovaItemType.WIDGET || provider == null || placements.size >= MAX_NOVA_WIDGETS) { leaveOut(item); return }
        val spanX = Math.round(item.spanX.coerceIn(1, novaColumns).toFloat() * GRID_COLUMNS / novaColumns).coerceIn(1, GRID_COLUMNS)
        val full = Math.round(item.spanY.coerceIn(1, novaRows).toFloat() * fullRows / novaRows).coerceIn(1, fullRows)
        val (column, row, spanY) = claimWidget(spanX, full) ?: run { leaveOut(item); return }
        val slot = placements.size
        placements += WidgetPlacement(slot, NEEDS_BINDING_WIDGET, page, column, row, spanX, spanY)
        val title = current.apps.firstOrNull { it.component.packageName == provider.packageName && !it.isWork }?.label ?: provider.packageName
        restores += WidgetRestore(slot, provider.flattenToString(), personalSerial, title, personalLabel, false, null)
    }

    val pages = home.groupBy { it.screen }.toSortedMap()
    if (pages.isEmpty() && dockFolders.isNotEmpty()) pages[0] = emptyList()
    pages.entries.forEachIndexed { index, (_, pageItems) ->
        if (!newPage()) { pageItems.forEach(::leaveOut); return@forEachIndexed }
        // Widgets first on each page, so the apps fill in around them, then everything in Nova's reading order.
        val ordered = pageItems.sortedWith(compareBy({ it.itemType != NovaItemType.WIDGET && it.itemType != NovaItemType.CUSTOM_WIDGET }, { it.cellY }, { it.cellX }))
        ordered.forEach { item ->
            when (item.itemType) {
                NovaItemType.APP -> placeApp(appFor(item), item)
                NovaItemType.FOLDER -> placeFolder(item)
                NovaItemType.WIDGET, NovaItemType.CUSTOM_WIDGET -> placeWidget(item)
                else -> leaveOut(item)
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
    return NovaLayout(state, leftOut, leftOutNames.toList())
}

/** A name from a backup file, fit to show as one line of the review: no control or direction characters, at most 60 long. */
internal fun novaLabel(raw: String): String? =
    raw.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.trim().takeIf { it.isNotBlank() }?.take(60)

/**
 * Reads the `favorites` table out of a `.novabackup` or a `.lawnchairbackup`. Only the database (`nova.db` or Lawnchair's
 * `launcher.db`) is copied out of the zip, into Folio's cache, and it
 * is deleted again before this returns; nothing else in the file is read. The zip is held to a number of entries and
 * the database to a size, so a damaged or hostile file can't fill the phone.
 */
internal object NovaBackupReader {
    private val NOVA_COLUMNS = listOf("_id", "title", "intent", "container", "screen", "cellX", "cellY", "spanX", "spanY",
        "itemType", "appWidgetProvider", "rank", "profileId")
    private val NOVA_REQUIRED_COLUMNS = listOf("_id", "container", "itemType")
    /** Nova's `nova.db`, and Lawnchair's `launcher.db` (14 and 15), the same Launcher3 `favorites` table (25 Dec 2026). */
    private val LAUNCHER_DATABASES = setOf("nova.db", "launcher.db")
    private const val MAX_ENTRIES = 256
    private const val MAX_DB_BYTES = 32L * 1024 * 1024
    /** Everything inflated on the way to `nova.db`, so a small file can't keep the reader busy unpacking gigabytes. */
    private const val MAX_SKIPPED_BYTES = 64L * 1024 * 1024
    private const val MAX_ROWS = 5_000
    /** Reading a few thousand rows takes milliseconds; anything still running after this is not a Nova backup. */
    private const val QUERY_LIMIT_MS = 5_000L
    const val NOT_A_NOVA_BACKUP = "Not a Nova Launcher backup"
    private const val MAX_PAGES_LISTED = 1_000

    /**
     * Home pages in the order Nova showed them. Launcher3-style databases keep a page's id in `screen` and its place in a
     * `workspaceScreens` table; without that table, `screen` already is the place. A page the table doesn't list goes last.
     */
    private fun inPageOrder(db: SQLiteDatabase, items: List<NovaItem>, cancel: android.os.CancellationSignal): List<NovaItem> {
        val isTable = db.rawQuery("SELECT type FROM sqlite_master WHERE name = 'workspaceScreens'", null)
            .use { it.moveToFirst() && it.getString(0) == "table" }
        if (!isTable) return items
        val ranks = try {
            db.rawQuery("SELECT _id, screenRank FROM workspaceScreens LIMIT $MAX_PAGES_LISTED", null, cancel).use { c ->
                buildMap<Int, Int> { while (c.moveToNext()) if (!c.isNull(0) && !c.isNull(1)) put(c.getLong(0).toInt(), c.getInt(1)) }
            }
        } catch (_: android.database.SQLException) { return items } // a table without those columns: `screen` is the order
        if (ranks.isEmpty()) return items
        val after = (ranks.values.maxOrNull() ?: 0) + 1
        return items.map { item -> if (item.container != NOVA_HOME) item else item.copy(screen = ranks[item.screen] ?: (after + item.screen.coerceAtLeast(0))) }
    }

    fun read(context: Context, uri: Uri): List<NovaItem> {
        val database = File(context.cacheDir, "nova-import-${java.util.UUID.randomUUID()}.db")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("The selected document could not be opened")
            var found = false
            ZipInputStream(input.buffered()).use { zip ->
                val buffer = ByteArray(64 * 1024)
                var entries = 0
                var skipped = 0L
                // Stops at the database: nothing after it is ever unpacked.
                while (!found) {
                    val entry = zip.nextEntry ?: break
                    require(++entries <= MAX_ENTRIES) { NOT_A_NOVA_BACKUP }
                    // Matched by its last name only; no path from the archive is ever used to write anything.
                    if (entry.isDirectory || entry.name.substringAfterLast('/') !in LAUNCHER_DATABASES) {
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
                // Only the columns read here, so Launcher3's icon blobs and any column the file computes are never loaded.
                // The table's own names are only compared against Folio's list; the query is built from that list alone.
                val names = db.rawQuery("SELECT * FROM favorites LIMIT 0", null).use { it.columnNames.toList() }
                val present = NOVA_COLUMNS.filter { wanted -> names.any { it.equals(wanted, ignoreCase = true) } }
                require(present.containsAll(NOVA_REQUIRED_COLUMNS)) { NOT_A_NOVA_BACKUP }
                val cancel = android.os.CancellationSignal()
                val timer = java.util.Timer(true).apply { schedule(object : java.util.TimerTask() { override fun run() = cancel.cancel() }, QUERY_LIMIT_MS) }
                // SQL, not text anyone reads.
                val query = "SELECT ${present.joinToString { "\"$it\"" }} FROM favorites LIMIT ${MAX_ROWS + 1}" // english-only
                try { db.rawQuery(query, null, cancel).use { cursor ->
                    require(cursor.count <= MAX_ROWS) { NOT_A_NOVA_BACKUP }
                    fun column(name: String) = cursor.getColumnIndex(name)
                    val id = column("_id"); val title = column("title"); val intent = column("intent"); val container = column("container")
                    val screen = column("screen"); val cellX = column("cellX"); val cellY = column("cellY"); val spanX = column("spanX")
                    val spanY = column("spanY"); val type = column("itemType"); val provider = column("appWidgetProvider"); val rank = column("rank")
                    val profile = column("profileId")
                    require(id >= 0 && container >= 0 && type >= 0) { NOT_A_NOVA_BACKUP }
                    fun int(index: Int, default: Int = 0) = if (index < 0 || cursor.isNull(index)) default else cursor.getInt(index)
                    fun text(index: Int) = if (index < 0 || cursor.isNull(index)) null else cursor.getString(index)?.take(2_000)
                    buildList {
                        while (cursor.moveToNext()) add(NovaItem(cursor.getLong(id), text(title), text(intent), cursor.getLong(container),
                            int(screen), int(cellX), int(cellY), int(spanX, 1), int(spanY, 1), int(type, -1), text(provider), int(rank),
                            if (profile < 0 || cursor.isNull(profile)) null else cursor.getLong(profile)))
                    }
                }.let { items -> inPageOrder(db, items, cancel) } } catch (_: android.os.OperationCanceledException) {
                    throw IllegalArgumentException(NOT_A_NOVA_BACKUP)
                } finally { timer.cancel() }
            }
        } finally {
            listOf("", "-journal", "-wal", "-shm").forEach { File(database.path + it).delete() }
        }
    }
}
