package com.mccal.folio

import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.ui.res.stringResource
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.widget.RemoteViews
import android.appwidget.AppWidgetManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap

internal data class WidgetCatalogEntry(
    val provider: AppWidgetProviderInfo,
    val providerLabel: String,
    val appLabel: String,
    val description: String,
    val userSerial: Long = 0,
    val profileLabel: String,
    val isWork: Boolean = false,
    /** The app's icon, for the app row over the gallery; null if Android won't give one. */
    val appIcon: Bitmap? = null,
)

internal data class WidgetPickerSession(
    val provider: AppWidgetProviderInfo?,
    val slot: Int,
    val span: WidgetSpan,
    val pointer: Offset,
    val dragging: Boolean,
    val targetIndex: Int? = null,
    val candidate: WidgetPlacement? = null,
    val builtinId: Int? = null,
)

/** What a held gallery card carries onto Home: another app's widget, or one of Folio's own by id. Both go through the same drag. */
internal sealed interface WidgetDragSource {
    data class Provider(val info: AppWidgetProviderInfo) : WidgetDragSource
    data class Builtin(val id: Int) : WidgetDragSource
}

/**
 * The session a drag out of the gallery starts, or null when it starts none: a stack or the Today View takes widgets by tap only (the same
 * rule the tap path follows), and another app's widget needs a size that fits Home ([footprint]). Folio's own start at their default size.
 */
internal fun widgetDragSession(source: WidgetDragSource, slot: Int, pointer: Offset, toStackOrToday: Boolean,
    footprint: (AppWidgetProviderInfo) -> WidgetSpan?): WidgetPickerSession? {
    if (toStackOrToday) return null
    return when (source) {
        is WidgetDragSource.Provider -> footprint(source.info)?.let { WidgetPickerSession(source.info, slot, it, pointer, dragging = true) }
        is WidgetDragSource.Builtin -> WidgetPickerSession(null, slot, builtinDefaultSpan(source.id), pointer, dragging = true, builtinId = source.id)
    }
}

/** What letting go does: add the widget where [draft] says, or, with no room there (no draft), add nothing and go back to the gallery. */
internal sealed interface WidgetDropOutcome {
    data class AddProvider(val info: AppWidgetProviderInfo, val at: WidgetPlacement) : WidgetDropOutcome
    data class AddBuiltin(val at: WidgetPlacement) : WidgetDropOutcome
    data object Refused : WidgetDropOutcome
}

internal fun widgetDropOutcome(session: WidgetPickerSession?, draft: WidgetPlacement?): WidgetDropOutcome {
    if (session == null || draft == null) return WidgetDropOutcome.Refused
    session.provider?.let { return WidgetDropOutcome.AddProvider(it, draft) }
    return session.builtinId?.let { WidgetDropOutcome.AddBuiltin(draft.copy(id = it)) } ?: WidgetDropOutcome.Refused
}

/**
 * The cell a dragged widget's top left goes to when the finger is over [index]: moved left and up as far as it takes to keep the whole
 * [span] inside the page's [GRID_COLUMNS] columns and [rows] rows, so a 2 x 2 held over the last column lands on the last two. Null when
 * the widget is bigger than the page in either direction, which no move can fix. Only for a drag; the tap-and-place mode picks its cell itself.
 */
internal fun clampWidgetCell(index: Int, span: WidgetSpan, rows: Int): Int? {
    if (span.width > GRID_COLUMNS || span.height > rows) return null
    val local = homeCellLocal(index)
    val column = (local % GRID_COLUMNS).coerceAtMost(GRID_COLUMNS - span.width)
    val row = (local / GRID_COLUMNS).coerceAtMost(rows - span.height)
    return homeCellIndex(homeCellPage(index), row * GRID_COLUMNS + column)
}

/**
 * A widget's size as "width × height", kept left to right in a right-to-left layout so it reads the same way everywhere it is shown
 * (the picker's cards, the bar over Home, the dragged preview) instead of being turned around into "height × width".
 */
internal fun widgetSizeLabel(span: WidgetSpan): String =
    LEFT_TO_RIGHT_ISOLATE + "${span.width} × ${span.height}" + POP_DIRECTIONAL_ISOLATE

/** Unicode's isolate marks (U+2066, U+2069), written as numbers so the source shows no invisible characters. */
private val LEFT_TO_RIGHT_ISOLATE = 0x2066.toChar().toString()
private val POP_DIRECTIONAL_ISOLATE = 0x2069.toChar().toString()

internal fun widgetCatalog(context: Context, providers: List<AppWidgetProviderInfo>, profile: AppProfile): List<WidgetCatalogEntry> {
    val pm = context.packageManager
    val launcherApps = context.getSystemService(LauncherApps::class.java)
    // One icon per app, not per widget: the pack with 430 widgets is still one icon.
    val icons = HashMap<String, Bitmap?>()
    return providers.map { provider ->
        val packageName = provider.provider.packageName
        val appLabel = runCatching {
            launcherApps.getApplicationInfo(packageName, 0, provider.profile).loadLabel(pm).toString()
        }.recoverCatching {
            if (provider.profile != Process.myUserHandle()) throw it
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }
            .getOrDefault(packageName)
        val providerLabel = provider.loadLabel(pm).toString()
        val description = runCatching { provider.loadDescription(context)?.toString().orEmpty() }.getOrDefault("")
        val icon = icons.getOrPut("$packageName/${provider.profile.hashCode()}") {
            runCatching { launcherApps.getApplicationInfo(packageName, 0, provider.profile).loadIcon(pm).iconBitmap() }.getOrNull()
        }
        WidgetCatalogEntry(provider, providerLabel, appLabel, description, profile.userSerial, profile.label, profile.isWork, icon)
    }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.providerLabel.lowercase() }))
}

private sealed interface CatalogPreview {
    data class Remote(val views: RemoteViews) : CatalogPreview
    data class Picture(val bitmap: Bitmap) : CatalogPreview
    data object Missing : CatalogPreview
}

