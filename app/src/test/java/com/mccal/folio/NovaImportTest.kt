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
        val (state, leftOut) = novaLayout(rows, current, "Folder", "Personal", standIn)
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
    }

    @Test fun `more apps than a page holds spill onto the next page`() {
        val many = (0 until GRID_COLUMNS * 6 + 2).map { i -> appRow(100L + i, "app$i", x = i % 8, y = i / 8) }
        val apps = many.map { app(it.title!!) }
        val (state, leftOut) = novaLayout(many, current.copy(apps = apps), "Folder", "Personal", standIn)
        assertEquals(0, leftOut)
        assertEquals(GRID_COLUMNS * 6, state.homeSlots.take(HOME_CELLS).count { it != null })
        assertEquals(2, state.homeSlots.drop(HOME_CELLS).count { it != null })
    }

    @Test fun `a nova backup file is read and its database is deleted afterwards`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = File(context.cacheDir, "fixture-nova.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(db, null).use { sql ->
            sql.execSQL("CREATE TABLE favorites (_id INTEGER PRIMARY KEY, title TEXT, intent TEXT, container INTEGER, screen INTEGER, " +
                "cellX INTEGER, cellY INTEGER, spanX INTEGER, spanY INTEGER, itemType INTEGER, appWidgetProvider TEXT)")
            rows.forEach { row -> sql.insert("favorites", null, ContentValues().apply {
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

    @Test fun `a file that is not a nova backup is refused`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val notZip = File(context.cacheDir, "not.novabackup").apply { writeText(JSONObject().put("version", 3).toString()) }
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(notZip)) }
        val noDb = File(context.cacheDir, "empty.novabackup")
        ZipOutputStream(noDb.outputStream()).use { out -> out.putNextEntry(ZipEntry("nova.xml")); out.write(1); out.closeEntry() }
        assertThrows(IllegalArgumentException::class.java) { NovaBackupReader.read(context, Uri.fromFile(noDb)) }
    }
}
