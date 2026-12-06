package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

private const val BACKGROUND_PREFS = "launcher_background"
private const val BACKGROUND_ENABLED = "photoEnabled"
private const val BACKGROUND_ID = "photoId"
private const val BACKGROUND_FILE = "launcher-background.jpg"
private const val BACKGROUND_COVER_FILE = "launcher-background-cover.jpg"
/** The switch for a separate cover photo, and the identity of that photo: the cover's own `photoId`. */
internal const val PHOTO_COVER_SEPARATE = "photoCoverSeparate"
internal const val PHOTO_ID_COVER = "photoIdCover"
private const val MAX_BACKGROUND_EDGE = 2048

internal object LauncherBackgroundCache {
    @Volatile var bitmap: Bitmap? = null
    @Volatile var identity: String? = null
    /**
     * Whether Home is on the cover screen right now (what [fitsRegularHomeLayout] says it is not). MainActivity sets it at start and on every
     * fold, so which photo is "the" photo is decided in one place for every reader. Only matters with a separate cover photo.
     */
    @Volatile var onCover = false
    val revision = mutableIntStateOf(0)
    private val listeners = mutableSetOf<() -> Unit>()

    fun changed(bitmap: Bitmap?, identity: String? = null) {
        this.bitmap = bitmap
        this.identity = identity
        revision.intValue++
        listeners.toList().forEach { it() }
    }

    /**
     * Home moved to another screen. Readers are only asked to look again when there is a [separate] cover photo to change to:
     * with the switch off a fold changes nothing here, as before the switch existed.
     */
    fun showing(onCover: Boolean, separate: Boolean) {
        if (this.onCover == onCover) return
        this.onCover = onCover
        if (separate) refresh()
    }

    /** Asks every reader to look again at which photo is current, without dropping the one on screen. */
    fun refresh() {
        revision.intValue++
        listeners.toList().forEach { it() }
    }
    fun listen(listener: () -> Unit) { listeners += listener }
    fun forget(listener: () -> Unit) { listeners -= listener }
}

/** The one photo the user picked. Written by [LauncherBackgroundController] and nothing else. */
internal fun launcherPhotoFile(context: Context) = File(context.filesDir, BACKGROUND_FILE)

/** The photo kept for the cover screen, only used while [photoCoverSeparate] is on. */
internal fun launcherCoverPhotoFile(context: Context) = File(context.filesDir, BACKGROUND_COVER_FILE)

internal enum class PhotoSlot { MAIN, COVER }

/** Which photo Home shows: the cover's own when the switch is on, Home is on the cover and one was saved; otherwise the main one. */
internal fun photoSlotToShow(separate: Boolean, onCover: Boolean, coverExists: Boolean) =
    if (separate && onCover && coverExists) PhotoSlot.COVER else PhotoSlot.MAIN

/**
 * Which photo a new pick replaces: the one for the screen Home is on, when the switch is on. The first photo is always the
 * main one, wherever it is picked: the unfolded screen has nothing else to show, and the cover falls back to it.
 */
internal fun photoSlotToWrite(separate: Boolean, onCover: Boolean, mainExists: Boolean) =
    if (separate && onCover && mainExists) PhotoSlot.COVER else PhotoSlot.MAIN

internal fun photoCoverSeparate(context: Context) =
    launcherBackgroundPreferences(context).getBoolean(PHOTO_COVER_SEPARATE, false)

internal fun launcherPhotoFileFor(context: Context, slot: PhotoSlot) =
    if (slot == PhotoSlot.COVER) launcherCoverPhotoFile(context) else launcherPhotoFile(context)

internal fun launcherPhotoSlot(context: Context) =
    photoSlotToShow(photoCoverSeparate(context), LauncherBackgroundCache.onCover, launcherCoverPhotoFile(context).isFile)

/** The photo file behind Home right now, for the screen Home is on. With the switch off it is always [launcherPhotoFile]. */
internal fun launcherShownPhotoFile(context: Context) = launcherPhotoFileFor(context, launcherPhotoSlot(context))

/**
 * The file behind Home right now, whichever kind of picture it is.
 *
 * Callers that want "the background" want this. Callers that want the picked photo specifically, which means the
 * picker staging a new one and the code that clears it, want [launcherPhotoFile].
 */
internal fun launcherBackgroundFile(context: Context): File = when (val choice = backgroundChoice(context)) {
    BackgroundChoice.None -> launcherPhotoFile(context)
    BackgroundChoice.Photo -> launcherShownPhotoFile(context)
    is BackgroundChoice.Art -> BackgroundLibrary.artFile(context, choice.id)
}
internal fun launcherBackgroundPreferences(context: Context) =
    context.getSharedPreferences(BACKGROUND_PREFS, Context.MODE_PRIVATE)