private object WidgetPreviewCache {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private val values = object : LinkedHashMap<String, CatalogPreview>(16, .75f, true) {}
    private var bytes = 0
    @Synchronized fun get(key: String) = values[key]
    @Synchronized fun put(key: String, value: CatalogPreview) {
        values.remove(key)?.let { bytes -= it.cost }
        values[key] = value; bytes += value.cost
        val iterator = values.entries.iterator()
        while (bytes > MAX_BYTES && iterator.hasNext()) { bytes -= iterator.next().value.cost; iterator.remove() }
    }
    private val CatalogPreview.cost get() = when (this) {
        is CatalogPreview.Picture -> bitmap.allocationByteCount
        is CatalogPreview.Remote -> 64 * 1024
        CatalogPreview.Missing -> 1
    }
}

private suspend fun loadWidgetPreview(context: Context, provider: AppWidgetProviderInfo, span: WidgetSpan): CatalogPreview {
    val density = context.resources.displayMetrics.densityDpi
    val key = "${provider.provider.flattenToString()}|${provider.profile.hashCode()}|$density|${span.width}x${span.height}"
    WidgetPreviewCache.get(key)?.let { return it }
    val loaded = withContext(Dispatchers.IO) {
        val manager = AppWidgetManager.getInstance(context)
        var remote: RemoteViews? = null
        if (android.os.Build.VERSION.SDK_INT >= 35 &&
            provider.generatedPreviewCategories and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0) {
            remote = runCatching { manager.getWidgetPreview(provider.provider, provider.profile,
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) }.getOrNull()
        }
        if (remote == null && provider.previewLayout != 0)
            remote = runCatching { RemoteViews(provider.provider.packageName, provider.previewLayout) }.getOrNull()
        remote?.let(CatalogPreview::Remote) ?: run {
            val drawable = runCatching { provider.loadPreviewImage(context, density) }.getOrNull()
                ?: runCatching { provider.loadIcon(context, density) }.getOrNull()
            drawable
        }
    }
    // Drawable.draw may touch theme/view state. Convert it on Compose's UI thread; only resource
    // discovery and generated-preview IPC belong on the worker dispatcher.
    val result = when (loaded) {
        is CatalogPreview -> loaded
        is Drawable -> CatalogPreview.Picture(loaded.catalogBitmap())
        else -> CatalogPreview.Missing
    }
    WidgetPreviewCache.put(key, result)
    return result
}

/** An app icon at the size the app row draws it (44 dp on a dense screen), so 800 widgets don't cost 800 icons. */
private fun Drawable.iconBitmap(size: Int = 144): Bitmap =
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        setBounds(0, 0, size, size)
        draw(android.graphics.Canvas(bitmap))
    }

private fun Drawable.catalogBitmap(): Bitmap {
    val sourceWidth = intrinsicWidth.takeIf { it > 0 } ?: 144
    val sourceHeight = intrinsicHeight.takeIf { it > 0 } ?: 144
    val scale = minOf(1f, 720f / sourceWidth, 480f / sourceHeight)
    val w = (sourceWidth * scale).toInt().coerceAtLeast(1)
    val h = (sourceHeight * scale).toInt().coerceAtLeast(1)
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = android.graphics.Canvas(bitmap)
        setBounds(0, 0, w, h)
        draw(canvas)
    }
}

