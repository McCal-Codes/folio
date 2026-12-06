package com.mccal.folio

import android.appwidget.AppWidgetManager
import android.content.Context
import android.net.Uri
import android.os.UserManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.mccal.folio.market.PackageInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BackupController(
    private val activity: ComponentActivity,
    private val model: LauncherModel,
    private val widgets: WidgetController,
    private val onExternalResultChanged: (Boolean) -> Unit,
) {
    var preview by mutableStateOf<LayoutImportPreview?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var successMessage by mutableStateOf<String?>(null)
        private set
    var pickerPending by mutableStateOf(false)
        private set
    /** What the last full restore replaced, while its message is showing: Undo puts it back. */
    private var lastRestore by mutableStateOf<RestoreUndo?>(null)
    val canUndoRestore get() = lastRestore != null && successMessage != null

    private val store = activity.getSharedPreferences("layout_backup_pending", Context.MODE_PRIVATE)
    private val userManager = activity.getSystemService(UserManager::class.java)
    private val scope = layoutBackupScope(activity)
    // Built on first use, so a phone that never opens Settings never builds it.
    private val market by lazy { MarketSession(activity, ModelLauncher(model, activity)) }
    /** Whether this phone has the Market. A package it can't show is one nobody could turn off or remove. */
    private val marketOpen by lazy { runCatching { MarketAccess.isOpen(activity) }.getOrDefault(false) }
    // Observed, so what waits on [onScreen] (the build page) shows again once a backup step is over.
    private var operation by mutableStateOf<String?>(null)
    /**
     * A backup step owns the screen: a picker is open or about to come back, the review is up, or a restore's message
     * is waiting to be read. Other startup pages wait until it is over rather than open on top of it.
     */
    val onScreen get() = operation != null || pickerPending || preview != null || errorMessage != null || successMessage != null
    private var generation = 0
    private var importRaw: String? = null
    private val createDocument = activity.activityResultRegistry.register(
        "duo.backup.create", activity, ActivityResultContracts.CreateDocument("application/json")
    ) createCallback@{ uri ->
        if (operation != OP_EXPORT) return@createCallback
        if (uri == null) clearTransaction() else {
            store.edit().putString(KEY_URI, uri.toString()).apply()
            writeExport(uri, generation)
        }
    }
    private val openDocument = activity.activityResultRegistry.register(
        "duo.backup.open", activity, ActivityResultContracts.OpenDocument()
    ) openCallback@{ uri ->
        if (operation != OP_IMPORT) return@openCallback
        if (uri == null) clearTransaction() else {
            store.edit().putString(KEY_URI, uri.toString()).apply()
            readImport(uri, generation)
        }
    }

    private val openNova = activity.activityResultRegistry.register(
        "duo.backup.nova", activity, ActivityResultContracts.OpenDocument()
    ) novaCallback@{ uri ->
        if (operation != OP_NOVA) return@novaCallback
        if (uri == null) clearTransaction() else {
            store.edit().putString(KEY_URI, uri.toString()).apply()
            readNova(uri, generation)
        }
    }

    fun restore() {
        // A restore that Folio was closed in the middle of (killed, or the phone restarted) left its journal behind.
        val interrupted = !restoreRunning && journalFile().isFile
        if (interrupted) putBackInterruptedRestore()
        val saved = runCatching { store.getString(KEY_OPERATION, null) to store.getString(KEY_URI, null) }.getOrNull()
        operation = saved?.first
        // Stopped just after its journal was written, the same restore's review is still pending: it isn't opened again
        // over the put-back, where Restore would start a second restore on top of it.
        if (interrupted && operation == OP_PREVIEW) { clearTransaction(clearMessages = false); return }
        if (operation != null) onExternalResultChanged(true)
        if (operation == OP_PREVIEW) {
            // The backup under review can be 8 MB, so it is read off the main thread while Home starts.
            val token = generation
            activity.lifecycleScope.launch {
                val raw = withContext(Dispatchers.IO) { runCatching { payload(KEY_PREVIEW) }.getOrNull() }
                if (token != generation || operation != OP_PREVIEW) return@launch
                if (raw == null) clearTransaction() else { importRaw = raw; parsePreview(raw, persist = false) }
            }
        }
        else if (saved?.second != null && operation == OP_IMPORT) readImport(Uri.parse(saved.second), generation)
        else if (saved?.second != null && operation == OP_NOVA) readNova(Uri.parse(saved.second), generation)
        else if (saved?.second != null && operation == OP_EXPORT) writeExport(Uri.parse(saved.second), generation)
        else if (operation != null) {
            pickerPending = true
            onExternalResultChanged(true)
        } else onExternalResultChanged(false)
    }

    fun startExport(fileName: String = "folio-layout.json") {
        val state = model.stateForBackup() ?: run { errorMessage = damagedMessage(); return }
        activity.lifecycleScope.launch {
            // Off the main thread: with a photo, a backup is megabytes of text and may be built more than once.
            val raw = runCatching { withContext(Dispatchers.Default) { encodeBackup(state) } }.getOrElse {
                if (it is CancellationException) throw it
                errorMessage = failureMessage(it, R.string.layout_backup_could_not_be_prepared); return@launch
            }
            begin(OP_EXPORT)
            val kept = runCatching { withContext(Dispatchers.IO) { keepPayload(KEY_EXPORT, raw) } }
            kept.rethrowCancellation()
            kept.exceptionOrNull()?.let { errorMessage = failureMessage(it, R.string.layout_backup_could_not_be_prepared); clearTransaction(false); return@launch }
            try { createDocument.launch(fileName) }
            catch (error: Exception) { errorMessage = failureMessage(error, R.string.document_picker_unavailable); clearTransaction(false) }
        }
    }

    /** Saves a backup straight to Download/Folio, no picker. */
    fun saveToFolioFolder(name: String? = null) {
        val state = model.stateForBackup() ?: run { errorMessage = damagedMessage(); return }
        val name = FolioFiles.fileName(name, "folio-layout")
        activity.lifecycleScope.launch {
            val raw = runCatching { withContext(Dispatchers.Default) { encodeBackup(state) } }.getOrElse {
                if (it is CancellationException) throw it
                errorMessage = failureMessage(it, R.string.layout_backup_could_not_be_prepared); return@launch
            }
            val saved = withContext(Dispatchers.IO) { FolioFiles.save(activity, name, "application/json", raw.toByteArray())?.let { FolioFiles.displayName(activity, it) ?: name } }
            if (saved != null) successMessage = savedMessage(activity.getString(R.string.saved_to_as, FolioFiles.displayPath, saved))
            else errorMessage = activity.getString(R.string.layout_backup_could_not_be_saved)
        }
    }

    fun startImport() {
        begin(OP_IMPORT)
        try { openDocument.launch(arrayOf("application/json", "text/json", "text/plain")) }
        catch (error: Exception) { errorMessage = failureMessage(error, R.string.document_picker_unavailable); clearTransaction(false) }
    }

    /** Import from Nova Launcher: the person picks a `.novabackup`, which Android lists as any kind of file. */
    fun startNovaImport() {
        begin(OP_NOVA)
        try { openNova.launch(arrayOf("*/*")) }
        catch (error: Exception) { errorMessage = failureMessage(error, R.string.document_picker_unavailable); clearTransaction(false) }
    }

    fun applyImport(): Boolean {
        val raw = importRaw ?: return false
        val token = generation
        activity.lifecycleScope.launch {
            val state = model.state.first { !it.loading }
            appsNotListed()?.let { if (token == generation) { errorMessage = it; clearTransaction(clearMessages = false) }; return@launch }
            val result = runCatching { withContext(Dispatchers.Default) {
                val imported = decodeLayoutBackup(raw, state.apps, state.profiles, scope)
                // Everything a full restore touches is noted first, and its settings are tried on this Home, so a
                // problem refuses the whole restore before anything changes rather than halfway through it. Off the
                // main thread: it reads and decodes the photo.
                imported to imported.setup?.let { setup -> caught("Backup: checking settings") { checkSetup(setup, state); takeStores() } }
            } }
            result.rethrowCancellation()
            if (token != generation || operation != OP_PREVIEW) return@launch
            // Its file writes wait off the main thread, so a Home recreated meanwhile (a fold, dark mode) would otherwise
            // stop a restore between two of them. Once begun, it runs to its end or puts everything back.
            withContext(NonCancellable) { result.onSuccess { (imported, checked) ->
                val setup = imported.setup
                val stores = if (setup == null) null else checked!!.getOrElse {
                    errorMessage = failureMessage(it, R.string.this_layout_backup_is_no_longer_valid)
                    clearTransaction(clearMessages = false)
                    return@onSuccess
                }
                // The packages are put back around the layout, not after it: what a package replaced has to be the
                // layout it was applied over. `:market` owns that order, so the layout goes back inside its call.
                // The settings go on with the layout, in one change, onto a Home with no package on it.
                var changed = false
                var settingsFailed = false
                // Taken before the Market removes anything, so Undo and Layout History hold the Home the user had.
                val before = model.state.value
                // Over a damaged layout `before` is only the stand-in Home, with default settings: nothing to go back to.
                val recovering = model.layoutDamaged
                // What the Market had, when this restore will change it, so Undo can put the same packages back.
                val packagesBefore = if (marketOpen && imported.packages != null)
                    caught("Backup: noting Market packages for Undo") { market.exportPackagesForUndo() }.getOrNull() else null
                // What the restore will replace goes to disk first, so if Folio is closed part way, its next start puts the
                // settings, preferences and wallpaper back. Without that record nothing changes. Marked as running before
                // the record exists, so a Home recreated while it is written never takes it for one left by a stopped restore.
                restoreRunning = true
                if (stores != null) caught("Backup: noting what the restore replaces") {
                    writeJournal(before.takeIf { !recovering }, stores, photoReplaced = setup?.wallpaper == BackgroundChoice.PHOTO && setup?.photo != null,
                        coverReplaced = setup?.wallpaper == BackgroundChoice.PHOTO)
                }.onFailure {
                    // A photo copy written before the failure is someone's picture: it doesn't stay behind.
                    withContext(Dispatchers.IO) { clearJournal() }
                    restoreRunning = false
                    errorMessage = activity.getString(R.string.restore_settings_failed)
                    clearTransaction(clearMessages = false)
                    return@onSuccess
                }
                try {
                    // From here on the phone changes. A restart part way must not open the review again over a half-restored
                    // Home, where a second Restore would note that Home as the one from before.
                    store.edit().remove(KEY_OPERATION).commit()
                    val putLayoutBack = {
                        changed = caught("Backup: restoring settings with the layout") { model.applyImportedLayout(imported, before, setup?.state) }
                            .getOrElse {
                                settingsFailed = true
                                caught("Backup: restoring the layout alone") { model.applyImportedLayout(imported, before) }.getOrDefault(false)
                            }
                    }
                    val packages = if (marketOpen) imported.packages else null
                    val restored = caught("Backup: restoring Market packages") { market.restorePackages(packages, activity.getString(R.string.folio_couldn_t_put_this_package_back), putLayoutBack = putLayoutBack) }.getOrElse {
                        // The Market failing is no reason to lose the layout the user asked for.
                        if (!changed) putLayoutBack()
                        null
                    }
                    // Preferences, the wallpaper and sources follow the packages, so a package's own wallpaper doesn't
                    // cover the one the backup was made with.
                    val packagesChanged = packagesBefore.takeIf { restored != null }
                    // Whether a failed restore was taken back off whole; the message only says "left as they were" if so.
                    var rolledBack = true
                    val applied = if (setup == null || stores == null) null
                    // All or nothing: settings that would not go on take the layout and packages that went with them back off.
                    else if (settingsFailed) {
                        if (!recovering) rolledBack = caught("Backup: taking the restore back off") { putBack(before, null, packagesChanged) }
                            .getOrNull()?.complete(packagesChanged, changed) == true
                        null
                    }
                    else caught("Backup: restoring preferences, wallpaper and sources") { applyStores(setup) }.getOrElse {
                            rolledBack = caught("Backup: putting things back after a failed restore") {
                                if (recovering) { putStoresBack(stores); true } else putBack(before, stores, packagesChanged).complete(packagesChanged, changed)
                            }.getOrDefault(false)
                            null
                        }
                    if (setup != null && applied == null) {
                        // Over a damaged layout there is no Home to go back to, so the restored layout stays.
                        errorMessage = activity.getString(when {
                            recovering -> R.string.restore_settings_not_put_back
                            rolledBack -> R.string.restore_settings_failed
                            else -> R.string.restore_failed_not_put_back
                        })
                        clearTransaction(clearMessages = false)
                        return@onSuccess
                    }
                    // The packages went on over the restored settings and may have changed some (a theme sets icons and
                    // colors), so the backup's own settings go back on top, as they were when it was made.
                    if (applied != null && restored != null) setup?.let { model.settleRestoredSettings(it.state) }
                    successMessage = restoredMessage(changed, imported.packages, restored, applied, imported.setupFromNewerFolio)
                    // A backup with no settings (a Nova import, or one made before Folio saved them) gets an Undo for its layout
                    // and packages, so every restore can be taken back from its message.
                    lastRestore = when {
                        recovering -> null
                        applied != null && stores != null -> RestoreUndo(before, stores, applied.addedSources, packagesChanged)
                        setup == null && (changed || packagesChanged != null) -> RestoreUndo(before, null, emptyList(), packagesChanged)
                        else -> null
                    }
                    clearTransaction(clearMessages = false)
                } finally {
                    // The restore is over: done, or put back here. Either way there is nothing left for a next start to undo.
                    restoreRunning = false
                    if (stores != null) withContext(Dispatchers.IO) { clearJournal() }
                }
            }.onFailure { errorMessage = failureMessage(it, R.string.this_layout_backup_is_no_longer_valid) } }
        }
        return true
    }

    fun cancelImport() = clearTransaction()
    fun clearMessage() { errorMessage = null; successMessage = null; lastRestore = null }

    /** Undo on the restore's message: the layout, every setting, the theme, the wallpaper and the sources it added. */
    fun undoRestore() {
        val undo = lastRestore ?: return
        lastRestore = null
        activity.lifecycleScope.launch { withContext(NonCancellable) { undo(undo) } }
    }

    private suspend fun undo(undo: RestoreUndo) {
        var back = PutBack(packages = false, layout = false)
        caught("Backup: undoing a restore") {
            back = putBack(undo.before, undo.stores, undo.packagesBefore)
            if (undo.addedSources.isNotEmpty()) market.forgetRestoredSources(undo.addedSources)
        }.onSuccess {
            successMessage = activity.getString(when {
                // A restore without settings changed only Home and perhaps packages.
                undo.stores == null && !back.layout -> R.string.restore_undone_home_stays
                undo.stores == null && back.packages -> R.string.restore_undone_home_and_packages
                undo.stores == null -> R.string.restore_undone_home
                // Home changed after the restore (an app came or went), so Undo can't tell its layout apart from it.
                !back.layout -> R.string.restore_undone_layout_stays
                back.packages || undo.packagesBefore == null -> R.string.restore_undone_everything
                else -> R.string.restore_undone
            })
            errorMessage = null
        }
            .onFailure { successMessage = null; errorMessage = failureMessage(it, R.string.restore_undo_incomplete) }
    }

    private class PutBack(val packages: Boolean, val layout: Boolean) {
        /**
         * Everything went back: the layout when the restore had changed it ([layoutChanged]), and the packages too when
         * [packagesBefore] says the restore changed them.
         */
        fun complete(packagesBefore: String?, layoutChanged: Boolean = true) = (layout || !layoutChanged) && (packagesBefore == null || packages)
    }

    /**
     * Puts back what a restore changed: [packages] (the Market's list from before, or null when it didn't change them)
     * come off and go back on around the layout, as a restore does it, so what each replaced is the Home it was first
     * applied over and a wallpaper package brings its picture back; then the layout and settings; then [stores].
     * Returns what went back.
     */
    private suspend fun putBack(before: LauncherState, stores: Stores?, packages: String?): PutBack {
        var packagesBack = false
        var layoutBack = false
        if (packages != null) {
            var undone = false
            val layout = { undone = true; layoutBack = model.undoRestore(before) }
            packagesBack = caught("Backup: putting Market packages back") {
                // This phone's own list, taken just before the restore: its packages keep their sources and trust.
                market.restorePackages(packages, activity.getString(R.string.folio_couldn_t_put_this_package_back), fromThisPhone = true, putLayoutBack = layout)
            }.getOrNull() != null
            if (!undone) layout()
            // The packages went on over the settings put back; those settings win, as they were before the restore.
            if (packagesBack) model.settleRestoredSettings(encodeSetupState(before))
        } else layoutBack = model.undoRestore(before)
        stores?.let { putStoresBack(it) }
        return PutBack(packagesBack, layoutBack)
    }

    fun resumePendingPicker(): Boolean = when (operation) {
        OP_EXPORT -> runCatching { createDocument.launch("folio-layout.json") }.isSuccess
        OP_IMPORT -> runCatching { openDocument.launch(arrayOf("application/json", "text/json", "text/plain")) }.isSuccess
        OP_NOVA -> runCatching { openNova.launch(arrayOf("*/*")) }.isSuccess
        else -> false
    }

    /**
     * The backup, with this phone's packages when they fit. A wallpaper package carries its whole image, so one big one
     * pushed the file past 2 MB and no layout backup could be made at all; the layout alone is still worth saving.
     */
    private fun encodeBackup(state: LauncherState): String {
        val all = widgetDescriptors(state)
        val (portable, skipped) = withoutUnportableWidgets(state, all)
        skippedWidgets = skipped
        val descriptors = all.filter { d -> portable.widgetPlacements.any { it.slot == d.slot } }
        val packages = savedPackages()
        // Settings that can't be read still leave a layout worth saving, as before they were carried.
        val setup = caught("Backup: reading settings") { readSetup() }.getOrNull()
        fun encode(photo: Boolean, withPackages: Boolean) = encodeLayoutBackup(portable, descriptors, scope, packages.takeIf { withPackages },
            setup?.let { parts -> encodeSetup(state, parts.prefs, parts.wallpaper.takeIf { photo || !parts.hasPhoto },
                parts.photo.takeIf { photo }, parts.sources, parts.photoCover.takeIf { photo }) })
        // Largest first. The photo goes before the packages: a person can pick a photo again, but not what a package changed.
        // The cover photo travels with the main one, so one cap and one "left out" message cover both.
        val tries = listOf(true to true, false to true, true to false, false to false)
            .filter { (photo, withPackages) -> (!photo || setup?.hasPhoto == true) && (withPackages || packages != null) }
            .ifEmpty { listOf(false to false) }
        var failure: Throwable? = null
        for ((photo, withPackages) in tries) {
            val attempt = caught("Backup: saving (photo $photo, packages $withPackages)") { encode(photo, withPackages) }
            attempt.getOrNull()?.let { text -> photoLeftOut = setup?.hasPhoto == true && !photo; return text }
            if (failure == null) failure = attempt.exceptionOrNull()
        }
        throw failure ?: IllegalStateException("No backup could be made")
    }

    /** The parts of the setup section that live outside Home's saved state. Read with the backup, off the main thread. */
    private class SetupParts(val prefs: Map<String, Map<String, *>>, val wallpaper: String, val photo: ByteArray?, val sources: List<SetupSource>,
        val photoCover: ByteArray? = null) {
        val hasPhoto get() = photo != null || photoCover != null
    }

    private fun readSetup(): SetupParts {
        val prefs = SetupPrefs.STORES.associateWith { store ->
            activity.getSharedPreferences(store, Context.MODE_PRIVATE).all.filterKeys { SetupPrefs.allowed(store, it) }
        }
        val choice = backgroundChoice(activity)
        val photo = if (choice != BackgroundChoice.Photo) null
            else launcherPhotoFile(activity).takeIf { it.isFile && it.length() <= MAX_LAYOUT_BACKUP_BYTES }?.readBytes()
        val photoCover = if (choice != BackgroundChoice.Photo) null
            else launcherCoverPhotoFile(activity).takeIf { it.isFile && it.length() <= MAX_LAYOUT_BACKUP_BYTES }?.readBytes()
        val sources = if (marketOpen) caught("Backup: reading Market sources") { market.exportSources() }.getOrDefault(emptyList()) else emptyList()
        return SetupParts(prefs, choice.save(), photo, sources, photoCover)
    }

    /**
     * Refuses a setup section that would fail part way: a photo Android can't read, or settings this Home can't take.
     * Nothing is written; a throw here means the restore stops before it begins.
     */
    private fun checkSetup(setup: SetupSection, state: LauncherState) {
        listOfNotNull(setup.photo, setup.photoCover).forEach { bytes ->
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..BackgroundLibrary.MAX_ART_EDGE && bounds.outHeight in 1..BackgroundLibrary.MAX_ART_EDGE) { "Invalid photo" }
        }
        withRestoredSettings(state, setup.state, emptyMap())
    }

    /** Everything outside Home's saved state that a full restore changes, as it is now. */
    private class Stores(val prefs: Map<String, Map<String, Any?>>, val wallpaper: String, val photo: ByteArray?, val photoId: String?,
        val coverPhoto: ByteArray? = null, val coverPhotoId: String? = null)

    private class Applied(val addedSources: List<String>, val wallpaperMissing: Boolean, val wallpaperBack: Boolean)

    /**
     * [packagesBefore]: the Market's packages before the restore changed them, or null when it didn't touch them. [stores]
     * is null for a backup without settings, whose Undo puts back only Home and packages.
     */
    private class RestoreUndo(val before: LauncherState, val stores: Stores?, val addedSources: List<String>, val packagesBefore: String?)

    private fun takeStores(): Stores {
        val photoFile = launcherPhotoFile(activity)
        return Stores(SetupPrefs.STORES.associateWith { store ->
            activity.getSharedPreferences(store, Context.MODE_PRIVATE).all.filterKeys { SetupPrefs.allowed(store, it) }
        }, backgroundChoice(activity).save(), photoFile.takeIf { it.isFile }?.readBytes(),
            launcherBackgroundPreferences(activity).getString(PHOTO_ID, null),
            launcherCoverPhotoFile(activity).takeIf { it.isFile }?.readBytes(),
            launcherBackgroundPreferences(activity).getString(PHOTO_ID_COVER, null))
    }

    private suspend fun applyStores(setup: SetupSection): Applied {
        writePrefs(setup.prefs)
        val wallpaperMissing = when (val choice = setup.wallpaper) {
            null -> false
            BackgroundChoice.PHOTO -> {
                setup.photo?.let { writePhoto(it, "restored-" + java.util.UUID.randomUUID()) }
                // The backup's cover photo replaces this phone's, and a backup without one leaves none behind.
                if (setup.photoCover != null) writePhoto(setup.photoCover, "restored-" + java.util.UUID.randomUUID(), PhotoSlot.COVER)
                else removeCoverPhoto()
                false
            }
            else -> {
                val parsed = BackgroundChoice.parse(choice) { BackgroundLibrary.exists(activity, it) }
                // Art that came with a package the Market couldn't put back: the wallpaper stays as it is, and the message says so.
                if (choice.startsWith(BackgroundChoice.ART_PREFIX) && parsed !is BackgroundChoice.Art) true
                else { setBackgroundChoice(activity, parsed); false }
            }
        }
        val added = if (marketOpen) market.restoreSources(setup.sources) else emptyList()
        storesChanged()
        val wallpaperBack = !wallpaperMissing && setup.wallpaper != null && (setup.wallpaper != BackgroundChoice.PHOTO || setup.photo != null)
        return Applied(added, wallpaperMissing, wallpaperBack)
    }

    private suspend fun putStoresBack(stores: Stores) {
        try {
            writePrefs(stores.prefs)
            // Only when the restore replaced it: writing the same photo again needs its size in free space once more.
            val photoReplaced = launcherBackgroundPreferences(activity).getString(PHOTO_ID, null) != stores.photoId
            // The backup's photo is someone's picture: with no photo here before, it doesn't stay behind.
            if (stores.photo == null) withContext(Dispatchers.IO) { launcherPhotoFile(activity).delete() }
            else if (photoReplaced) writePhoto(stores.photo, stores.photoId ?: ("restored-" + java.util.UUID.randomUUID()))
            val coverReplaced = launcherBackgroundPreferences(activity).getString(PHOTO_ID_COVER, null) != stores.coverPhotoId
            if (stores.coverPhoto == null) removeCoverPhoto()
            else if (coverReplaced) writePhoto(stores.coverPhoto, stores.coverPhotoId ?: ("restored-" + java.util.UUID.randomUUID()), PhotoSlot.COVER)
            setBackgroundChoice(activity, BackgroundChoice.parse(stores.wallpaper) { BackgroundLibrary.exists(activity, it) })
        } finally {
            // Whatever did go back is shown, even when a later step failed.
            storesChanged()
        }
    }

    /** Replaces every allowlisted key in each file with [values]: a key the backup doesn't have goes back to its default. */
    private suspend fun writePrefs(values: Map<String, Map<String, Any?>>) = withContext(Dispatchers.IO) {
        SetupPrefs.STORES.forEach { store ->
            val prefs = activity.getSharedPreferences(store, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            prefs.all.keys.filter { SetupPrefs.allowed(store, it) }.forEach { editor.remove(it) }
            values[store].orEmpty().forEach { (key, value) ->
                if (!SetupPrefs.allowed(store, key)) return@forEach
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                    else -> Unit
                }
            }
            check(editor.commit()) { "Settings could not be saved" }
        }
    }

    /**
     * Puts a photo behind Home the way choosing one does, already framed: written beside the old one and moved into place,
     * so a failure leaves the old photo whole. A new id makes Home and the live wallpaper read it again.
     */
    private suspend fun writePhoto(bytes: ByteArray, id: String, slot: PhotoSlot = PhotoSlot.MAIN) = withContext(Dispatchers.IO) {
        val target = launcherPhotoFileFor(activity, slot)
        val temporary = java.io.File(activity.filesDir, "launcher-background.restore.tmp")
        try {
            temporary.writeBytes(bytes)
            java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } finally {
            // A write that ran out of room leaves no half photo taking up space.
            temporary.delete()
        }
        // The cover photo is only another file and id: whether a photo is behind Home at all stays the main photo's to say.
        if (slot == PhotoSlot.COVER) {
            check(launcherBackgroundPreferences(activity).edit().putString(PHOTO_ID_COVER, id).commit()) { "Wallpaper could not be saved" }
            return@withContext
        }
        check(launcherBackgroundPreferences(activity).edit().putBoolean(PHOTO_ENABLED, true).putString(PHOTO_ID, id).commit()) { "Wallpaper could not be saved" }
        setBackgroundChoice(activity, BackgroundChoice.Photo)
    }

    private suspend fun removeCoverPhoto() = withContext(Dispatchers.IO) {
        launcherCoverPhotoFile(activity).delete()
        launcherBackgroundPreferences(activity).edit().remove(PHOTO_ID_COVER).commit()
    }

    /** Tells what is on screen that its preferences changed underneath it. */
    private fun storesChanged() {
        PrivateRecording.reload(activity)
        IslandLayoutChanges.changed()
        AppearanceReload.revision.intValue++
        LauncherBackgroundCache.changed(null)
    }

    /** Set when the last backup had to leave the photo out to stay under the size limit; the saved message says so. */
    private var photoLeftOut = false

    /**
     * What the person is told when a backup step fails: a short translated sentence, never the exception's own text ("Failed
     * requirement", "Widget 3 is unavailable"). The raw text goes to Diagnostics, where it can be read and shared on purpose.
     */
    private fun failureMessage(error: Throwable, fallback: Int): String {
        caught("Backup: ${error::class.java.simpleName}: ${error.message}") { throw error }
        return activity.getString(when (backupFailureOf(error)) {
            BackupFailure.TOO_LARGE -> R.string.layout_backup_is_too_large
            BackupFailure.NEWER_VERSION -> R.string.layout_backup_is_from_a_newer_folio
            BackupFailure.OTHER -> fallback
        })
    }

    /** Widgets the last export left out because their app is missing; the success message says how many. */
    private var skippedWidgets = 0
    private fun savedMessage(base: String) = listOfNotNull(base,
        activity.resources.getQuantityString(R.plurals.backup_widgets_left_out, skippedWidgets, skippedWidgets).takeIf { skippedWidgets > 0 },
        activity.getString(R.string.backup_photo_left_out).takeIf { photoLeftOut }).joinToString(" ")

    /**
     * Why a backup can't be read over a damaged layout yet, or null when it can. The stand-in Home has no apps until a
     * refresh lists them, and a backup read before that would leave every app out.
     */
    private fun appsNotListed(): String? = if (!model.layoutDamaged || model.appsListed) null
        else activity.getString(if (model.listingApps) R.string.loading_apps else R.string.apps_could_not_be_loaded)

    /** Why no backup is made while the saved layout can't be read: the Home on screen is only a stand-in. */
    private fun damagedMessage() = listOf(R.string.layout_backup_could_not_be_prepared, R.string.saved_home_layout_could_not_be_read)
        .joinToString(" ") { activity.getString(it) }

    /** What this phone has installed from the Market, for the backup to carry. */
    private fun savedPackages(): String? = caught("Backup: reading Market packages") { market.exportPackages() }.getOrNull()

    /** What the user is told afterwards: the layout first, then whatever happened to the packages it carried. */
    private fun restoredMessage(changed: Boolean, packages: String?, restored: PackageInstaller.Restore?, applied: Applied?, setupFromNewerFolio: Boolean): String {
        val parts = mutableListOf(if (changed) activity.getString(R.string.layout_restored_widgets_are_ready_to_rec) else activity.getString(R.string.this_layout_is_already_active))
        // "Wallpaper" only when it really came back: not when its art isn't here or the photo was left out of the file.
        if (applied != null) parts += activity.getString(if (applied.wallpaperBack) R.string.restore_settings_are_back else R.string.restore_settings_and_theme_are_back)
        if (applied?.wallpaperMissing == true) parts += activity.getString(R.string.restore_wallpaper_not_here)
        applied?.addedSources?.size?.takeIf { it > 0 }?.let { parts += activity.resources.getQuantityString(R.plurals.restore_includes_sources, it, it) }
        if (setupFromNewerFolio) parts += activity.getString(R.string.restore_settings_from_newer_folio)
        when {
            packages == null -> Unit
            !marketOpen -> parts += activity.getString(R.string.its_packages_were_left_out)
            restored == null -> parts += activity.getString(R.string.folio_couldn_t_read_its_packages_so)
            else -> {
                val on = restored.on.size
                val off = restored.off.size + restored.failed.size
                if (on > 0) parts += activity.resources.getQuantityString(R.plurals.packages_are_back, on, on)
                if (off > 0) parts += activity.resources.getQuantityString(R.plurals.more_are_in_installed_turned_off, off, off)
            }
        }
        return parts.joinToString(" ")
    }

    private fun begin(value: String) {
        generation++
        preview = null; errorMessage = null; successMessage = null
        importRaw = null
        operation = value; pickerPending = true
        clearPayloads()
        store.edit().clear().putString(KEY_OPERATION, value).apply()
        onExternalResultChanged(true)
    }

    private fun writeExport(uri: Uri, token: Int) {
        activity.lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val raw = payload(KEY_EXPORT) ?: error("The export snapshot is unavailable")
                    activity.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(raw) }
                        ?: error("The selected document could not be opened")
                }
            }
            result.rethrowCancellation()
            if (token != generation || operation != OP_EXPORT) return@launch
            result.onSuccess { successMessage = savedMessage(activity.getString(R.string.layout_backup_saved)) }
                .onFailure { errorMessage = failureMessage(it, R.string.layout_backup_could_not_be_saved) }
            clearTransaction(clearMessages = false)
        }
    }

    private fun readImport(uri: Uri, token: Int) {
        activity.lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { readBounded(uri).also { keepPayload(KEY_PREVIEW, it) } } }
            result.rethrowCancellation()
            if (token != generation || operation != OP_IMPORT) return@launch
            result.onSuccess {
                operation = OP_PREVIEW; importRaw = it
                store.edit().putString(KEY_OPERATION, OP_PREVIEW).remove(KEY_URI).apply()
                parsePreview(it, persist = false)
            }
                .onFailure {
                    errorMessage = failureMessage(it, R.string.layout_backup_could_not_be_read)
                    clearTransaction(clearMessages = false)
                }
        }
    }

    /**
     * Reads a Nova backup into a Folio layout backup, then shows it like any other: the same review, checks, Restore and
     * Undo. Only this phone's apps and look go into it, and it is kept only while the review is open.
     */
    private fun readNova(uri: Uri, token: Int) {
        activity.lifecycleScope.launch {
            val state = model.state.first { !it.loading }
            appsNotListed()?.let { if (token == generation) { errorMessage = it; clearTransaction(clearMessages = false) }; return@launch }
            val result = runCatching { withContext(Dispatchers.IO) {
                val items = NovaBackupReader.read(activity, uri)
                val standInIcon = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                val nova = novaLayout(items, state, activity.getString(R.string.new_folder_name), activity.getString(R.string.personal)) { component, label -> AppEntry(component.flattenToString(), label, standInIcon) }
                org.json.JSONObject(encodeLayoutBackup(nova.state, emptyList(), scope))
                    .put("importedFrom", org.json.JSONObject().put("app", "nova").put("leftOut", nova.leftOut)
                        .put("leftOutNames", org.json.JSONArray(nova.leftOutNames))).toString(2)
                    .also { keepPayload(KEY_PREVIEW, it) }
            } }
            result.rethrowCancellation()
            if (token != generation || operation != OP_NOVA) return@launch
            result.onSuccess {
                operation = OP_PREVIEW; importRaw = it
                store.edit().putString(KEY_OPERATION, OP_PREVIEW).remove(KEY_URI).apply()
                parsePreview(it, persist = false)
            }.onFailure {
                caught("Backup: Nova import: ${it::class.java.simpleName}: ${it.message}") { throw it }
                // Only a file that was read and isn't a Nova backup is blamed; one Folio can no longer open (its
                // picker grant ended with the process) is said to be unreadable, as for a Folio backup.
                val notNova = it is IllegalArgumentException || it is android.database.sqlite.SQLiteException
                errorMessage = activity.getString(if (notNova) R.string.nova_backup_could_not_be_read else R.string.layout_backup_could_not_be_read)
                clearTransaction(clearMessages = false)
            }
        }
    }

    private fun parsePreview(raw: String, persist: Boolean) {
        val token = generation
        activity.lifecycleScope.launch {
            val state = model.state.first { !it.loading }
            appsNotListed()?.let { if (token == generation) { errorMessage = it; clearTransaction(clearMessages = false) }; return@launch }
            val result = runCatching { withContext(Dispatchers.Default) {
                val imported = decodeLayoutBackup(raw, state.apps, state.profiles, scope)
                // Only the Market can read what it wrote, so the count is filled in here rather than in the decoder,
                // and off the main thread with the rest of the reading.
                imported.copy(packageCount = if (marketOpen) caught("Backup: counting Market packages") { market.countPackages(imported.packages) }.getOrDefault(0) else 0,
                    // Only the sources a restore would add: none without the Market, and none this phone already has.
                    setup = imported.setup?.let { setup -> setup.copy(sources = if (!marketOpen) emptyList()
                        else caught("Backup: checking Market sources") { setup.sources.filterNot { market.sources.has(it.url) } }.getOrDefault(setup.sources)) })
            } }
            result.rethrowCancellation()
            result.onSuccess {
                if (token != generation || operation != OP_PREVIEW) return@onSuccess
                importRaw = raw
                preview = it; pickerPending = false; operation = OP_PREVIEW
                if (persist) { keepPayload(KEY_PREVIEW, raw); store.edit().putString(KEY_OPERATION, OP_PREVIEW).apply() }
                onExternalResultChanged(true)
            }.onFailure {
                if (token != generation) return@onFailure
                errorMessage = failureMessage(it, R.string.this_layout_backup_is_invalid)
                clearTransaction(clearMessages = false)
            }
        }
    }

    private fun readBounded(uri: Uri): String {
        val input = activity.contentResolver.openInputStream(uri) ?: error("The selected document could not be opened")
        return input.use {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_LAYOUT_BACKUP_BYTES) { BACKUP_TOO_LARGE }
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    private fun widgetDescriptors(state: LauncherState): List<BackupWidgetDescriptor> = state.widgetPlacements.mapNotNull { placement ->
        if (placement.id < 0) return@mapNotNull null
        // Its app is gone or Android unbound it: nothing to describe. The backup leaves it out and says so (withoutUnportableWidgets).
        val info = widgets.manager.getAppWidgetInfo(placement.id) ?: return@mapNotNull null
        BackupWidgetDescriptor(placement.slot, info.provider.flattenToString(), userManager.getSerialNumberForUser(info.profile),
            info.loadLabel(activity.packageManager).toString(), if (info.profile == android.os.Process.myUserHandle()) activity.getString(R.string.personal) else activity.getString(R.string.work),
            isWork = info.profile != android.os.Process.myUserHandle())
    }

    /**
     * The backup being saved or reviewed, kept as a file in Folio's own storage while a picker is open, so it survives
     * Folio being closed. It used to sit inside the preferences, which Android reads whole on the main thread; at up
     * to 8 MB (a backup with its photo) that would hold up the start.
     */
    private fun journalDir() = java.io.File(activity.filesDir, JOURNAL_DIR)
    private fun journalFile() = java.io.File(journalDir(), JOURNAL_FILE)
    private fun clearJournal() { journalDir().deleteRecursively() }

    /**
     * Notes on disk what a restore is about to replace: the allowlisted preferences, the wallpaper, the photo when the
     * restore will write another one, and [before]'s settings (null over a damaged layout, which has none of its own).
     * Written whole and then moved into place, so a half-written journal is never read.
     */
    private suspend fun writeJournal(before: LauncherState?, stores: Stores, photoReplaced: Boolean, coverReplaced: Boolean = false) = withContext(Dispatchers.IO) {
        val dir = journalDir().apply { deleteRecursively(); check(mkdirs()) { "No room for the restore journal" } }
        if (photoReplaced && stores.photo != null) java.io.File(dir, JOURNAL_PHOTO).writeBytes(stores.photo)
        if (coverReplaced && stores.coverPhoto != null) java.io.File(dir, JOURNAL_PHOTO_COVER).writeBytes(stores.coverPhoto)
        val journal = RestoreJournal(stores.prefs, stores.wallpaper, stores.photo != null, stores.photoId, before?.let(::encodeSetupState),
            stores.coverPhoto != null, stores.coverPhotoId)
        val temporary = java.io.File(dir, "$JOURNAL_FILE.tmp")
        temporary.writeText(encodeRestoreJournal(journal).toString())
        java.nio.file.Files.move(temporary.toPath(), journalFile().toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    /**
     * Puts back what a restore that never finished had replaced: preferences, wallpaper and settings. The restored layout
     * stays (Layout History has the one from before), and so do Market packages, which the Market keeps track of itself.
     */
    private fun putBackInterruptedRestore() {
        restoreRunning = true
        activity.lifecycleScope.launch { withContext(NonCancellable) {
            try {
                val read = withContext(Dispatchers.IO) { runCatching {
                    val journal = decodeRestoreJournal(org.json.JSONObject(journalFile().readText()))
                    // A photo the restore didn't replace is still the one in place.
                    val photo = if (!journal.hadPhoto) null
                        else java.io.File(journalDir(), JOURNAL_PHOTO).takeIf { it.isFile }?.readBytes() ?: launcherPhotoFile(activity).readBytes()
                    val cover = if (!journal.hadCoverPhoto) null
                        else java.io.File(journalDir(), JOURNAL_PHOTO_COVER).takeIf { it.isFile }?.readBytes() ?: launcherCoverPhotoFile(activity).readBytes()
                    Stores(journal.prefs, journal.wallpaper, photo, journal.photoId, cover, journal.coverPhotoId) to journal.settings
                } }
                read.rethrowCancellation()
                model.state.first { !it.loading }
                caught("Backup: putting back a restore that was stopped") {
                    val (stores, settings) = read.getOrThrow()
                    putStoresBack(stores)
                    settings?.let { model.settleRestoredSettings(it) }
                }.onSuccess { errorMessage = activity.getString(R.string.restore_interrupted_put_back) }
                    .onFailure { errorMessage = activity.getString(R.string.restore_interrupted_not_put_back) }
            } finally {
                withContext(Dispatchers.IO) { clearJournal() }
                restoreRunning = false
            }
        } }
    }

    private fun payloadFile(key: String) = java.io.File(java.io.File(activity.filesDir, PAYLOAD_DIR).apply { mkdirs() }, "$key.json")
    private fun keepPayload(key: String, text: String) = payloadFile(key).writeText(text)
    private fun payload(key: String): String? = payloadFile(key).takeIf { it.isFile }?.readText()
        // A pending backup saved inside the preferences by an earlier Folio.
        ?: store.getString(key, null)
    private fun clearPayloads() { java.io.File(activity.filesDir, PAYLOAD_DIR).listFiles()?.forEach { it.delete() } }

    private fun clearTransaction(clearMessages: Boolean = true) {
        generation++
        operation = null; pickerPending = false; preview = null
        importRaw = null
        store.edit().clear().apply()
        clearPayloads()
        onExternalResultChanged(false)
        if (clearMessages) clearMessage()
    }

    private fun Result<*>.rethrowCancellation() {
        exceptionOrNull()?.let { if (it is CancellationException) throw it }
    }

    companion object {
        private const val KEY_OPERATION = "operation"
        private const val KEY_PREVIEW = "preview"
        private const val KEY_EXPORT = "export"
        private const val PAYLOAD_DIR = "layout-backup-pending"
        private const val JOURNAL_DIR = "layout-restore-journal"
        private const val JOURNAL_FILE = "journal.json"
        private const val JOURNAL_PHOTO = "photo.jpg"
        private const val JOURNAL_PHOTO_COVER = "photo-cover.jpg"
        /**
         * A restore is running in this process. It outlives its activity (a fold or dark mode recreates it), and the
         * new activity must not take its journal for one left by a restore that was stopped.
         */
        @Volatile private var restoreRunning = false
        private const val KEY_URI = "uri"
        private const val OP_EXPORT = "export"
        private const val OP_IMPORT = "import"
        private const val OP_PREVIEW = "preview"
        private const val OP_NOVA = "nova"
        // The wallpaper's own keys in `launcher_background`, as LauncherBackgroundController writes them.
        private const val PHOTO_ENABLED = "photoEnabled"
        private const val PHOTO_ID = "photoId"

    }
}
