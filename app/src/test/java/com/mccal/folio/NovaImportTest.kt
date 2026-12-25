package com.mccal.folio

import android.content.ComponentName
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Import from Nova Launcher: what a Nova backup's rows become on Folio's Home, and how the file is read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NovaImportTest {
    private val icon: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private fun app(name: String) = AppEntry("com.example.$name/com.example.$name.Main", name.replaceFirstChar(Char::uppercase), icon)
    private val mail = app("mail"); private val phone = app("phone"); private val notes = app("notes"); private val photos = app("photos")
    private val chat = app("chat"); private val maps = app("maps")
    private val current = LauncherState(apps = listOf(mail, phone, notes, photos, chat, maps), loading = false, homeRows = 6)
    private val standIn = { component: ComponentName, label: String -> AppEntry(component.flattenToString(), label, icon) }

    private fun intent(name: String) = "#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;" +
        "launchFlags=0x10200000;component=com.example.$name/.Main;end"
    private fun appRow(id: Long, name: String, container: Long = -100, screen: Int = 0, x: Int = 0, y: Int = 0) =
        NovaItem(id, name, intent(name), container, screen, x, y, 1, 1, NovaItemType.APP)

    private val rows = listOf(
        // Page 1 (Nova screen 3) sorts after page 0 (screen 1), whatever order the rows come in.
        appRow(1, "maps", screen = 3),
        appRow(2, "mail", screen = 1, x = 1),
        NovaItem(3, "Work", null, -100, 1, 0, 0, 1, 1, NovaItemType.FOLDER),
        appRow(4, "notes", container = 3, x = 0), appRow(5, "photos", container = 3, x = 1),
        NovaItem(6, "Solo", null, -100, 1, 2, 0, 1, 1, NovaItemType.FOLDER),
        appRow(7, "chat", container = 6),
        appRow(8, "phone", container = -101, x = 0),
        appRow(9, "gone", container = -101, x = 2),
        NovaItem(10, "Weather", null, -100, 1, 0, 2, 5, 2, NovaItemType.WIDGET, widgetProvider = "com.example.weather/.Provider"),
        NovaItem(11, "Call Mom", "#Intent;action=android.intent.action.CALL;end", -100, 1, 3, 0, 1, 1, NovaItemType.SHORTCUT),
        appRow(12, "mail", screen = 3, x = 1), // the same app twice: Folio keeps the first
        appRow(13, "maps", container = -200), // a drawer group: not on Home
    )

    @Test fun `the component comes out of a saved intent`() {
        assertEquals(ComponentName("com.example.mail", "com.example.mail.Main"), novaComponent(intent("mail")))
        assertNull(novaComponent("#Intent;action=android.intent.action.VIEW;end"))
        assertNull(novaComponent(null))
    }

    @Test fun `pages, folders, the dock and widgets come across`() {
        val (state, leftOut, leftOutNames) = novaLayout(rows, current, "Folder", "Personal", standIn)
        val page0 = state.homeSlots.take(HOME_CELLS)
        val page1 = state.homeSlots.drop(HOME_CELLS).take(HOME_CELLS)
        assertEquals(1, state.folders.size)
        val folder = state.folders.single()
        assertEquals("Work", folder.title)
        assertEquals(listOf(notes.id, photos.id), folder.appIds)
        assertTrue(folder.id in page0)
        assertTrue("a one-app folder becomes that app", chat.id in page0)
        assertTrue(mail.id in page0)
        assertTrue(maps.id in page1)
        assertFalse("the duplicate stays out", page1.contains(mail.id))
        assertEquals(listOf(phone.id, "com.example.gone/com.example.gone.Main", null, null), state.dock)
        val widget = state.widgetPlacements.single()
        assertEquals(NEEDS_BINDING_WIDGET, widget.id)
        assertEquals(0, widget.page)
        assertEquals(GRID_COLUMNS, widget.spanX)
        assertEquals("com.example.weather/com.example.weather.Provider", state.widgetRestores.single().providerComponent)
        assertEquals("the shortcut and the duplicate", 2, leftOut)
        assertEquals("the review names the shortcut, not the app that is on Home anyway", listOf("Call Mom"), leftOutNames)
        // Apps never cover a widget's cells.
        val covered = widget.coveredIndices()
        assertTrue(covered.none { state.homeSlots.getOrNull(it) != null })
    }

    @Test fun `the result is a backup the review accepts and lists missing apps from`() {
        val (state, _) = novaLayout(rows, current, "Folder", "Personal", standIn)
        val raw = encodeLayoutBackup(state, emptyList(), "this-phone")
        val preview = decodeLayoutBackup(raw, current.apps, emptyList(), "this-phone")
        assertEquals(1, preview.missingApps.size)
        assertTrue(preview.missingApps.single().contains("gone"))
        assertEquals(1, preview.folderCount)
        assertEquals(1, preview.layout.widgetPlacements.count { it.id == NEEDS_BINDING_WIDGET })
        assertNull("a Nova import carries no Folio settings", preview.setup)
        // The review keeps this phone's own look.
        assertEquals(current.compact, preview.compact)
        assertEquals(current.expanded, preview.expanded)
        // What Import from Nova adds beside the layout: the review names what was left out, cleaned and capped.
        val named = JSONObject(raw).put("importedFrom", JSONObject().put("app", "nova").put("leftOut", 30)
            .put("leftOutNames", org.json.JSONArray(listOf("Call Mom", "Call\u202E Mom", 7) + List(40) { "Item $it" }))).toString()
        val namedPreview = decodeLayoutBackup(named, current.apps, emptyList(), "this-phone")
        assertEquals(30, namedPreview.leftOutOnImport)
        assertEquals("Call Mom", namedPreview.leftOutNamesOnImport.first())
        assertTrue(namedPreview.leftOutNamesOnImport.size <= MAX_LEFT_OUT_NAMES)
    }

    @Test fun `a folder of apps this phone doesn't have leaves its cell empty instead of refusing the file`() {
        val items = listOf(
            NovaItem(1, "Games", null, -100, 0, 0, 0, 1, 1, NovaItemType.FOLDER),
            appRow(2, "chess", container = 1), appRow(3, "darts", container = 1),
            appRow(4, "mail", x = 1),
        )
        val (state, _) = novaLayout(items, current, "Folder", "Personal", standIn)
        val preview = decodeLayoutBackup(encodeLayoutBackup(state, emptyList(), "this-phone"), current.apps, emptyList(), "this-phone")
        assertEquals(listOf(mail.id), preview.layout.slots.filterNotNull())
        assertTrue(preview.layout.folders.isEmpty())
        assertEquals(2, preview.missingApps.size)
    }

    @Test fun `more apps than a page holds spill onto the next page`() {
        // Every row Home shows is used, the two widget rows on top included.
        for (appRows in listOf(4, 6)) {
            val perPage = GRID_COLUMNS * visibleHomeRows(appRows)
            val many = (0 until perPage + 2).map { i -> appRow(100L + i, "app$i", x = i % 8, y = i / 8) }
            val apps = many.map { app(it.title!!) }
            val (state, leftOut) = novaLayout(many, current.copy(apps = apps, homeRows = appRows), "Folder", "Personal", standIn)
            assertEquals(0, leftOut)
            assertEquals("$appRows app rows", perPage, state.homeSlots.take(HOME_CELLS).count { it != null })
            assertEquals(2, state.homeSlots.drop(HOME_CELLS).count { it != null })
        }
    }

    @Test fun `a widget keeps its share of the page, counting both top rows as one`() {
        // Nova 5x5: a 4x2 clock is two of five rows; on Folio's 4 app rows (one top band and four rows) that is two full rows.
        val clock = NovaItem(1, "Clock", null, -100, 0, 0, 0, 4, 2, NovaItemType.WIDGET, widgetProvider = "com.example.clock/.Provider")
        val corner = appRow(2, "mail", x = 4, y = 4)
        val (state, _) = novaLayout(listOf(clock, corner), current.copy(homeRows = 4), "Folder", "Personal", standIn)
        val widget = state.widgetPlacements.single()
        assertEquals(0, widget.row)
        assertEquals("the top band and one app row", 3, widget.spanY)
        assertEquals(3, widget.spanX)
    }

    @Test fun `an encoded component, a package-only intent and a renamed activity still find the app`() {
        val alias = AppEntry("com.example.alias/com.example.alias.Main\$Alias", "Alias", icon)
        val phoneApps = current.apps + alias
        val items = listOf(
            NovaItem(1, "Alias", "#Intent;component=com.example.alias/.Main%24Alias;end", -100, 0, 0, 0, 1, 1, NovaItemType.APP),
            NovaItem(2, "Notes", "#Intent;action=android.intent.action.MAIN;package=com.example.notes;end", -100, 0, 1, 0, 1, 1, NovaItemType.APP),
            NovaItem(3, "Mail", "#Intent;component=com.example.mail/.OldLauncher;end", -100, 0, 2, 0, 1, 1, NovaItemType.APP),
        )
        val (state, leftOut) = novaLayout(items, current.copy(apps = phoneApps), "Folder", "Personal", standIn)
        assertEquals(0, leftOut)
        assertEquals(listOf(alias.id, notes.id, mail.id), state.homeSlots.filterNotNull())
        assertEquals("no stand-ins", phoneApps.size, state.apps.size)
    }

    @Test fun `a work app stays a work app`() {
        val workMail = AppEntry(profileAppId(mail.id, 10, 0), "Mail", icon, userSerial = 10, isWork = true)
        val items = listOf(
            NovaItem(1, "Mail", intent("mail"), -100, 0, 0, 0, 1, 1, NovaItemType.APP, profileId = 10),
            NovaItem(2, "Mail", intent("mail"), -100, 0, 1, 0, 1, 1, NovaItemType.APP, profileId = 0),
        )
        val (state, leftOut) = novaLayout(items, current.copy(apps = current.apps + workMail), "Folder", "Personal", standIn)
        assertEquals(0, leftOut)
        assertEquals(listOf(workMail.id, mail.id), state.homeSlots.filterNotNull())
    }

    @Test fun `folder contents that can't come across are counted`() {
        val items = listOf(
            NovaItem(1, "Mixed", null, -100, 0, 0, 0, 1, 1, NovaItemType.FOLDER),
            appRow(2, "notes", container = 1), appRow(3, "photos", container = 1),
            NovaItem(4, "Broken", "#Intent;action=android.intent.action.VIEW;end", 1, 0, 0, 0, 1, 1, NovaItemType.APP),
            appRow(5, "phone", container = 1), // also in the dock
            appRow(6, "phone", container = -101),
        )
        val (state, leftOut, leftOutNames) = novaLayout(items, current, "Folder", "Personal", standIn)
        assertEquals(listOf(notes.id, photos.id), state.folders.single().appIds)
        assertEquals("the broken item and the docked app", 2, leftOut)
        assertEquals(listOf("Broken"), leftOutNames)
    }

    @Test fun `nova's page order wins over its page ids`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = File(context.cacheDir, "ranked-nova.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(db, null).use { sql ->
            sql.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, " +
                "cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER, itemType INTEGER)")
            sql.execSQL("CREATE TABLE workspaceScreens (_id INTEGER PRIMARY KEY, screenRank INTEGER)")
            sql.execSQL("INSERT INTO workspaceScreens VALUES (7, 1), (9, 0)")
            listOf(appRow(1, "mail", screen = 7), appRow(2, "maps", screen = 9), appRow(3, "phone", container = -101, screen = 7)).forEach { row ->
                sql.insert("favorites", null, ContentValues().apply {
                    put("_id", row.id); put("title", row.title); put("intent", row.intent); put("container", row.container); put("screen", row.screen)
                    put("cellX", row.cellX); put("cellY", row.cellY); put("spanX", row.spanX); put("spanY", row.spanY); put("itemType", row.itemType)
                })
            }
        }
        val zip = File(context.cacheDir, "ranked.novabackup")
        ZipOutputStream(zip.outputStream()).use { out -> out.putNextEntry(ZipEntry("nova.db")); out.write(db.readBytes()); out.closeEntry() }
        val read = NovaBackupReader.read(context, Uri.fromFile(zip))
        assertEquals(mapOf(1L to 1, 2L to 0, 3L to 7), read.associate { it.id to it.screen })
        val (state, _) = novaLayout(read, current, "Folder", "Personal", standIn)
        assertEquals(maps.id, state.homeSlots.take(HOME_CELLS).filterNotNull().single())
        assertEquals(mail.id, state.homeSlots.drop(HOME_CELLS).filterNotNull().single())
    }

    @Test fun `a lawnchair backup is read from its launcher database, past its other entries`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = File(context.cacheDir, "fixture-launcher.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(db, null).use { sql ->
            sql.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, " +
                "cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER, itemType INTEGER, appWidgetProvider TEXT, profileId INTEGER)")
            rows.forEach { row -> sql.insert("favorites", null, ContentValues().apply {
                put("_id", row.id); put("title", row.title); put("intent", row.intent); put("container", row.container); put("screen", row.screen)
                put("cellX", row.cellX); put("cellY", row.cellY); put("spanX", row.spanX); put("spanY", row.spanY); put("itemType", row.itemType)
                put("appWidgetProvider", row.widgetProvider); put("profileId", 0)
            }) }
        }
        val zip = File(context.cacheDir, "fixture.lawnchairbackup")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("info.pb")); out.write(byteArrayOf(8, 1)); out.closeEntry()
            out.putNextEntry(ZipEntry("screenshot.png")); out.write(ByteArray(2048)); out.closeEntry()
            out.putNextEntry(ZipEntry("launcher.db")); out.write(db.readBytes()); out.closeEntry()
        }
        db.delete()
        // Lawnchair writes the owner's profile id, 0, where Nova writes none.
        assertEquals(rows.map { it.copy(rank = 0, profileId = 0) }, NovaBackupReader.read(context, Uri.fromFile(zip)))
    }

    @Test fun `a nova backup file is read and its database is deleted afterwards`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = File(context.cacheDir, "fixture-nova.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(db, null).use { sql ->
            sql.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, " +
                "cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER, itemType INTEGER, appWidgetProvider TEXT, icon BLOB)")
            rows.forEach { row -> sql.insert("favorites", null, ContentValues().apply {
                // Launcher3's icon column, which the reader never selects.
                put("icon", ByteArray(4096) { it.toByte() })
                put("_id", row.id); put("title", row.title); put("intent", row.intent); put("container", row.container); put("screen", row.screen)
                put("cellX", row.cellX); put("cellY", row.cellY); put("spanX", row.spanX); put("spanY", row.spanY); put("itemType", row.itemType)
                put("appWidgetProvider", row.widgetProvider)
            }) }
        }
        val zip = File(context.cacheDir, "fixture.novabackup")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("nova.xml")); out.write("<map/>".toByteArray()); out.closeEntry()
            out.putNextEntry(ZipEntry("nova.db")); out.write(db.readBytes()); out.closeEntry()
        }
        db.delete()
        val read = NovaBackupReader.read(context, Uri.fromFile(zip))
        assertEquals(rows.map { it.copy(rank = 0) }, read)
        assertTrue("the copied database is gone", context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("nova-import-") })
    }

    @Test fun `a huge entry before nova db is refused instead of unpacked`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val bomb = File(context.cacheDir, "bomb.novabackup")
        ZipOutputStream(bomb.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("nova.xml"))
            val zeros = ByteArray(1024 * 1024)
            repeat(70) { out.write(zeros) } // 70 MB of nothing, a few hundred KB packed
            out.closeEntry()
            out.putNextEntry(ZipEntry("nova.db")); out.write(1); out.closeEntry()
        }
        assertTrue("the test file itself stays small", bomb.length() < 1024 * 1024)
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(bomb)) }
    }

    @Test fun `favorites as a view instead of a table is refused`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = File(context.cacheDir, "view-nova.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(db, null).use { sql ->
            sql.execSQL("CREATE TABLE real_rows (_id INTEGER PRIMARY KEY, container INTEGER, itemType INTEGER)")
            sql.execSQL("CREATE VIEW favorites AS SELECT * FROM real_rows")
        }
        val zip = File(context.cacheDir, "view.novabackup")
        ZipOutputStream(zip.outputStream()).use { out -> out.putNextEntry(ZipEntry("nova.db")); out.write(db.readBytes()); out.closeEntry() }
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(zip)) }
    }

    @Test fun `names from the file are shown as one plain line`() {
        assertEquals("Mail", novaLabel("\u202EMa\nil\u0000 "))
        assertEquals(null, novaLabel(" \u200B\t"))
        assertEquals(60, novaLabel("x".repeat(500))?.length)
    }

    @Test fun `a file that is not a nova backup is refused`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val notZip = File(context.cacheDir, "not.novabackup").apply { writeText(JSONObject().put("version", 3).toString()) }
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(notZip)) }
        val noDb = File(context.cacheDir, "empty.novabackup")
        ZipOutputStream(noDb.outputStream()).use { out -> out.putNextEntry(ZipEntry("nova.xml")); out.write(1); out.closeEntry() }
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(noDb)) }
    }
}