@Composable
internal fun WidgetProviderPreview(entry: WidgetCatalogEntry, span: WidgetSpan, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preview by produceState<CatalogPreview?>(null, entry.provider, span, context.resources.displayMetrics.densityDpi) {
        value = loadWidgetPreview(context, entry.provider, span)
    }
    Box(modifier.background(Color.White.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
        when (val value = preview) {
            is CatalogPreview.Remote -> AndroidView(factory = { previewContext ->
                object : android.widget.FrameLayout(previewContext) {
                    override fun dispatchTouchEvent(event: android.view.MotionEvent?): Boolean = false
                }.apply {
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    isFocusable = false
                    isClickable = false
                    runCatching { addView(value.views.apply(previewContext, this)) }
                        .onFailure { addView(android.widget.TextView(previewContext).apply { text = entry.providerLabel }) }
                }
            }, modifier = Modifier.fillMaxSize().padding(FolioSpace.SNUG.dp))
            is CatalogPreview.Picture -> Image(value.bitmap.asImageBitmap(), null, Modifier.fillMaxSize().padding(FolioSpace.SMALL.dp),
                contentScale = ContentScale.Fit)
            CatalogPreview.Missing -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(entry.providerLabel, style = MaterialTheme.typography.bodySmall, color = Color.White)
                Text("${span.width} × ${span.height}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .6f))
            }
            null -> SnapLoader(size = 26.dp, color = Color.White)
        }
    }
}

@Composable
internal fun VisualWidgetPicker(
    entries: List<WidgetCatalogEntry>?,
    profiles: List<AppProfile>,
    selectedProfile: AppProfile,
    onSelectProfile: (AppProfile) -> Unit,
    onTurnOnWork: (Long) -> Unit,
    hiddenForDrag: Boolean,
    footprint: (AppWidgetProviderInfo) -> WidgetSpan?,
    onBack: () -> Unit,
    onTap: (AppWidgetProviderInfo) -> Unit,
    onBuiltin: (Int) -> Unit,
    onDragStart: (WidgetDragSource, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancelDrag: () -> Unit,
    /** Where a widget added now will go ("Adding to Home, page 2", "Adding to Today View"), or null when it goes to the first free spot. */
    destination: String? = null,
    /** A widget's size limits, for the size switch in the second step. */
    constraintsOf: (AppWidgetProviderInfo) -> WidgetSpanConstraints? = { null },
    /** The Home page the widget is going to, for the page map in the second step; null for the Today View and stacks, which add at the widget's own size. */
    placement: PickerPlacement? = null,
    /** Adds a widget (a provider, or one of Folio's by id) at a Home cell and size chosen on the page map. */
    onAddAt: (AppWidgetProviderInfo?, Int?, Int, WidgetSpan) -> Unit = { _, _, _, _ -> },
    /** Told the size chosen in the second step just before [onTap] or [onBuiltin] starts choosing the spot on Home itself (the placement mode). */
    onPlaceSize: (WidgetSpan) -> Unit = {},
    /**
     * The system bars, camera and side strip that Home keeps clear of. The picker sits inside Home's padding, so given these it grows
     * back out to the screen's edges and pads its own content by them (like Settings' full-page sheets); null keeps it inside its parent.
     */
    edgeInsets: WindowInsets? = null,
) {
    val windowWide = LocalConfiguration.current.screenWidthDp >= WIDE_PICKER_MIN_DP
    val sheetMode = rememberGateOpen(FeatureGate.WIDGET_SHEET)
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val bleed = edgeInsets?.let { PickerBleed(it.getLeft(density, layoutDirection), it.getTop(density), it.getRight(density, layoutDirection), it.getBottom(density)) } ?: PickerBleed.NONE
    val bleedBottom = with(density) { bleed.bottom.toDp() }
    val widgetPanelLabel = stringResource(R.string.widget_panel_title)
    val suggestionsLabel = stringResource(R.string.suggestions)
    val bigClockLabel = stringResource(R.string.big_clock)
    val musicWidgetLabel = stringResource(R.string.music)
    val musicWidgetOpen = rememberGateOpen(FeatureGate.MUSIC_WIDGET)
    val photosLabel = stringResource(R.string.photos_widget)
    val photoWidgetOpen = rememberGateOpen(FeatureGate.PHOTO_WIDGET)
    val searchLabel = stringResource(R.string.search)
    val searchWidgetOpen = rememberGateOpen(FeatureGate.SEARCH_WIDGET)
    val discoverLabel = stringResource(R.string.discover)
    val discoverWidgetOpen = rememberGateOpen(FeatureGate.DISCOVER_WIDGET)
    val weatherLabel = stringResource(R.string.weather)
    val weatherWidgetOpen = rememberGateOpen(FeatureGate.WEATHER_WIDGET)
    val upNextLabel = stringResource(R.string.up_next)
    val dateLabel = stringResource(R.string.date)
    val clockLabel = stringResource(R.string.clock)
    val folioLabel = stringResource(R.string.folio)
    var query by rememberSaveable { mutableStateOf("") }
    val latestDragStart by rememberUpdatedState(onDragStart)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestDrop by rememberUpdatedState(onDrop)
    val latestCancelDrag by rememberUpdatedState(onCancelDrag)
    val focusForDrag = LocalFocusManager.current
    val keyboardForDrag = LocalSoftwareKeyboardController.current
    // One hold-and-drag for every card, another app's or Folio's own, so the two kinds cannot behave differently. [origin] is the card's
    // top left in the root, so the pointer reaches Home in the same coordinates Home's cells use.
    fun Modifier.cardDrag(source: WidgetDragSource, origin: () -> Offset): Modifier = pointerInput(source) {
        detectDragGesturesAfterLongPress(
            onDragStart = { point ->
                focusForDrag.clearFocus(); keyboardForDrag?.hide()
                latestDragStart(source, origin() + point)
            },
            onDrag = { change, _ -> change.consume(); latestDrag(origin() + change.position) },
            onDragEnd = { latestDrop() }, onDragCancel = { latestCancelDrag() })
    }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val words = query.trim().lowercase()
    // The app row: one app's widgets at a time, the Notification App Row's habit (after Axon by Nepeta). On a phone
    // with one 430-widget pack, grouping by app alone put that pack in front of everything else.
    var selectedApp by rememberSaveable { mutableStateOf<String?>(null) }
    // Apps whose "Show all" was tapped; the rest show one row each.
    var expandedApps by remember { mutableStateOf(emptySet<String>()) }
    val folioIcon = remember { runCatching { context.packageManager.getApplicationIcon(context.packageName).iconBitmap() }.getOrNull() }
    val showFolio = selectedProfile.isPersonal
    val apps = remember(entries, showFolio) {
        (if (showFolio) listOf(FOLIO_WIDGETS to folioIcon) else emptyList()) +
            entries.orEmpty().groupBy { it.appLabel }.map { (label, group) -> label to group.first().appIcon }
    }
    val filtered = remember(entries, words, selectedApp) { entries.orEmpty().filter { entry ->
        (selectedApp == null || (selectedApp != FOLIO_WIDGETS && entry.appLabel == selectedApp)) &&
        matchesWidgetSearch(words, entry.appLabel, entry.providerLabel, entry.description, entry.provider.provider.packageName)
    } }
    val allBuiltins = listOf(Triple(CLOCK_WIDGET, clockLabel, Icons.Rounded.Schedule), Triple(DATE_WIDGET, dateLabel, Icons.Rounded.CalendarToday),
        Triple(UP_NEXT_WIDGET, upNextLabel, androidx.compose.material.icons.Icons.AutoMirrored.Rounded.EventNote), Triple(BIG_CLOCK_WIDGET, bigClockLabel, Icons.Rounded.LockClock), Triple(SUGGESTIONS_WIDGET, suggestionsLabel, androidx.compose.material.icons.Icons.Rounded.AutoAwesome),
        Triple(MUSIC_WIDGET, musicWidgetLabel, Icons.Rounded.MusicNote), Triple(PHOTO_WIDGET, photosLabel, Icons.Rounded.PhotoLibrary), Triple(SEARCH_WIDGET, searchLabel, Icons.Rounded.Search), Triple(DISCOVER_WIDGET, discoverLabel, Icons.Rounded.Explore), Triple(WEATHER_WIDGET, weatherLabel, Icons.Rounded.WbSunny),
        Triple(INFO_WIDGET, widgetPanelLabel, Icons.Rounded.Widgets))
        .filter { it.first != MUSIC_WIDGET || musicWidgetOpen }
        .filter { it.first != PHOTO_WIDGET || photoWidgetOpen }
        .filter { it.first != SEARCH_WIDGET || searchWidgetOpen }
        .filter { it.first != DISCOVER_WIDGET || discoverWidgetOpen }
        .filter { it.first != WEATHER_WIDGET || weatherWidgetOpen }
    // Folio's own widgets are searchable like any app's, and shown with the Folio chip or while browsing.
    val builtins = if ((selectedApp == null || selectedApp == FOLIO_WIDGETS) && selectedProfile.isPersonal)
        allBuiltins.filter { matchesWidgetSearch(words, it.second, folioLabel) } else emptyList()
    // iOS widget gallery: dark glass, large title, search capsule, grid of preview cards grouped by app.
    val ink = Color.White
    val secondary = FolioColors.SecondaryLabel
    // The second step: one widget chosen from the gallery, shown large with its size switch and page map. A key, not the entry, so it survives
    // the gallery reloading; "p:" is a provider (with its profile), "b:" one of Folio's own.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val chosenEntry = chosen?.takeIf { it.startsWith("p:") }?.let { key -> entries.orEmpty().firstOrNull { providerKey(it) == key } }
    val chosenBuiltin = chosen?.takeIf { it.startsWith("b:") }?.drop(2)?.toIntOrNull()?.let { id -> allBuiltins.firstOrNull { it.first == id } }
    androidx.activity.compose.BackHandler(enabled = !hiddenForDrag && (chosenEntry != null || chosenBuiltin != null)) { chosen = null }
    val latestHidden by rememberUpdatedState(hiddenForDrag)
    val latestBack by rememberUpdatedState(onBack)
    BoxWithConstraints(Modifier.pickerBleed(bleed).alpha(if (hiddenForDrag) 0f else 1f)
        .then(if (hiddenForDrag) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier)
        .testTag("visual-widget-picker")) {
    val gallery = chosenEntry == null && chosenBuiltin == null
    // The sheet (FeatureGate.WIDGET_SHEET): all of it is sized from this box, which is the whole screen, and Home's insets. Shut, it is the
    // full page it was before: the whole width and height, no handle and no dim.
    val frame = if (sheetMode) pickerSheetFrame(maxWidth.value) else PickerSheetFrame(0f, maxWidth.value)
    val wide = if (sheetMode) frame.widthDp >= PICKER_LIST_MIN_DP else windowWide
    val fullDp = if (sheetMode) pickerFullHeight(maxHeight.value, with(density) { bleed.top.toDp() }.value) else maxHeight.value
    var headerPx by remember { mutableIntStateOf(0) }
    var headingPx by remember { mutableIntStateOf(0) }
    val halfDp = pickerHalfHeight(maxHeight.value, fullDp, pickerMinHalfHeight(FolioTouch.MIN.toFloat(),
        with(density) { headerPx.toDp() }.value, with(density) { headingPx.toDp() }.value, bleedBottom.value))
    // Where half would be hardly shorter than full there is one height: no handle, no actions, and the handle's drags are not taken.
    val twoHeights = sheetMode && pickerHasTwoHeights(halfDp, fullDp)
    var full by remember { mutableStateOf(PickerSheetMemory.full) }
    var animateNext by remember { mutableStateOf(false) }
    // The second step (one widget, its sizes and the page map) needs the room, so it opens full; back in the gallery the sheet returns to
    // the height it was left at.
    LaunchedEffect(gallery) { val next = if (gallery) PickerSheetMemory.full else true; if (next != full) { animateNext = true; full = next } }
    val targetDp = if (!twoHeights || full) fullDp else halfDp
    val sheetHeight = remember { Animatable(targetDp) }
    var dragging by remember { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    val latestReduce by rememberUpdatedState(reduceMotion)
    val settleSpec = FolioMotion.spring<Float>(FolioMotion.Sheet)
    // A tap, a key, the keyboard or a released drag settles with motion; a new window or a re-measured header just puts the sheet there.
    LaunchedEffect(targetDp) {
        if (dragging || (sheetHeight.isRunning && sheetHeight.targetValue == targetDp)) return@LaunchedEffect
        val animate = animateNext && !reduceMotion
        animateNext = false
        if (animate) sheetHeight.animateTo(targetDp, settleSpec) else sheetHeight.snapTo(targetDp)
    }
    fun setFull(value: Boolean, remembered: Boolean) {
        if (remembered) PickerSheetMemory.full = value
        if (full != value) { animateNext = true; full = value }
    }
    val ime = WindowInsets.ime
    // Typing a search wants the room for results, so the keyboard opening takes the sheet to full height.
    LaunchedEffect(sheetMode) { if (sheetMode) snapshotFlow { ime.getBottom(density) > 0 }.collect { if (it) setFull(true, remembered = false) } }
    val scope = rememberCoroutineScope()
    val latestHalf by rememberUpdatedState(halfDp)
    val latestFull by rememberUpdatedState(fullDp)
    val pxPerDp = density.density
    // The handle follows the finger 1:1 and can be caught mid-settle: grabbing it stops the settle where the sheet is.
    val handleDrag = Modifier.pointerInput(Unit) {
        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
        var travelled = 0f
        fun release(velocityDp: Float) {
            dragging = false
            val toFull = pickerSettlesFull(sheetHeight.value, velocityDp, latestHalf, latestFull)
            PickerSheetMemory.full = toFull; full = toFull
            val target = if (toFull) latestFull else latestHalf
            scope.launch { if (latestReduce) sheetHeight.snapTo(target) else sheetHeight.animateTo(target, settleSpec, initialVelocity = velocityDp) }
        }
        detectVerticalDragGestures(
            onDragStart = { dragging = true; travelled = 0f; tracker.resetTracking(); scope.launch { sheetHeight.stop() } },
            onDragEnd = { release(-tracker.calculateVelocity().y / pxPerDp) },
            onDragCancel = { release(0f) },
        ) { change, dy ->
            change.consume()
            travelled += dy
            tracker.addPosition(change.uptimeMillis, Offset(0f, travelled))
            val range = pickerDragRange(latestHalf, latestFull)
            scope.launch { sheetHeight.snapTo((sheetHeight.value - dy / pxPerDp).coerceIn(range.start, range.endInclusive)) }
        }
    }
    // Home dimmed behind the sheet; a tap on it closes the sheet, as on Folio's other sheets. While a widget is dragged out the whole picker
    // is hidden, and the dim still takes the touches it always did, so Home under it is not tapped by accident.
    if (sheetMode) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = PICKER_SCRIM_ALPHA))
        .pointerInput(Unit) { detectTapGestures { if (!latestHidden) latestBack() } })
    val sideInset = with(density) { frame.xDp.dp.roundToPx() }
    Surface(Modifier.align(Alignment.BottomCenter).width(frame.widthDp.dp).layout { measurable, constraints ->
            // Read here, in layout, so the drag and the settle move the sheet without recomposing the gallery.
            val h = sheetHeight.value.coerceIn(0f, fullDp).dp.roundToPx().coerceAtMost(constraints.maxHeight)
            val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
        // A sheet that reaches the bottom of the screen: rounded at the top, where Home shows past its corners, and clipped to that shape.
        // Shut behind its gate it fills the screen, and its content is padded below the status area and cutout by hand, since Home's
        // padding has already used those insets up; as a sheet its top never rises past them.
        shape = RoundedCornerShape(topStart = FolioRadius.SHEET_TOP.dp, topEnd = FolioRadius.SHEET_TOP.dp), color = Color(0xFF111114), contentColor = ink) {
        Column(Modifier.fillMaxSize()) {
        if (twoHeights) PickerSheetHandle(full, handleDrag, onToggle = { setFull(!full, remembered = true) },
            onSet = { setFull(it, remembered = true) })
        // One height and no handle: keep the title clear of the rounded corners.
        else if (sheetMode) Spacer(Modifier.height(FolioSpace.LARGE.dp))
        Box(Modifier.weight(1f).fillMaxWidth().padding(PaddingValues.Absolute(
            with(density) { (bleed.left - sideInset).coerceAtLeast(0).toDp() }, if (sheetMode) 0.dp else with(density) { bleed.top.toDp() },
            with(density) { (bleed.right - sideInset).coerceAtLeast(0).toDp() }, if (gallery) 0.dp else bleedBottom))) {
        if (chosenEntry != null) WidgetDetail(chosenEntry.providerLabel, if (chosenEntry.isWork) "${chosenEntry.appLabel} · ${chosenEntry.profileLabel}" else chosenEntry.appLabel,
            chosenEntry.description, constraintsOf(chosenEntry.provider), footprint(chosenEntry.provider) ?: WidgetSpan(2, 2), placement,
            onBack = { chosen = null },
            onAdd = { index, span ->
                chosen = null
                // With no page map (the Today View, a stack) the chosen size still has to reach whoever adds the widget.
                if (placement != null && index != null) onAddAt(chosenEntry.provider, null, index, span) else { onPlaceSize(span); onTap(chosenEntry.provider) }
            }, onPlace = { span -> chosen = null; onPlaceSize(span); onTap(chosenEntry.provider) }) { size -> WidgetProviderPreview(chosenEntry, size, Modifier.fillMaxSize()) }
        else if (chosenBuiltin != null) WidgetDetail(chosenBuiltin.second, folioLabel, "", builtinWidgetConstraints(chosenBuiltin.first),
            builtinDefaultSpan(chosenBuiltin.first), placement,
            onBack = { chosen = null },
            onAdd = { index, span ->
                chosen = null
                if (placement != null && index != null) onAddAt(null, chosenBuiltin.first, index, span) else { onPlaceSize(span); onBuiltin(chosenBuiltin.first) }
            }, onPlace = { span -> chosen = null; onPlaceSize(span); onBuiltin(chosenBuiltin.first) }) { BuiltinLivePreview(chosenBuiltin.first, Modifier.fillMaxSize()) }
        else Column(Modifier.fillMaxSize().then(if (sheetMode) Modifier else Modifier.windowInsetsPadding(WindowInsets.folioSafeTop))
            .navigationBarsPadding().padding(horizontal = 18.dp)) {
            // The header, measured so the half height can grow to keep it and a row of results in view at any text size.
            Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
            Row(Modifier.fillMaxWidth().padding(top = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.widgets), color = ink, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Box(Modifier.size(FolioTouch.MIN.dp).clickable(onClickLabel = stringResource(R.string.close), onClick = onBack),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
            destination?.let {
                // The picker knows where it was opened from; saying so beats adding a widget to a place you did not expect.
                Text(it, color = LocalAccent.current.ink, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = FolioSpace.SMALL.dp).clip(CircleShape).background(LocalAccent.current.fill.copy(alpha = .18f))
                        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp).testTag("widget-picker-destination"))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.MEDIUM.dp).clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(Color.White.copy(alpha = .12f))
                .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.COMPACT.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(R.string.search_widgets), color = secondary, fontSize = FolioType.BODY.sp)
                    androidx.compose.foundation.text.BasicTextField(query, { query = it }, Modifier.fillMaxWidth()
                        .onFocusChanged { if (it.isFocused && sheetMode) setFull(true, remembered = false) }.testTag("widget-catalog-search"),
                        singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = FolioType.BODY.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(ink))
                }
            }
            if (apps.size > 1 && !wide) WidgetAppRow(apps.map { (key, icon) -> key to icon }, selectedApp, labelOf = { if (it == FOLIO_WIDGETS) folioLabel else it }) { app ->
                selectedApp = if (selectedApp == app) null else app
                focusManager.clearFocus(); keyboard?.hide()
            }
            if (profiles.any { it.isWork }) Row(Modifier.fillMaxWidth().padding(bottom = FolioSpace.COMPACT.dp),
                horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                profiles.forEach { profile ->
                    val selected = profile.userSerial == selectedProfile.userSerial
                    Text(profile.label, color = if (selected) Color.Black else ink, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(CircleShape).background(if (selected) Color.White else Color.White.copy(alpha = .14f))
                            .clickable { onSelectProfile(profile) }.padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp))
                }
            }
            if (!selectedProfile.available || !selectedProfile.unlocked || selectedProfile.quiet) {
                Column(Modifier.fillMaxWidth().padding(FolioSpace.XXL.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (selectedProfile.quiet) stringResource(R.string.work_apps_are_paused)
                        else stringResource(R.string.work_profile_is_unavailable), color = secondary)
                    if (selectedProfile.isWork) FolioButton(stringResource(R.string.turn_on), { onTurnOnWork(selectedProfile.userSerial) },
                        Modifier.padding(top = FolioSpace.MEDIUM.dp))
                }
            }
            }
            val catalogState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            // The gallery's first heading (or the loading spinner), for the half height: it keeps that and a peek of the first card in view.
            LaunchedEffect(catalogState) {
                snapshotFlow { catalogState.layoutInfo.visibleItemsInfo.filter { it.row == 0 }.maxOfOrNull { it.size.height } ?: 0 }
                    .collect { headingPx = it }
            }
            val appCounts = remember(entries, builtins.size) { entries.orEmpty().groupingBy { it.appLabel }.eachCount() }
            // Unfolded, the apps stand in a list beside the gallery instead of a row above it: no second step, every widget of the app at once.
            // As a sheet over the unfolded screen, the list ends a margin before the crease and the gallery starts a margin after it.
            val hinge = LocalHinge.current
            var hingeSplit by remember { mutableStateOf<PickerHingeSplit?>(null) }
            Row(Modifier.fillMaxSize().then(if (sheetMode && wide) Modifier.onGloballyPositioned { row ->
                hingeSplit = pickerHingeSplit(row.size.width / pxPerDp, ccHingeSpansDp(hinge, row.positionInWindow().x, row.size.width.toFloat(),
                    layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl, pxPerDp))
            } else Modifier)) {
            if (wide && apps.size > 1) WidgetAppList(apps, selectedApp, bottomInset = bleedBottom,
                width = hingeSplit?.galleryStartDp?.dp ?: PICKER_LIST_DP.dp,
                endGap = hingeSplit?.let { (it.galleryStartDp - it.listDp).dp } ?: FolioSpace.MEDIUM.dp,
                labelOf = { if (it == FOLIO_WIDGETS) folioLabel else it },
                countOf = { if (it == FOLIO_WIDGETS) allBuiltins.size else appCounts[it] ?: 0 }, allLabel = stringResource(R.string.all_widgets)) { app ->
                selectedApp = if (app == null || selectedApp == app) null else app
                focusManager.clearFocus(); keyboard?.hide()
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // The count from the pane's real width, so a capped app is exactly one full row. Beside the app list in the unfolded sheet the
            // pane is narrow, so its cards may be a little narrower to keep two across instead of one huge one.
            val columns = pickerGalleryColumns(maxWidth.value, if (sheetMode && wide) PICKER_SHEET_CARD_MIN_DP else PICKER_CARD_MIN_DP)
            LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().edgeFade(catalogState, bleedBottom + PICKER_FADE_DP.dp).testTag("widget-catalog-list"), state = catalogState,
                horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp),
                contentPadding = PaddingValues(bottom = bleedBottom + FolioSpace.XXL.dp)) {
                fun showAll(app: String, count: Int) = item("more-$app", span = { GridItemSpan(maxLineSpan) }) {
                    Text(pluralStringResource(R.plurals.show_all_widgets, count, count), color = LocalAccent.current.fill,
                        fontSize = FolioType.BODY.sp, modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).wrapContentHeight()
                            .clickable { expandedApps = expandedApps + app }.padding(horizontal = FolioSpace.HAIR.dp).testTag("widget-show-all-${if (app == FOLIO_WIDGETS) "folio" else app}"))
                }
                fun header(key: String, title: String, count: Int? = null) = item(key, span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = FolioSpace.MEDIUM.dp, start = FolioSpace.HAIR.dp), verticalAlignment = Alignment.Bottom) {
                        Text(title, color = ink, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.SemiBold)
                        count?.let { Text("  $it", color = secondary, fontSize = FolioType.FOOTNOTE.sp) }
                    }
                }
                if (entries == null) item("catalog-loading", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.TopCenter) { SnapLoader(size = 40.dp, color = ink) }
                }
                if (builtins.isNotEmpty()) {
                    // Folio's own widgets follow the same rule as any app's: one row while browsing.
                    val cappedFolio = selectedApp == null && FOLIO_WIDGETS !in expandedApps && builtins.size > columns
                    header("duo-widgets", folioLabel, if (cappedFolio) builtins.size else null)
                    items(if (cappedFolio) builtins.take(columns) else builtins, key = { "builtin-${it.first}" }) { (id, label, _) ->
                        var origin by remember { mutableStateOf(Offset.Zero) }
                        GalleryCard(label, stringResource(R.string.folio), stringResource(when (id) { BIG_CLOCK_WIDGET, MUSIC_WIDGET, SEARCH_WIDGET, DISCOVER_WIDGET -> R.string.wide; PHOTO_WIDGET -> R.string.tall; else -> R.string.small }), Modifier.testTag("widget-builtin-$id")
                            .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
                            .cardDrag(WidgetDragSource.Builtin(id)) { origin }.clickable { focusManager.clearFocus(); keyboard?.hide(); chosen = "b:$id" }) {
                            // The widget itself, drawn live at the size it starts at: the Clock shows the time, Up Next the next event.
                            val start = builtinDefaultSpan(id)
                            val real = placement?.contentSize?.invoke(start, 2)
                            BuiltinLivePreview(id, Modifier.fillMaxWidth().then(if (real == null) Modifier.aspectRatio((start.width.toFloat() / start.height).coerceIn(.7f, 2.2f)).clip(RoundedCornerShape(FolioRadius.NOTIFICATION.dp)) else Modifier), real)
                        }
                    }
                    if (cappedFolio) showAll(FOLIO_WIDGETS, builtins.size)
                }
                filtered.groupBy { it.appLabel }.forEach { (app, group) ->
                    // Browsing shows one row per app; searching, choosing the app, or Show All shows the lot.
                    val capped = words.isEmpty() && selectedApp == null && app !in expandedApps && group.size > columns
                    header("header-$app", app, if (capped) group.size else null)
                    items(if (capped) group.take(columns) else group, key = { it.provider.provider.flattenToString() }) { entry ->
                        val span = footprint(entry.provider)
                        var origin by remember { mutableStateOf(Offset.Zero) }
                        val sizeName = span?.let { when { it.width <= 2 && it.height <= 2 -> stringResource(R.string.small); it.height <= 2 -> stringResource(R.string.medium); else -> stringResource(R.string.large) } }
                        GalleryCard(entry.providerLabel, if (entry.isWork) "${entry.appLabel} · ${entry.profileLabel}" else entry.appLabel,
                            span?.let { "$sizeName · ${widgetSizeLabel(it)}" } ?: stringResource(R.string.doesn_t_fit_this_layout),
                            Modifier.testTag("widget-provider-${entry.provider.provider.flattenToString()}${if (entry.isWork) "-profile-${entry.userSerial}" else ""}")
                                .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
                                .cardDrag(WidgetDragSource.Provider(entry.provider)) { origin }.clickable(enabled = span != null, onClick = {
                                    focusManager.clearFocus(); keyboard?.hide(); chosen = providerKey(entry)
                                }),
                            dimmed = span == null,
                            // Under a heading that already names the app the widget's own description is more use; a search crosses apps, so it keeps the app name.
                            description = entry.description.takeIf { words.isEmpty() && !entry.isWork }) {
                            val ratio = span?.let { it.width.toFloat() / it.height } ?: 1f
                            val previewTag = "widget-preview-${entry.provider.provider.flattenToString()}${if (entry.isWork) "-profile-${entry.userSerial}" else ""}"
                            Box(Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.7f, 2.2f)).clip(RoundedCornerShape(22.dp)).testTag(previewTag)) {
                                WidgetProviderPreview(entry, span ?: WidgetSpan(2, 2), Modifier.fillMaxSize())
                            }
                        }
                    }
                    if (capped) showAll(app, group.size)
                }
                if (galleryIsEmpty(entries != null, filtered.size, builtins.size)) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.no_widgets_found), color = secondary, modifier = Modifier.padding(FolioSpace.XL.dp))
                }
            }
            }
            }
        }
        }
        }
    }
    }
}