internal fun launcherBackgroundEnabled(context: Context) = when (val choice = backgroundChoice(context)) {
    BackgroundChoice.None -> false
    BackgroundChoice.Photo -> launcherShownPhotoFile(context).isFile
    is BackgroundChoice.Art -> BackgroundLibrary.exists(context, choice.id)
}
/**
 * What the cached bitmap is a picture of, so a stale copy is never mistaken for the current one.
 *
 * A photo's identity is the id written when it was committed, which changes every time one is picked, even if the
 * new photo happens to be the same size as the old. A piece of art is identified by itself: the id names the file
 * and the file does not change under it, so switching art and switching back reuses the decode rather than
 * discarding it.
 */
internal fun launcherBackgroundIdentity(context: Context): String? {
    if (!launcherBackgroundEnabled(context)) return null
    return when (val choice = backgroundChoice(context)) {
        BackgroundChoice.None -> null
        is BackgroundChoice.Art -> choice.save() + artTweaksIdentity(context, choice.id)
        BackgroundChoice.Photo -> if (launcherPhotoSlot(context) == PhotoSlot.COVER)
            launcherBackgroundPreferences(context).getString(PHOTO_ID_COVER, null) ?: "legacy-cover-${launcherCoverPhotoFile(context).lastModified()}"
        else launcherBackgroundPreferences(context).getString(BACKGROUND_ID, null)
            ?: "legacy-${launcherPhotoFile(context).lastModified()}"
    }
}

/**
 * The background image, decoded once and shared.
 *
 * **Why the decode publishes what it decoded.** Three places want this picture on a cold start: Home, the wallpaper
 * preview in Settings, and [DuneWallpaperService] drawing the live wallpaper. They are one process, so they should
 * be looking at one bitmap. This used to return the cached copy on a hit but hand back a private copy on a miss
 * without ever filling the cache, so a cold start decoded the same file two or three times over and held every
 * copy. At the size a background is stored today that is roughly 12 MiB each, and it is the reason the stored
 * resolution cannot go up until this is fixed.
 *
 * The publish is guarded rather than unconditional: a decode takes long enough that the user may have picked a new
 * photo, or cleared it, while this one was running. [LauncherBackgroundCache.revision] moving, or the saved
 * identity no longer matching the one this decode was for, both mean the result is already stale, so it is returned
 * to the caller that asked for it but not installed as the shared copy.
 */
internal fun loadLauncherBackground(context: Context): Bitmap? {
    if (!launcherBackgroundEnabled(context)) return null
    val file = launcherBackgroundFile(context)
    val identity = launcherBackgroundIdentity(context)
    LauncherBackgroundCache.bitmap?.let {
        if (!it.isRecycled && LauncherBackgroundCache.identity == identity) return it
    }
    val startingRevision = LauncherBackgroundCache.revision.intValue
    val decoded = decodeBackground(context, file) ?: return null
    if (LauncherBackgroundCache.revision.intValue == startingRevision &&
        launcherBackgroundIdentity(context) == identity
    ) LauncherBackgroundCache.changed(decoded, identity)
    return decoded
}

/**
 * Reads the picture, from wherever this one lives.
 *
 * Art that shipped with Folio is an asset inside the APK and has no path on the filesystem, so it cannot go through
 * [BitmapFactory.decodeFile] the way a photo or an installed piece does. Everything after this point is the same
 * bitmap either way, which is the whole reason art and photos share one path.
 */
private fun decodeBackground(context: Context, file: File): Bitmap? {
    val choice = backgroundChoice(context)
    // A piece Folio drew, with colors the person changed: drawn from its recipe with those colors, not read from the file.
    if (choice is BackgroundChoice.Art) tweakedArtBitmap(context, choice.id, TWEAKED_HOME_PX)?.let { return it }
    if (choice is BackgroundChoice.Art && BackgroundLibrary.isBuiltIn(choice.id)) {
        return runCatching {
            context.assets.open(BackgroundLibrary.assetPath(choice.id)).use(BitmapFactory::decodeStream)
        }.getOrNull() ?: null.also { Diagnostics.backgroundUnreadable(choice) }
    }
    // Sampled rather than trusted: an installed picture is checked for size when it goes on, and this keeps a file
    // that got past that from being decoded at a size Android then refuses to draw.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val sample = BackgroundLibrary.sampleSize(bounds.outWidth, bounds.outHeight)
    if (sample > 1) Diagnostics.backgroundSampled(choice, bounds.outWidth, bounds.outHeight, sample)
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: null.also { Diagnostics.backgroundUnreadable(choice, bounds.outWidth, bounds.outHeight) }
}

