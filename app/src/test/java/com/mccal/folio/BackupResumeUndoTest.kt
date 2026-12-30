package com.mccal.folio

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Backup and restore on the 0.7.0 checklist, on the JVM: a restore Folio was closed in the middle of is put back at the next
 * start, the restore's Undo takes it back off (once), and a backup step Folio was closed during resumes where it was. These
 * drive the real [BackupController] over a real [LauncherModel], as MainActivity builds them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupResumeUndoTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val pending get() = app.getSharedPreferences("layout_backup_pending", Context.MODE_PRIVATE)
    private val appearance get() = app.getSharedPreferences(SetupPrefs.APPEARANCE, Context.MODE_PRIVATE)
    // BackupController's own folders (JOURNAL_DIR, PAYLOAD_DIR), as the app writes them.
    private val journalDir get() = java.io.File(app.filesDir, "layout-restore-journal")
    private val payloadDir get() = java.io.File(app.filesDir, "layout-backup-pending")

    /** One start of Folio: the activity, Home's model and the controller, built the way MainActivity builds them. */
    private class Start(val activity: ComponentActivity, val model: LauncherModel, val backups: BackupController, val external: MutableList<Boolean>)

    private fun start(): Start {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        val model = LauncherModel(activity.application)
        val widgets = WidgetController(activity, model)
        val external = mutableListOf<Boolean>()
        val backups = BackupController(activity, model, widgets) { external += it }
        waitUntil("Home loads") { !model.state.value.loading }
        return Start(activity, model, backups, external)
    }

    /** The next start over the same Home: a new controller, which finds whatever the last one left on disk. */
    private fun nextStart(home: Start, external: MutableList<Boolean> = mutableListOf()) =
        BackupController(home.activity, home.model, WidgetController(home.activity, home.model)) { external += it }

    /**
     * BackupController's process-wide "a restore is running" flag (a private static). A put-back deletes the journal first and
     * clears the flag later on the main looper, so a wait that ends on the journal alone can leave the flag set for the next
     * test, whose resume check then skips the put-back (the CI flake on 24 Dec 2026, reproduced by setting it at the end of the
     * unreadable-journal test). Each test starts and ends with it clear, and put-back waits wait for it too.
     */
    private val restoreRunningField = BackupController::class.java.getDeclaredField("restoreRunning").apply { isAccessible = true }
    private fun restoreRunning() = restoreRunningField.getBoolean(null)

    /** Runs the main looper while background work (Dispatchers.IO and Default) finishes, until [done]. */
    private fun waitUntil(what: String, timeoutMs: Long = 15_000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            if (System.currentTimeMillis() > end) fail("Timed out waiting: $what")
            Thread.sleep(10)
        }
    }

    /** Lets whatever is queued run, for a check that something does NOT happen. */
    private fun settle() = repeat(30) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }

    /** Home's widgets by what and where they are: a restore gives them new slot numbers. */
    private fun widgets(state: LauncherState) =
        state.widgetPlacements.map { "${it.id}@${it.page}:${it.column},${it.row} ${it.spanX}x${it.spanY}" }.sorted()

    private val restoredWidgets = listOf("$CLOCK_WIDGET@0:0,0 4x2")

    /** What the backup brings: only the Clock, labels off, Reduce Motion on, and the dark theme. */
    private fun restoredFrom(state: LauncherState) = state.copy(
        widgetPlacements = listOf(WidgetPlacement(0, CLOCK_WIDGET, 0, 0, 0, 4, 2)), labels = false, reduceMotion = true)

    private fun backupOf(state: LauncherState) = encodeLayoutBackup(state, emptyList(), layoutBackupScope(app), packages = null,
        setup = encodeSetup(state, mapOf(SetupPrefs.APPEARANCE to mapOf("mode" to "dark")), backgroundChoice(app).save(), null, emptyList()))

    private fun journalOf(before: LauncherState) = encodeRestoreJournal(RestoreJournal(
        mapOf(SetupPrefs.APPEARANCE to mapOf("mode" to "light")), backgroundChoice(app).save(),
        hadPhoto = false, photoId = null, settings = encodeSetupState(before))).toString()

    private fun saveHome(state: LauncherState) {
        app.getSharedPreferences("launcher", 0).edit()
            .putString("state", encodeLauncherState(state).toString()).putBoolean("initialized", true).commit()
    }

    @Before fun seed() {
        restoreRunningField.setBoolean(null, false)
        // A saved Home (current schema, so it is saved again) with the default two widgets, labels on and Reduce Motion off.
        saveHome(LauncherState(loading = false))
        appearance.edit().putString("mode", "light").commit()
        // Static between tests in one sandbox: start each with no snapshots.
        LayoutHistory.clear(app)
    }

    /** And leave none behind: the next class in this sandbox (DamagedLayoutTest) counts the snapshots it sees. */
    @After fun leaveNoSnapshots() {
        LayoutHistory.clear(app)
        restoreRunningField.setBoolean(null, false)
    }

    /** What a restore does to the phone before its last step, then Folio is killed: the journal stays behind. */
    private fun interruptedRestore(home: Start): LauncherState {
        val before = home.model.state.value
        val preview = decodeLayoutBackup(backupOf(restoredFrom(before)), before.apps, before.profiles, layoutBackupScope(app))
        // The journal first (BackupController.writeJournal), then the layout with its settings, then the preferences.
        journalDir.mkdirs()
        java.io.File(journalDir, "journal.json").writeText(journalOf(before))
        assertTrue(home.model.applyImportedLayout(preview, before, preview.setup!!.state))
        appearance.edit().putString("mode", "dark").commit()
        assertEquals(restoredWidgets, widgets(home.model.state.value))
        assertTrue(home.model.state.value.reduceMotion)
        return before
    }

    // 1. A restore whose journal is left behind is put back on the next start.

    @Test fun `a restore Folio was closed in the middle of has its settings and preferences put back, and its journal goes`() {
        val home = start()
        interruptedRestore(home)
        val next = nextStart(home)
        next.restore()
        waitUntil("the put-back finishes") { next.errorMessage != null && !journalDir.exists() && !restoreRunning() }
        assertEquals(app.getString(R.string.restore_interrupted_put_back), next.errorMessage)
        waitUntil("the settings go back") { !home.model.state.value.reduceMotion }
        assertEquals("the theme preference from before", "light", appearance.getString("mode", null))
        // Labels go with the layout, not the settings: like the layout, they stay as the restore left them.
        assertFalse(home.model.state.value.labels)
        // By design the restored layout stays: Layout History is meant to hold the one from before (see the ignored test below).
        assertEquals(restoredWidgets, widgets(home.model.state.value))
        assertFalse("nothing is left for a third start", journalDir.exists())
    }

    @Test fun `with Layout History on, the Home from before an interrupted restore is in Layout History`() {
        saveHome(LauncherState(loading = false, layoutHistory = true))
        val home = start()
        assertTrue(home.model.state.value.layoutHistory)
        val before = interruptedRestore(home)
        nextStart(home).restore()
        waitUntil("the put-back finishes") { !journalDir.exists() && !restoreRunning() }
        assertTrue("Layout History has the Home from before", LayoutHistory.load(app).any { it.layout == before.layout })
    }

    @Test fun `with Layout History off, the Home from before an interrupted restore can still be got back`() {
        val home = start()
        assertFalse("Layout History is off by default", home.model.state.value.layoutHistory)
        val before = interruptedRestore(home)
        val next = nextStart(home)
        next.restore()
        waitUntil("the put-back finishes") { next.errorMessage != null && !journalDir.exists() && !restoreRunning() }
        // The message promises "Layout History has the one from before".
        assertEquals(app.getString(R.string.restore_interrupted_put_back), next.errorMessage)
        assertTrue("the Home from before is kept somewhere", LayoutHistory.load(app).any { it.layout == before.layout })
    }

    @Test fun `a journal that cannot be read is cleared and the message says nothing was put back`() {
        val home = start()
        journalDir.mkdirs()
        java.io.File(journalDir, "journal.json").writeText("{ not json")
        val next = nextStart(home)
        next.restore()
        waitUntil("the journal is dealt with") { next.errorMessage != null && !journalDir.exists() && !restoreRunning() }
        assertEquals(app.getString(R.string.restore_interrupted_not_put_back), next.errorMessage)
        assertEquals("light", appearance.getString("mode", null))
    }

    // 2. Stopped right after the journal was written, while the review was still pending.

    @Test fun `stopped just after the journal was written, the review is not opened again over the put-back`() {
        val home = start()
        // The phone as it was the moment the journal landed: the review still saved as pending, nothing else changed yet.
        payloadDir.mkdirs()
        java.io.File(payloadDir, "preview.json").writeText(backupOf(restoredFrom(home.model.state.value)))
        pending.edit().putString("operation", "preview").commit()
        journalDir.mkdirs()
        java.io.File(journalDir, "journal.json").writeText(journalOf(home.model.state.value))
        val external = mutableListOf<Boolean>()
        val next = nextStart(home, external)
        next.restore()
        waitUntil("the put-back finishes") { next.errorMessage != null && !journalDir.exists() && !restoreRunning() }
        settle()
        assertNull("no review over the put-back", next.preview)
        assertFalse(next.pickerPending)
        assertFalse("the restore can't be started a second time", next.applyImport())
        assertNull("the pending review is forgotten", pending.getString("operation", null))
        assertTrue("its saved copy is gone", payloadDir.listFiles().isNullOrEmpty())
        assertEquals(false, external.last())
        assertEquals(app.getString(R.string.restore_interrupted_put_back), next.errorMessage)
        assertEquals(listOf("$CLOCK_WIDGET@0:0,0 2x2", "$DATE_WIDGET@0:2,0 2x2"), widgets(home.model.state.value))
    }

    // 3. Undo after a completed restore.

    /** Opens [raw] in the review the way a restart does (a saved pending review), and waits for it. */
    private fun review(home: Start, raw: String) {
        payloadDir.mkdirs()
        java.io.File(payloadDir, "preview.json").writeText(raw)
        pending.edit().putString("operation", "preview").commit()
        home.backups.restore()
        waitUntil("the review opens") { home.backups.preview != null || home.backups.errorMessage != null }
        assertNull(home.backups.errorMessage)
    }

    @Test fun `Undo after a restore puts back the layout, settings and preferences, and a second Undo does nothing`() {
        val home = start()
        val before = home.model.state.value
        review(home, backupOf(restoredFrom(before)))
        assertTrue(home.backups.applyImport())
        waitUntil("the restore finishes") { home.backups.successMessage != null || home.backups.errorMessage != null }
        assertNull(home.backups.errorMessage)
        assertEquals(restoredWidgets, widgets(home.model.state.value))
        assertFalse(home.model.state.value.labels)
        assertTrue(home.model.state.value.reduceMotion)
        assertEquals("dark", appearance.getString("mode", null))
        waitUntil("the journal goes once the restore is over") { !journalDir.exists() }
        assertNull("the review is closed", pending.getString("operation", null))
        assertTrue(home.backups.canUndoRestore)

        home.backups.undoRestore()
        waitUntil("Undo finishes") { home.backups.successMessage == app.getString(R.string.restore_undone_everything) }
        assertEquals(widgets(before), widgets(home.model.state.value))
        assertEquals(before.layout.slots, home.model.state.value.layout.slots)
        assertEquals(before.labels, home.model.state.value.labels)
        assertFalse(home.model.state.value.reduceMotion)
        assertEquals("light", appearance.getString("mode", null))
        assertFalse("Undo is offered once", home.backups.canUndoRestore)

        val afterUndo = home.model.state.value
        home.backups.undoRestore()
        settle()
        assertEquals("a second Undo changes nothing", afterUndo, home.model.state.value)
        assertEquals(app.getString(R.string.restore_undone_everything), home.backups.successMessage)
        assertNull(home.backups.errorMessage)
    }

    @Test fun `Undo with nothing to undo, or after the message was dismissed, changes nothing`() {
        val home = start()
        val untouched = home.model.state.value
        home.backups.undoRestore()
        settle()
        assertEquals(untouched, home.model.state.value)
        assertNull(home.backups.successMessage)
        assertNull(home.backups.errorMessage)

        review(home, backupOf(restoredFrom(untouched)))
        assertTrue(home.backups.applyImport())
        waitUntil("the restore finishes") { home.backups.successMessage != null || home.backups.errorMessage != null }
        assertNull(home.backups.errorMessage)
        val restored = home.model.state.value
        home.backups.clearMessage()
        assertFalse(home.backups.canUndoRestore)
        home.backups.undoRestore()
        settle()
        assertEquals("the restore stays once its message is gone", widgets(restored), widgets(home.model.state.value))
        assertEquals("dark", appearance.getString("mode", null))
    }

    // 4. A backup step Folio was closed during resumes on the next start.

    @Test fun `a saved import with its file resumes reading it into the review`() {
        val home = start()
        val uri = Uri.parse("content://com.mccal.folio.test/backup.json")
        shadowOf(home.activity.contentResolver).registerInputStream(uri, backupOf(restoredFrom(home.model.state.value)).byteInputStream())
        pending.edit().putString("operation", "import").putString("uri", uri.toString()).commit()
        home.backups.restore()
        assertEquals(true, home.external.last())
        waitUntil("the review opens") { home.backups.preview != null || home.backups.errorMessage != null }
        assertNull(home.backups.errorMessage)
        assertFalse(home.backups.pickerPending)
        assertEquals("now a pending review", "preview", pending.getString("operation", null))
        assertNull("the file's address is no longer needed", pending.getString("uri", null))
        assertTrue("the review survives another restart", java.io.File(payloadDir, "preview.json").isFile)
    }

    @Test fun `a saved export with its file resumes writing the backup into it`() {
        val home = start()
        val uri = Uri.parse("content://com.mccal.folio.test/out.json")
        val out = java.io.ByteArrayOutputStream()
        shadowOf(home.activity.contentResolver).registerOutputStream(uri, out)
        payloadDir.mkdirs()
        java.io.File(payloadDir, "export.json").writeText("{\"saved\":true}")
        pending.edit().putString("operation", "export").putString("uri", uri.toString()).commit()
        home.backups.restore()
        waitUntil("the export finishes") { home.backups.successMessage != null || home.backups.errorMessage != null }
        assertNull(home.backups.errorMessage)
        assertEquals("{\"saved\":true}", out.toString(Charsets.UTF_8.name()))
        assertTrue(home.backups.successMessage!!.startsWith(app.getString(R.string.layout_backup_saved)))
        assertNull("the step is over", pending.getString("operation", null))
        assertTrue(payloadDir.listFiles().isNullOrEmpty())
        assertEquals(false, home.external.last())
    }

    @Test fun `a saved step with no file yet asks for the picker again`() {
        for ((operation, action) in listOf("export" to Intent.ACTION_CREATE_DOCUMENT, "import" to Intent.ACTION_OPEN_DOCUMENT,
                "nova" to Intent.ACTION_OPEN_DOCUMENT)) {
            val home = start()
            pending.edit().clear().putString("operation", operation).commit()
            home.backups.restore()
            assertTrue("$operation: the picker is pending", home.backups.pickerPending)
            assertTrue("$operation: other startup pages wait", home.backups.onScreen)
            assertEquals(true, home.external.last())
            assertNull(home.backups.preview)
            assertEquals("$operation: kept for the next start", operation, pending.getString("operation", null))
            assertTrue("$operation: the picker opens again", home.backups.resumePendingPicker())
            val intent = shadowOf(home.activity).nextStartedActivityForResult?.intent
            assertNotNull("$operation: a picker was started", intent)
            assertEquals(action, intent!!.action)
        }
    }

    @Test fun `with nothing saved, a start has no backup step`() {
        val home = start()
        pending.edit().clear().commit()
        home.backups.restore()
        assertFalse(home.backups.pickerPending)
        assertFalse(home.backups.onScreen)
        assertEquals(false, home.external.last())
        assertFalse(home.backups.resumePendingPicker())
    }
}