/**
 * The sheet's grab handle: a short bar in a touch target at least [FolioTouch.MIN] each way. A drag moves the sheet ([drag]), a tap
 * toggles between the half and the full height, and TalkBack hears which height it is at and gets Expand and Collapse as actions.
 */
@Composable
private fun PickerSheetHandle(full: Boolean, drag: Modifier, onToggle: () -> Unit, onSet: (Boolean) -> Unit) {
    val label = stringResource(R.string.widget_picker_handle)
    val state = stringResource(if (full) R.string.widget_picker_full_height else R.string.widget_picker_half_height)
    val expand = stringResource(R.string.widget_picker_expand)
    val collapse = stringResource(R.string.widget_picker_collapse)
    Box(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.sizeIn(minWidth = (FolioTouch.MIN * 2).dp, minHeight = FolioTouch.MIN.dp).then(drag)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                onClickLabel = if (full) collapse else expand, role = androidx.compose.ui.semantics.Role.Button, onClick = onToggle)
            .semantics {
                contentDescription = label
                stateDescription = state
                customActions = listOf(
                    if (full) CustomAccessibilityAction(collapse) { onSet(false); true } else CustomAccessibilityAction(expand) { onSet(true); true })
            }
            .testTag("widget-picker-handle"), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(Color.White.copy(alpha = .35f)))
        }
    }
}