internal fun cachedLauncherBackground(context: Context): Bitmap? {
    val identity = launcherBackgroundIdentity(context)
    return LauncherBackgroundCache.bitmap?.takeIf {
        identity != null && !it.isRecycled && LauncherBackgroundCache.identity == identity
    }
}

class LauncherBackgroundController(
    private val activity: ComponentActivity,
    private val onExternalResultChanged: (Boolean) -> Unit,
) : DefaultLifecycleObserver {
    var photoSelected by mutableStateOf(launcherBackgroundEnabled(activity))
        private set
    var loading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var successMessage by mutableStateOf<String?>(null)
        private set
    var pickerPending by mutableStateOf(false)
        private set
    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var previewPending by mutableStateOf(false)
        private set

    /**
     * A piece of art tapped in the picker but not yet set. Art and photos apply the same way now: a tap stages, the
     * preview at the top of the page shows the candidate under Home's real chrome, and Set is what writes the choice.
     * Every well-regarded picker previews before it applies and none applies on tap (iOS, AOSP, One UI), and this
     * was the outlier. Not saved: leaving the page drops it, which is what Cancel does too.
     *
     * The controller owns the candidate, as it already owns the staged photo, so "what is being tried" has one owner
     * the way "what is chosen" does (STA-1, STA-2); the picker reads it and sends taps. Transient, not saveable: it
     * describes a gesture in progress, not a setting (STA-3).
     */
    internal var pendingArt by mutableStateOf<BackgroundChoice.Art?>(null)
        private set
    var pendingArtBitmap by mutableStateOf<Bitmap?>(null)
        private set

    /**
     * The staged art decoded to the screen's size, for the full-screen preview (FeatureGate.WALLPAPER_PREVIEW) only: the grid's
     * thumbnail is 420 px wide and would be soft there. Decoded off the main thread after [pendingArtBitmap], dropped (and recycled,
     * as nothing else holds it) on Cancel and Set so it does not stay in memory. Null until it arrives; the preview shows the
     * thumbnail meanwhile.
     */
    var pendingArtPreviewBitmap by mutableStateOf<Bitmap?>(null)
        private set

    // Not recycled: the preview may still be drawing it for the frame in which it closes, and a recycled bitmap crashes the draw.
    // Nothing else holds it, so letting go of the reference is what frees it.
    private fun dropPreviewBitmap() { pendingArtPreviewBitmap = null }

    /**
     * The color changes being tried on the staged piece, when it is one Folio drew (see WallpaperRecipe.kt). It starts as what
     * is already saved for that piece, moves with the sliders in the preview, and is only written by Set. Cancel drops it.
     */
    internal var pendingTweaks by mutableStateOf(WallpaperTweaks.NONE)
        private set
    private var tweakJob: kotlinx.coroutines.Job? = null

    private class LivePattern(val id: String, val pattern: HillsPattern)
    private var livePattern: LivePattern? = null

    /**
     * A slider moved. One worker keeps the picture up with the sliders: it draws a quick copy of the newest colors, shows it, and
     * looks again, so the picture updates as often as a copy can be drawn and never falls behind by more than one. (It used to start
     * over on every move, and a copy that takes longer to draw than the gap between two moves was then thrown away every time, so the
     * picture only changed when the finger paused.) Once the sliders rest a moment it draws the full-screen copy, which fades in over
     * the quick one and is dropped part way if a slider moves again.
     */
    internal fun tweakPending(next: WallpaperTweaks) {
        val art = pendingArt ?: return
        if (!WallpaperRecipes.isCustomizable(art.id)) return
        pendingTweaks = next
        if (tweakJob?.isActive == true) return
        val metrics = activity.resources.displayMetrics
        tweakJob = activity.lifecycleScope.launch {
            var shown: WallpaperTweaks? = null
            while (true) {
                val staged = pendingArt ?: return@launch
                val want = pendingTweaks
                if (want != shown) {
                    val quick = withContext(Dispatchers.Default) {
                        // The shape of the piece is worked out once; each move after that only mixes the colors through it.
                        val cached = livePattern?.takeIf { it.id == staged.id }
                        val pattern = cached?.pattern ?: WallpaperRecipes.of(staged.id)?.let { HillsPattern.build(it, TWEAKED_LIVE_PX) }
                            ?.also { livePattern = LivePattern(staged.id, it) }
                        pattern?.render(want)
                    } ?: return@launch
                    if (pendingArt != staged) return@launch
                    shown = want
                    pendingArtBitmap = quick
                    dropPreviewBitmap()
                    continue
                }
                // Rested on these colors: wait for another move, and only if none comes draw the sharp copy.
                val moved = kotlinx.coroutines.withTimeoutOrNull(TWEAK_SETTLE_MS) {
                    androidx.compose.runtime.snapshotFlow { pendingTweaks }.first { it != want }
                }
                if (moved != null) continue
                val sharp = withContext(Dispatchers.Default) {
                    renderTweaked(staged.id, want, maxOf(metrics.widthPixels, metrics.heightPixels)) { isActive && pendingTweaks == want }
                } ?: continue
                if (pendingArt == staged && pendingTweaks == want) pendingArtPreviewBitmap = sharp
                return@launch
            }
        }
    }

    /**
     * True for the moment after a Set, and only then: the page offers "Also set as phone wallpaper" once, behind
     * Android's own preview, because that action cannot be undone and Folio's can. Cleared by the next stage, cancel,
     * reset or offer taken.
     */
    var justSet by mutableStateOf(false)
        private set

    fun stageArt(id: String) {
        revertOnCancel = null
        // A photo mid-preview and a piece of art cannot both be the candidate.
        if (previewPending) cancelPreview()
        justSet = false
        tweakJob?.cancel()
        pendingArt = BackgroundChoice.Art(id)
        pendingTweaks = artTweaks(activity, id)
        pendingArtBitmap = null
        val wanted = pendingArt
        // These two decode with the colors saved before this tap. If a slider has moved by the time one arrives, it is stale and would
        // paint over the newer picture the sliders made, so it is let go.
        val startTweaks = pendingTweaks
        activity.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { backgroundThumbnail(activity.applicationContext, id) }
            if (pendingArt == wanted && pendingTweaks == startTweaks) pendingArtBitmap = bitmap
        }
        dropPreviewBitmap()
        if (FeatureGate.WALLPAPER_PREVIEW.isOpen(activity)) {
            val metrics = activity.resources.displayMetrics
            activity.lifecycleScope.launch {
                val big = withContext(Dispatchers.IO) { backgroundPreviewBitmap(activity.applicationContext, id, metrics.widthPixels, metrics.heightPixels) }
                // A newer tap, Cancel or Set while this decoded: the picture is nobody's, so it is let go.
                if (pendingArt == wanted && pendingTweaks == startTweaks) { dropPreviewBitmap(); pendingArtPreviewBitmap = big } else big?.recycle()
            }
        }
    }

    fun setPendingArt() {
        val art = pendingArt ?: return
        tweakJob?.cancel()
        livePattern = null
        setArtTweaks(activity, art.id, pendingTweaks)
        setBackgroundChoice(activity, art)
        Diagnostics.backgroundSet(art)
        pendingTweaks = WallpaperTweaks.NONE
        // Drop the decoded picture rather than decoding the new one here: whatever draws next asks for it, on its
        // own thread, through the one loader.
        LauncherBackgroundCache.changed(null)
        pendingArt = null
        pendingArtBitmap = null
        dropPreviewBitmap()
        photoSelected = launcherBackgroundEnabled(activity)
        errorMessage = null; successMessage = null
        justSet = true
    }

    /**
     * Puts the photo already saved back behind Home, after an artwork was chosen over it. The photo file stays when
     * art is chosen, so this needs no picker: "Choose a different photo" is the way to replace it.
     */
    fun useSavedPhoto() {
        if (!launcherShownPhotoFile(activity).isFile) return choosePhoto()
        if (previewPending) cancelPreview()
        cancelPendingArt()
        setBackgroundChoice(activity, BackgroundChoice.Photo)
        Diagnostics.backgroundSet(BackgroundChoice.Photo)
        LauncherBackgroundCache.changed(null)
        photoSelected = true
        errorMessage = null
        successMessage = activity.getString(R.string.launcher_background_updated)
        justSet = true
    }

    fun cancelPendingArt() {
        tweakJob?.cancel()
        livePattern = null
        pendingTweaks = WallpaperTweaks.NONE
        pendingArt = null
        pendingArtBitmap = null
        dropPreviewBitmap()
    }

    fun offerTaken() { justSet = false }
    private var generation = 0
    private var preview: StagedBackground? = null
    private val prefs = launcherBackgroundPreferences(activity)
    private val picker = activity.activityResultRegistry.register(
        "duo.background.pick", activity, ActivityResultContracts.PickVisualMedia()
    ) callback@{ uri ->
        if (!pickerPending) return@callback
        if (uri == null) clearPickerPending() else beginPreview(uri, pendingOperation())
    }

    init {
        activity.lifecycle.addObserver(this)
        val previewPhase = previewPhase()
        val persistedPreviewFile = if (previewPhase == PHASE_READY) previewFile() else null
        cleanupStagedFiles(persistedPreviewFile)
        val pendingUri = runCatching { prefs.getString(PENDING_URI, null) }.getOrNull()
        pickerPending = runCatching { prefs.getBoolean(PICKER_PENDING, false) }.getOrDefault(false)
        val operation = pendingOperation()
        releaseStalePreviewGrant(if (previewPhase == PHASE_DECODING) operation else null)
        if (pickerPending && pendingUri != null && operation != null) {
            // Compatibility with controllers that were recreated after receiving a picker URI
            // but before separating picker and preview state.
            beginPreview(Uri.parse(pendingUri), operation)
        } else if (previewPhase == PHASE_DECODING) {
            pickerPending = false
            previewPending = true
            loading = true
            onExternalResultChanged(false)
            if (pendingUri != null && operation != null) decode(Uri.parse(pendingUri), operation)
            else failPreviewRestore(activity.getString(R.string.the_pending_photo_selection_could_not_be))
        } else if (previewPhase == PHASE_READY) {
            pickerPending = false
            previewPending = true
            loading = true
            onExternalResultChanged(false)
            prefs.edit().remove(PENDING_URI).apply()
            if (operation != null && persistedPreviewFile?.isFile == true) {
                restorePreview(persistedPreviewFile, operation)
            } else failPreviewRestore(activity.getString(R.string.the_pending_photo_preview_could_not_be_r))
        } else if (pickerPending) {
            onExternalResultChanged(true)
        } else onExternalResultChanged(false)
        if (photoSelected && LauncherBackgroundCache.bitmap == null) activity.lifecycleScope.launch {
            val startingRevision = LauncherBackgroundCache.revision.intValue
            val loaded = withContext(Dispatchers.IO) { loadLauncherBackground(activity.applicationContext) }
            if (loaded != null && startingRevision == LauncherBackgroundCache.revision.intValue &&
                launcherBackgroundEnabled(activity)) LauncherBackgroundCache.changed(loaded, launcherBackgroundIdentity(activity))
        }
    }

    /**
     * Runs if a shared photo is cancelled or cannot be read, to put back the wallpaper choice that showing its preview
     * changed. Cleared by anything that moves on: a Set, another photo, art, or Reset.
     */
    private var revertOnCancel: (() -> Unit)? = null

    /**
     * A photo shared to Folio, staged exactly as a picked one: the page's preview shows it and Set writes it. The caller
     * says how to undo the switch to Folio's own background it made to show the preview (null when already there).
     */
    fun stageSharedPhoto(uri: Uri, revert: (() -> Unit)?) {
        cancelPendingArt()
        justSet = false
        discardPreview()
        releasePreviewGrant()
        cleanupStagedFiles()
        generation++; pickerPending = false; loading = false; errorMessage = null; successMessage = null
        if (revert != null) revertOnCancel = revert
        val operation = UUID.randomUUID().toString()
        prefs.edit().putString(PENDING_OPERATION, operation).remove(PICKER_PENDING).remove(PENDING_URI)
            .remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
        beginPreview(uri, operation)
    }

    private fun revertSharedChoice() { revertOnCancel?.also { revertOnCancel = null }?.invoke() }

    fun choosePhoto() = choosePhotoWith(null)

    /** [revert]: how to put back the background choice the caller switched away from, if the picker or the framing is cancelled. */
    fun choosePhotoWith(revert: (() -> Unit)?) {
        revertOnCancel = revert
        cancelPendingArt()
        justSet = false
        discardPreview()
        releasePreviewGrant()
        cleanupStagedFiles()
        generation++; pickerPending = true; loading = false; errorMessage = null; successMessage = null
        prefs.edit().putBoolean(PICKER_PENDING, true).putString(PENDING_OPERATION, UUID.randomUUID().toString())
            .remove(PENDING_URI).remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
        onExternalResultChanged(true)
        try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        catch (error: Exception) {
            Diagnostics.caught("Wallpaper: opening the photo picker", error)
            errorMessage = error.message ?: activity.getString(R.string.the_photo_picker_is_unavailable)
            clearPickerPending()
        }
    }

    fun reset() {
        revertOnCancel = null
        generation++; pickerPending = false; loading = false
        discardPreview()
        releasePreviewGrant()
        // A Compose or wallpaper-service canvas may still be drawing the old bitmap.
        LauncherBackgroundCache.changed(null)
        launcherPhotoFile(activity).delete()
        launcherCoverPhotoFile(activity).delete()
        // Clearing the photo clears the background: a piece of art is chosen in the picker, not fallen back to.
        setBackgroundChoice(activity, BackgroundChoice.None)
        Diagnostics.backgroundSet(BackgroundChoice.None)
        prefs.edit().putBoolean(BACKGROUND_ENABLED, false).remove(BACKGROUND_ID).remove(PHOTO_ID_COVER).remove(PICKER_PENDING).remove(PENDING_URI)
            .remove(PENDING_OPERATION).remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
        photoSelected = false; errorMessage = null; successMessage = activity.getString(R.string.no_background_behind_home)
        onExternalResultChanged(false)
        cleanupStagedFiles()
    }

    /**
     * The switch for a separate cover photo. Nothing is copied or deleted: off goes back to the main photo, and the cover
     * photo stays saved for when it is turned on again.
     */
    fun setSeparateCoverPhoto(on: Boolean) {
        prefs.edit().putBoolean(PHOTO_COVER_SEPARATE, on).apply()
        photoSelected = launcherBackgroundEnabled(activity)
        LauncherBackgroundCache.refresh()
    }

    fun clearMessage() { errorMessage = null; successMessage = null }

    fun cancelPendingSelection() {
        if (!pickerPending) return
        generation++; loading = false; clearPickerPending()
    }

    /** [crop]: the part of the staged photo the person framed (pinch and drag); null keeps the whole picture. */
    internal fun applyPreview(crop: PhotoCrop? = null, adjust: PhotoAdjust = PhotoAdjust.NONE) {
        val staged = preview ?: return
        if (!previewPending || pendingOperation() != staged.operation ||
            previewFile()?.absolutePath != staged.file.absolutePath) return
        var framed: Bitmap? = null
        // The screen Home is on when Set is tapped, read once so the file and its id agree.
        val slot = photoSlotToWrite(photoCoverSeparate(activity), LauncherBackgroundCache.onCover, launcherPhotoFile(activity).isFile)
        caught("Wallpaper: setting the photo") {
            // Blur or dim with no framing still saves the whole picture, adjusted.
            val region = crop?.takeIf { it.fitsIn(staged.bitmap.width, staged.bitmap.height) }
                ?: PhotoCrop(0, 0, staged.bitmap.width, staged.bitmap.height).takeIf { !adjust.isNone }
            framed = region?.let { staged.frame(it, adjust) }
            staged.commit(launcherPhotoFileFor(activity, slot))
        }
            .onSuccess {
                releasePreviewGrant(staged.operation)
                setBackgroundChoice(activity, BackgroundChoice.Photo)
                Diagnostics.backgroundSet(BackgroundChoice.Photo)
                prefs.edit().putBoolean(BACKGROUND_ENABLED, true)
                    .putString(if (slot == PhotoSlot.COVER) PHOTO_ID_COVER else BACKGROUND_ID, staged.operation)
                    .remove(PENDING_URI).remove(PENDING_OPERATION).remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
                preview = null
                previewBitmap = null
                previewPending = false
                loading = false
                revertOnCancel = null
                LauncherBackgroundCache.changed(framed ?: staged.bitmap, staged.operation)
                photoSelected = true
                justSet = true
                errorMessage = null
                successMessage = activity.getString(R.string.launcher_background_updated)
                cleanupStagedFiles()
            }
            .onFailure { errorMessage = it.message ?: activity.getString(R.string.that_photo_could_not_be_saved) }
    }

    fun cancelPreview() {
        if (!previewPending) return
        generation++
        loading = false
        discardPreview()
        clearPreviewPersistence()
        errorMessage = null
        successMessage = null
        cleanupStagedFiles()
        revertSharedChoice()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        generation++
        preview?.releaseBitmap()
        preview = null
        previewBitmap = null
        activity.lifecycle.removeObserver(this)
    }

    private fun beginPreview(uri: Uri, operation: String?) {
        if (operation == null) {
            errorMessage = activity.getString(R.string.the_pending_photo_selection_could_not_be)
            clearPickerPending()
            return
        }
        pickerPending = false
        previewPending = true
        loading = true
        val statePersisted = prefs.edit().remove(PICKER_PENDING).putString(PENDING_URI, uri.toString())
            .putString(PREVIEW_PHASE, PHASE_DECODING).remove(PREVIEW_FILE).commit()
        if (statePersisted && pendingOperation() == operation && !hasPersistedReadAccess(uri)) {
            // Record ownership before requesting the grant so process death cannot leave an
            // untracked permission. Grants that predate this operation remain owner-managed.
            val ownershipRecorded = prefs.edit().putString(PREVIEW_GRANT_URI, uri.toString())
                .putString(PREVIEW_GRANT_OPERATION, operation).commit()
            if (ownershipRecorded && pendingOperation() == operation) {
                val granted = caught("Wallpaper: keeping access to the photo") {
                    activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.isSuccess
                if (!granted) forgetPreviewGrant(operation)
            }
        }
        onExternalResultChanged(false)
        decode(uri, operation)
    }

    private fun decode(uri: Uri, operation: String?) {
        if (operation == null) { failPreviewRestore(activity.getString(R.string.the_pending_photo_selection_could_not_be)); return }
        val token = generation
        activity.lifecycleScope.launch {
            // withContext has prompt cancellation: its IO block can finish creating the file
            // and bitmap, then throw cancellation instead of returning that value to us.
            // Retain ownership across that handoff so the abandoned result can be reclaimed.
            val stagedAcrossDispatch = AtomicReference<StagedBackground?>(null)
            val result = try {
                val staged = withContext(Dispatchers.IO) {
                    stage(uri, operation).also(stagedAcrossDispatch::set)
                }
                stagedAcrossDispatch.set(null)
                Result.success(staged)
            } catch (cancel: CancellationException) {
                stagedAcrossDispatch.getAndSet(null)?.discard()
                // A recreated controller owns the persisted operation. The old activity must
                // not turn lifecycle cancellation into a failure that clears that operation.
                throw cancel
            } catch (error: Throwable) {
                Diagnostics.caught("Wallpaper: reading the photo", error)
                Result.failure(error)
            }
            if (token != generation || !previewPending || pendingOperation() != operation) {
                result.getOrNull()?.discard()
                return@launch
            }
            val staged = result.getOrElse {
                failPreviewRestore(it.message ?: activity.getString(R.string.that_photo_could_not_be_used))
                return@launch
            }
            val persisted = prefs.edit().putString(PREVIEW_PHASE, PHASE_READY)
                .putString(PREVIEW_FILE, staged.file.name).remove(PENDING_URI).commit()
            if (!persisted || token != generation || !previewPending || pendingOperation() != operation) {
                staged.discard()
                if (!persisted) failPreviewRestore(activity.getString(R.string.that_photo_preview_could_not_be_saved))
                return@launch
            }
            releasePreviewGrant(operation)
            preview = staged
            previewBitmap = staged.publish()
            loading = false
        }
    }

    private fun restorePreview(file: File, operation: String) {
        val token = generation
        activity.lifecycleScope.launch {
            val bitmapAcrossDispatch = AtomicReference<Bitmap?>(null)
            val bitmap = try {
                val restored = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(file.absolutePath).also(bitmapAcrossDispatch::set)
                }
                bitmapAcrossDispatch.set(null)
                restored
            } catch (cancel: CancellationException) {
                bitmapAcrossDispatch.getAndSet(null)
                    ?.takeUnless { it === LauncherBackgroundCache.bitmap || it.isRecycled }?.recycle()
                throw cancel
            } catch (error: Throwable) {
                Diagnostics.caught("Wallpaper: reopening the preview", error)
                null
            }
            if (token != generation || !previewPending || pendingOperation() != operation ||
                previewFile()?.absolutePath != file.absolutePath) {
                bitmap?.takeUnless { it === LauncherBackgroundCache.bitmap || it.isRecycled }?.recycle()
                return@launch
            }
            if (bitmap == null) {
                file.delete()
                failPreviewRestore(activity.getString(R.string.the_pending_photo_preview_could_not_be_r))
                return@launch
            }
            val staged = StagedBackground(bitmap, file, operation)
            preview = staged
            previewBitmap = staged.publish()
            loading = false
        }
    }

    private fun clearPickerPending() {
        pickerPending = false
        if (!previewPending) {
            releasePreviewGrant(pendingOperation())
            prefs.edit().remove(PICKER_PENDING).remove(PENDING_URI).remove(PENDING_OPERATION)
                .remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
        } else prefs.edit().remove(PICKER_PENDING).apply()
        onExternalResultChanged(false)
    }

    private fun failPreviewRestore(message: String) {
        loading = false
        errorMessage = message
        discardPreview()
        clearPreviewPersistence()
        cleanupStagedFiles()
        revertSharedChoice()
    }

    private fun discardPreview() {
        preview?.discard()
        preview = null
        previewBitmap = null
        previewPending = false
    }

    private fun clearPreviewPersistence() {
        releasePreviewGrant(pendingOperation())
        prefs.edit().remove(PICKER_PENDING).remove(PENDING_URI).remove(PENDING_OPERATION)
            .remove(PREVIEW_PHASE).remove(PREVIEW_FILE).apply()
        pickerPending = false
        previewPending = false
        onExternalResultChanged(false)
    }

    private fun pendingOperation() = runCatching { prefs.getString(PENDING_OPERATION, null) }.getOrNull()
    private fun previewPhase() = runCatching { prefs.getString(PREVIEW_PHASE, null) }.getOrNull()
    private fun hasPersistedReadAccess(uri: Uri): Boolean = runCatching {
        activity.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
    }.getOrDefault(false)

    private fun releaseStalePreviewGrant(activeOperation: String?) {
        val recordedOperation = runCatching { prefs.getString(PREVIEW_GRANT_OPERATION, null) }.getOrNull()
        if (recordedOperation == null || recordedOperation != activeOperation) releasePreviewGrant(recordedOperation)
    }

    private fun releasePreviewGrant(operation: String? = null) {
        val recordedOperation = runCatching { prefs.getString(PREVIEW_GRANT_OPERATION, null) }.getOrNull()
        if (operation != null && recordedOperation != operation) return
        val uri = runCatching { prefs.getString(PREVIEW_GRANT_URI, null) }.getOrNull()?.let(Uri::parse)
        if (uri != null) runCatching {
            activity.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        forgetPreviewGrant(recordedOperation)
    }

    private fun forgetPreviewGrant(operation: String?) {
        val recordedOperation = runCatching { prefs.getString(PREVIEW_GRANT_OPERATION, null) }.getOrNull()
        if (operation != null && recordedOperation != operation) return
        prefs.edit().remove(PREVIEW_GRANT_URI).remove(PREVIEW_GRANT_OPERATION).commit()
    }

    private fun previewFile(): File? {
        val name = runCatching { prefs.getString(PREVIEW_FILE, null) }.getOrNull() ?: return null
        if (File(name).name != name || !name.startsWith("$BACKGROUND_FILE.") || !name.endsWith(".tmp")) return null
        return File(launcherPhotoFile(activity).parentFile, name)
    }

    private fun stage(uri: Uri, operation: String): StagedBackground {
        val source = ImageDecoder.createSource(activity.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width; val height = info.size.height
            require(width > 0 && height > 0) { "The selected image has no usable pixels." }
            val scale = minOf(1f, MAX_BACKGROUND_EDGE.toFloat() / maxOf(width, height))
            decoder.setTargetSize(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
        }
        if (bitmap.byteCount > MAX_BACKGROUND_EDGE * MAX_BACKGROUND_EDGE * 4) {
            bitmap.recycle()
            throw IllegalArgumentException("The selected image is too large.")
        }
        val temporary = File(launcherPhotoFile(activity).parentFile,
            "$BACKGROUND_FILE.$operation.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                require(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "The selected image could not be saved." }
                output.fd.sync()
            }
        } catch (error: Exception) {
            temporary.delete()
            bitmap.recycle()
            throw error
        }
        return StagedBackground(bitmap, temporary, operation)
    }

    private class StagedBackground(val bitmap: Bitmap, val file: File, val operation: String) {
        private var published = false

        fun publish(): Bitmap {
            published = true
            return bitmap
        }

        /** Keeps only the framed part: it replaces the staged file, so the commit that follows saves exactly what was framed. */
        fun frame(crop: PhotoCrop, adjust: PhotoAdjust = PhotoAdjust.NONE): Bitmap {
            var framed = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
            // Each step makes a new picture and lets the one before go, unless that one is the staged bitmap itself.
            fun then(next: (Bitmap) -> Bitmap) { val before = framed; framed = next(before); if (before !== bitmap) before.recycle() }
            // A blurred picture keeps no detail, so it is saved small.
            if (adjust.blur > 0f) then { it.blurredForSaving(adjust.blur) }
            if (adjust.dim > 0f) then { it.dimmed(adjust.dim) }
            try {
                FileOutputStream(file).use { output ->
                    require(framed.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "The framed photo could not be saved." }
                    output.fd.sync()
                }
            } catch (error: Exception) {
                if (framed !== bitmap) framed.recycle()
                throw error
            }
            return framed
        }

        fun commit(destination: File) {
            try { Files.move(file.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: Exception) { Files.move(file.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        }
        fun discard() { file.delete(); releaseBitmap() }
        fun releaseBitmap() {
            // Once Compose has observed this bitmap, RenderThread may retain it beyond the
            // state update that closes preview. Drop controller references and let GC release
            // it after every renderer is finished. Unpublished decode results are controller-owned.
            if (!published && bitmap !== LauncherBackgroundCache.bitmap && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun cleanupStagedFiles(keep: File? = null) {
        launcherPhotoFile(activity).parentFile?.listFiles { file ->
            file.name.startsWith("$BACKGROUND_FILE.") && file.name.endsWith(".tmp")
        }?.filterNot { keep != null && it.absolutePath == keep.absolutePath }?.forEach(File::delete)
    }

    companion object {
        private const val PICKER_PENDING = "pickerPending"
        private const val PENDING_URI = "pendingUri"
        private const val PENDING_OPERATION = "pendingOperation"
        private const val PREVIEW_PHASE = "previewPhase"
        private const val PREVIEW_FILE = "previewFile"
        private const val PREVIEW_GRANT_URI = "previewGrantUri"
        private const val PREVIEW_GRANT_OPERATION = "previewGrantOperation"
        private const val PHASE_DECODING = "decoding"
        private const val PHASE_READY = "ready"
    }
}