/** The key the picker keeps for a chosen provider: the widget and the profile it is in, so a work widget is not taken for a personal one. */
private fun providerKey(entry: WidgetCatalogEntry) = "p:${entry.provider.provider.flattenToString()}|${entry.userSerial}"

/**
 * One of Folio's own widgets, drawn live the way Home draws it (the Clock shows the time, Up Next the next event) over a soft accent backdrop
 * where the glass has something to show against. It does nothing when touched: the card or step around it takes the tap.
 */
@Composable
internal fun BuiltinLivePreview(id: Int, modifier: Modifier = Modifier, real: WidgetContentSize? = null) {
    CompositionLocalProvider(LocalHomeInk provides HomeInk(dark = false)) {
        BoxWithConstraints(modifier.clearAndSetSemantics { }) {
            // With the size it has on Home, the card is laid out at that size and scaled to the box, so it shows what Home shows; the backdrop follows its corners.
            val scale = if (real != null) maxWidth.value / real.widthDp else 1f
            val shape = RoundedCornerShape(((if (real != null) FolioRadius.PANEL * scale else FolioRadius.NOTIFICATION.toFloat())).dp)
            Box(Modifier.fillMaxWidth().clip(shape).background(LocalAccent.current.fill.copy(alpha = .55f))) {
                if (real != null) ScaledPreview(real, scale, Modifier.clip(shape)) { BuiltinWidgetCard(id, -1) {} }
                else BuiltinWidgetCard(id, -1) {}
            }
            Box(Modifier.matchParentSize().pointerInput(Unit) {})
        }
    }
}

/**
 * One widget in the gallery, Apple's way: the preview large with no frame around it and a plus in its corner, the name under it, then what
 * the widget says about itself ([description], or the app's name when it says nothing) and how big it will be. The whole card adds it.
 */
@Composable
private fun GalleryCard(title: String, subtitle: String, detail: String, modifier: Modifier, dimmed: Boolean = false,
    description: String? = null, preview: @Composable () -> Unit) {
    Column(modifier.alpha(if (dimmed) .45f else 1f).padding(vertical = FolioSpace.SMALL.dp)) {
        Box {
            preview()
            if (!dimmed) Box(Modifier.align(Alignment.BottomEnd).padding(FolioSpace.SMALL.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        // Two lines each, so a narrow card or large text wraps the name and the size line instead of cutting them off.
        Text(title, color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = FolioSpace.COMPACT.dp, start = FolioSpace.HAIR.dp))
        Text(description?.takeIf { it.isNotBlank() } ?: subtitle, color = FolioColors.SecondaryLabel, fontSize = FolioType.FOOTNOTE.sp, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = FolioSpace.HAIR.dp))
        // Secondary, not fainter: at .45 on the picker's near-black the size line read about 4.3:1, under AA.
        Text(detail, color = FolioColors.SecondaryLabel, fontSize = FolioType.GROUP_LABEL.sp, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = FolioSpace.HAIR.dp, bottom = FolioSpace.HAIR.dp))
    }
}

/** The window width, in dp, from which the picker puts its app list beside the gallery (an unfolded Fold, a tablet). */
internal const val WIDE_PICKER_MIN_DP = 720

/** The app row's key for Folio's own widgets: not an app label, so no installed app can be mistaken for it. */
private const val FOLIO_WIDGETS = "\u0000folio"

/**
 * A row of app icons over the gallery. Tapping one shows only that app's widgets; tapping it again shows them all.
 * Every app is one icon here however many widgets it has, which is what keeps a large widget pack from being a wall.
 */
@Composable
private fun WidgetAppRow(apps: List<Pair<String, Bitmap?>>, selected: String?, labelOf: (String) -> String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(bottom = FolioSpace.COMPACT.dp).testTag("widget-app-row"),
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        items(apps, key = { it.first }) { (key, icon) ->
            val on = key == selected
            val label = labelOf(key)
            // Wider with larger text, and two lines, so "Calendar" is not cut to "Cale..." at 200%.
            Column(Modifier.width((72f * LocalDensity.current.fontScale.coerceIn(1f, 2f)).dp).clip(RoundedCornerShape(FolioRadius.PANEL.dp))
                .background(if (on) Color.White.copy(alpha = .16f) else Color.Transparent)
                .selectable(on, onClick = { onSelect(key) }, role = androidx.compose.ui.semantics.Role.Tab)
                .padding(vertical = FolioSpace.SMALL.dp).testTag("widget-app-${if (key == FOLIO_WIDGETS) "folio" else key}"),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                    icon?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                        ?: Icon(Icons.Rounded.Widgets, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                Text(label, color = if (on) Color.White else FolioColors.SecondaryLabel, fontSize = FolioType.GROUP_LABEL.sp, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = FolioSpace.HAIR.dp, start = 2.dp, end = 2.dp))
            }
        }
    }
}

/**
 * The wide picker's app list: "All widgets", then every app with its icon and how many widgets it has. The same keys and test tags as the
 * [WidgetAppRow] a phone shows, so choosing an app works the same; tapping the chosen one again (or All widgets) shows everything.
 */
@Composable
private fun WidgetAppList(apps: List<Pair<String, Bitmap?>>, selected: String?, bottomInset: Dp, labelOf: (String) -> String, countOf: (String) -> Int,
    allLabel: String, width: Dp = PICKER_LIST_DP.dp, endGap: Dp = FolioSpace.MEDIUM.dp, onSelect: (String?) -> Unit) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.foundation.lazy.LazyColumn(Modifier.width(width).fillMaxHeight().padding(end = endGap).edgeFade(listState, bottomInset + PICKER_FADE_DP.dp).testTag("widget-app-list"),
        state = listState, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = bottomInset + FolioSpace.XXL.dp)) {
        item(key = "all") {
            Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.ROW.dp))
                .background(if (selected == null) Color.White.copy(alpha = .16f) else Color.Transparent)
                .selectable(selected == null, onClick = { onSelect(null) }, role = androidx.compose.ui.semantics.Role.Tab)
                .padding(horizontal = FolioSpace.MEDIUM.dp).testTag("widget-app-all"), verticalAlignment = Alignment.CenterVertically) {
                Text(allLabel, color = Color.White, fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }
        items(apps, key = { it.first }) { (key, icon) ->
            val on = key == selected
            Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.ROW.dp))
                .background(if (on) Color.White.copy(alpha = .16f) else Color.Transparent)
                .selectable(on, onClick = { onSelect(key) }, role = androidx.compose.ui.semantics.Role.Tab)
                .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp)
                .testTag("widget-app-${if (key == FOLIO_WIDGETS) "folio" else key}"), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                    icon?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                        ?: Icon(Icons.Rounded.Widgets, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text(labelOf(key), color = Color.White, fontSize = FolioType.CALLOUT.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp))
                Text("${countOf(key)}", color = FolioColors.SecondaryLabel, fontSize = FolioType.SUBHEAD.sp)
            }
        }
    }
}

/** True when [words] (already lowercase and trimmed) is empty or appears in any of [texts]. */
internal fun matchesWidgetSearch(words: String, vararg texts: String): Boolean =
    words.isEmpty() || texts.any { it.lowercase().contains(words) }

/** The "No Widgets Found" message belongs only to a loaded gallery with nothing to show, Folio's own widgets included. */
internal fun galleryIsEmpty(loaded: Boolean, systemWidgets: Int, folioWidgets: Int): Boolean =
    loaded && systemWidgets == 0 && folioWidgets == 0

/** How far above the navigation inset a pane's fade starts, so a row that continues below dissolves well before the gesture bar. */
private const val PICKER_FADE_DP = 48

/**
 * How far the picker grows past its parent on each side, in pixels: the system bars, camera and side strip Home's own padding keeps clear of.
 * Growing back out lets the panel reach the screen's edges, so no strip of Home shows above it or under it.
 */
internal data class PickerBleed(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun width(parent: Int) = parent + left + right
    fun height(parent: Int) = parent + top + bottom

    companion object { val NONE = PickerBleed(0, 0, 0, 0) }
}

/** Sizes the panel to its parent plus [bleed] and places it back over the padding; touches there reach nothing, as the padding is empty. */
private fun Modifier.pickerBleed(bleed: PickerBleed): Modifier =
    if (bleed == PickerBleed.NONE) fillMaxSize() else fillMaxSize().layout { measurable, constraints ->
        val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(
            bleed.width(constraints.maxWidth), bleed.height(constraints.maxHeight)))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-bleed.left, -bleed.top) }
    }
