package com.mccal.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Readable app and folder names on any picture. Home has one ink for the whole screen ([HomeInk]); over Folio's own photo each
 * label also looks at the patch of the picture behind it and may use the other ink, or a stronger halo, so white names on a pale
 * sky over dark ground stay readable. Android's own wallpaper has pixels no app can read, so its labels keep Home's ink.
 */

/** WCAG contrast a label should reach against what is behind it, as the Discover card's headlines ([NEWS_INK_MIN_CONTRAST]). */
internal const val LABEL_INK_MIN_CONTRAST = 4.5f

/** A label with an automatic ink changes it only when the one it has falls under this: between this and 4.5:1 it stays put. */
internal const val LABEL_INK_FLIP_BELOW = 3f

/** The strongest halo a label gets, below the Big Clock's [CLOCK_SHADE_MAX]: a name is small, and a heavy halo would smudge it. */
internal const val LABEL_SHADE_MAX = .55f

/** The strongest a label's shadow gets (its normal one is .55 for white ink), and how wide it blurs. */
internal const val LABEL_HALO_ALPHA_MAX = .85f
internal const val LABEL_HALO_BLUR_MAX = 6f

/** How opaque the soft pill of Stronger label contrast is. */
internal const val LABEL_PILL_ALPHA = .35f

/** How far a [HomeInk.halo] takes the label's shadow from its normal one (0) to its strongest (1). */
internal fun labelHaloStrength(halo: Float): Float = if (halo <= 0f) 0f else (halo / LABEL_SHADE_MAX).coerceIn(0f, 1f)

internal fun labelInkLuminance(dark: Boolean): Float = (if (dark) FolioColors.SecondaryBackground else Color.White).luminance()

/**
 * The ink for a label over [region] when Home's ink is dark or white ([homeDark]): Home's own if its worst case reaches 4.5:1,
 * else the other one if that is better, else Home's.
 */
internal fun preferredLabelDark(homeDark: Boolean, region: RegionStats): Boolean {
    val own = worstCase(labelInkLuminance(homeDark), region)
    if (own >= LABEL_INK_MIN_CONTRAST) return homeDark
    return if (worstCase(labelInkLuminance(!homeDark), region) > own) !homeDark else homeDark
}

/**
 * How strong a halo a label in [dark] or white ink needs over [region], 0 when its worst case already reaches 4.5:1. White
 * ink dims the brightest 15% by [clockShade]'s math; dark ink lights the darkest 15% the same way. Never softer than
 * [CLOCK_SHADE_MIN] or stronger than [LABEL_SHADE_MAX].
 */
internal fun labelHalo(dark: Boolean, region: RegionStats): Float {
    val ink = labelInkLuminance(dark)
    if (worstCase(ink, region) >= LABEL_INK_MIN_CONTRAST) return 0f
    val wanted = if (dark) {
        // Light the darkest 15% until it holds 4.5:1 with the dark ink.
        val needed = LABEL_INK_MIN_CONTRAST * (ink + .05f) - .05f
        ((needed - region.p15) / (1f - region.p15).coerceAtLeast(.0001f)).coerceIn(0f, 1f)
    } else clockShade(region.p85).alpha
    return wanted.coerceIn(CLOCK_SHADE_MIN, LABEL_SHADE_MAX)
}

/** What a label draws with: [dark] ink, a [halo] (0 for none), and when [dark] last changed (null: not since it was first chosen). */
internal data class LabelInkChoice(val dark: Boolean, val halo: Float, val changedAt: Long? = null)

/**
 * The next choice for a label over [region], given the one it has ([current], null at first). With [automatic] ink the first
 * choice is [preferredLabelDark] and after that the label flips only when its ink has fallen under [LABEL_INK_FLIP_BELOW] and the
 * other is better, and not within [HOME_INK_HOLD_MS] of its last flip: a label never goes back and forth (WCAG 2.3.1). A hand-picked
 * Light or Dark ink never flips; it only gains the halo.
 */
internal fun nextLabelInk(current: LabelInkChoice?, homeDark: Boolean, automatic: Boolean, region: RegionStats, now: Long): LabelInkChoice {
    if (!automatic) return LabelInkChoice(homeDark, labelHalo(homeDark, region), current?.changedAt)
    if (current == null) return preferredLabelDark(homeDark, region).let { LabelInkChoice(it, labelHalo(it, region)) }
    val keeps = worstCase(labelInkLuminance(current.dark), region) >= LABEL_INK_FLIP_BELOW
    val wanted = if (keeps) current.dark else preferredLabelDark(homeDark, region)
    val held = current.changedAt?.let { now - it < HOME_INK_HOLD_MS } ?: false
    if (wanted == current.dark || held) return current.copy(halo = labelHalo(current.dark, region))
    return LabelInkChoice(wanted, labelHalo(wanted, region), changedAt = now)
}

/** What the picture behind every label cell was worked out for: the photo, the window's shape and where the labels sit. */
internal data class LabelGridKey(val photo: String, val aspectPermille: Int, val boxes: List<Int>)

private const val BOX_STEPS = 200f

/** [photo] is its identity and revision; [boxes] are fractions of the window, kept to a 200th so a nudge of a pixel is the same grid. */
internal fun labelGridKey(photo: String, windowAspect: Float, boxes: List<Rect>) = LabelGridKey(photo, (windowAspect * 1000f).toInt(),
    boxes.flatMap { listOf((it.left * BOX_STEPS).toInt(), (it.top * BOX_STEPS).toInt(), (it.right * BOX_STEPS).toInt(), (it.bottom * BOX_STEPS).toInt()) })

/** The last few grids worked out, so folding, a new page or coming back to Home does not read the photo again. */
internal object LabelRegionCache {
    private val entries = object : LinkedHashMap<LabelGridKey, List<RegionStats>>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LabelGridKey, List<RegionStats>>?) = size > 4
    }
    @Synchronized fun get(key: LabelGridKey): List<RegionStats>? = entries[key]
    @Synchronized fun put(key: LabelGridKey, value: List<RegionStats>) { entries[key] = value }
    @Synchronized fun clear() = entries.clear()
}

/**
 * Where each label of a [columns] by [rows] page sits, as fractions of the window, row by row (index = row * columns + column).
 * [cellX] and [rowTop] are in dp from the grid's corner, which is at [gridLeft], [gridTop] in the window ([windowWidth] by
 * [windowHeight] dp). A label starts [iconSize] plus a small gap under the top of its row and is [labelHeight] tall.
 */
internal fun labelBoxes(columns: Int, rows: Int, cellX: (Int, Int) -> Float, rowTop: (Int) -> Float, cellWidth: Float, gridLeft: Float, gridTop: Float,
    iconSize: Float, labelHeight: Float, windowWidth: Float, windowHeight: Float): List<Rect> {
    if (windowWidth <= 0f || windowHeight <= 0f) return emptyList()
    // A page beside the one shown (off the window) has no picture behind it yet: pending, not a squashed box at the edge.
    if (gridLeft < -1f || gridLeft >= windowWidth) return emptyList()
    return (0 until rows).flatMap { row -> (0 until columns).map { column ->
        val left = gridLeft + cellX(column, row)
        val top = gridTop + rowTop(row) + iconSize + FolioSpace.TINY
        Rect((left / windowWidth).coerceIn(0f, 1f), (top / windowHeight).coerceIn(0f, 1f),
            ((left + cellWidth) / windowWidth).coerceIn(0f, 1f), ((top + labelHeight) / windowHeight).coerceIn(0f, 1f))
    } }
}

/** How long an uncached grid waits before its stats are worked out, so the work does not land mid fold or page transition. */
internal const val LABEL_REGION_SETTLE_MS = 400L
private const val LABEL_SAMPLE_W = 144
private const val LABEL_SAMPLE_H = 256

/** One small bitmap and pixel array that every sample reuses; calls are serialized. */
private object LabelSampleBuffer {
    private val bitmap: Bitmap by lazy { Bitmap.createBitmap(LABEL_SAMPLE_W, LABEL_SAMPLE_H, Bitmap.Config.ARGB_8888) }
    private val pixels = IntArray(LABEL_SAMPLE_W * LABEL_SAMPLE_H)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** The [crop] of [source] scaled into the small bitmap, as pixels. The array is only valid inside [read]. */
    @Synchronized fun <T> use(source: Bitmap, crop: CropRect, read: (IntArray) -> T): T {
        bitmap.eraseColor(0)
        Canvas(bitmap).drawBitmap(source, AndroidRect(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height),
            AndroidRect(0, 0, LABEL_SAMPLE_W, LABEL_SAMPLE_H), paint)
        bitmap.getPixels(pixels, 0, LABEL_SAMPLE_W, 0, 0, LABEL_SAMPLE_W, LABEL_SAMPLE_H)
        return read(pixels)
    }
}

/**
 * Stats for the picture behind each of [boxes] (fractions of the window), from one small copy of [bitmap]. Home draws the picture
 * center-cropped to the window ([windowAspect], width over height), so the same crop is taken first. Off the main thread only.
 */
internal fun labelRegionStats(bitmap: Bitmap, boxes: List<Rect>, windowAspect: Float): List<RegionStats> {
    val cw = LABEL_SAMPLE_W; val ch = LABEL_SAMPLE_H
    val crop = centerCropRect(bitmap.width, bitmap.height, windowAspect)
    // The crop is drawn straight into one small reused bitmap: no full-size crop copy and no second scaled copy, so a fold or
    // unfold (a new grid) does not allocate a large block while the fold animation runs.
    return LabelSampleBuffer.use(bitmap, crop) { pixels -> boxes.map { box ->
        val x0 = (box.left * cw).toInt().coerceIn(0, cw - 1); val x1 = (box.right * cw).toInt().coerceIn(x0 + 1, cw)
        val y0 = (box.top * ch).toInt().coerceIn(0, ch - 1); val y1 = (box.bottom * ch).toInt().coerceIn(y0 + 1, ch)
        pixelRegionStats(pixels, cw, x0, y0, x1, y1)
    } }
}

/** Whether a page is being swiped right now: a label never changes ink during a swipe. */
internal val LocalHomeSwiping = staticCompositionLocalOf<() -> Boolean> { { false } }

/** The ink of the label in the cell being drawn, null to use Home's ([LocalHomeInk]). */
internal val LocalLabelInk = compositionLocalOf<HomeInk?> { null }

/** The stats behind a grid's labels, with the [key] and [boxes] they were worked out for. */
internal data class LabelRegionResult(val key: LabelGridKey, val boxes: List<Rect>, val stats: List<RegionStats>)

/**
 * What a page's labels have to go on: [stats] for the grid as it sits now, or null while that is pending (just moved, or still being
 * worked out; [boxes] then empty). A pending label keeps the ink it has instead of falling back to Home's and then flipping again.
 */
internal class LabelRegions(val stats: List<RegionStats>?, val boxes: List<Rect>)

/** [result] when it was worked out for [wanted], else null: stats for an old grid (before a fold, a row change) are never used. */
internal fun matchingLabelRegions(result: LabelRegionResult?, wanted: LabelGridKey?): LabelRegionResult? =
    result?.takeIf { wanted != null && it.key == wanted }

/** The grid's top as a step of [BOX_STEPS] of the window height, so motion under a step is not a new grid. */
internal fun quantizedGridTop(topDp: Float, windowHeightDp: Float): Int =
    if (windowHeightDp <= 0f) 0 else kotlin.math.round(topDp / windowHeightDp * BOX_STEPS).toInt()

/** The grid's corner as steps of [BOX_STEPS] of the window, so a page swiped across is a new grid and a nudge under a step is not. */
internal fun quantizedGridCorner(leftDp: Float, topDp: Float, windowWidthDp: Float, windowHeightDp: Float): Pair<Int, Int> =
    (if (windowWidthDp <= 0f) 0 else kotlin.math.round(leftDp / windowWidthDp * BOX_STEPS).toInt()) to quantizedGridTop(topDp, windowHeightDp)

/**
 * The stats of the picture behind each label of a grid, for Folio's own photo only ([enabled]); null for Android's wallpaper.
 * [boxesAt] gives the labels' boxes for a grid corner (dp), [gridLeft] and [gridTop] read it without composition observing it, so a grid that
 * moves every frame (the edit bar's room, scrolling, the folder step-back) does not recompose the page. The stats are worked out
 * off the main thread once per photo revision and grid ([LabelRegionCache]), after the grid has stopped moving; never per frame.
 */
@Composable
internal fun rememberLabelRegions(boxesAt: (Float, Float) -> List<Rect>, gridLeft: () -> Float, gridTop: () -> Float, windowAspect: Float,
    windowWidthDp: Float, windowHeightDp: Float, enabled: Boolean): LabelRegions? {
    val context = LocalContext.current
    val revision = LauncherBackgroundCache.revision.intValue
    val wanted = remember { mutableStateOf<LabelGridKey?>(null) }
    val result = remember { mutableStateOf<LabelRegionResult?>(null) }
    // Read in composition only when the matching result changes, not each time the wanted key moves with the grid.
    val current by remember { derivedStateOf { matchingLabelRegions(result.value, wanted.value) } }
    LaunchedEffect(revision, windowAspect, windowWidthDp, windowHeightDp, boxesAt, enabled) {
        wanted.value = null
        if (!enabled) return@LaunchedEffect
        // SharedPreferences and a file's date: once per revision, off the main thread.
        val identity = withContext(Dispatchers.IO) { launcherBackgroundIdentity(context) } ?: return@LaunchedEffect
        val photo = "$identity#$revision"
        var first = true
        snapshotFlow { quantizedGridCorner(gridLeft(), gridTop(), windowWidthDp, windowHeightDp) }.distinctUntilChanged().collectLatest {
            val boxes = boxesAt(gridLeft(), gridTop())
            val key = labelGridKey(photo, windowAspect, boxes)
            wanted.value = if (boxes.isEmpty()) null else key
            if (boxes.isEmpty()) return@collectLatest
            val settled = first
            first = false
            // A grid that just moved waits for it to stop; a new page or photo uses a cached grid at once.
            if (!settled) delay(LABEL_REGION_SETTLE_MS)
            LabelRegionCache.get(key)?.let { result.value = LabelRegionResult(key, boxes, it); return@collectLatest }
            // Not cached: let a fold or page transition settle first. Labels keep the ink they have meanwhile.
            if (settled) delay(LABEL_REGION_SETTLE_MS)
            val stats = withContext(Dispatchers.Default) {
                val bitmap = loadLauncherBackground(context)?.takeUnless { it.isRecycled } ?: return@withContext null
                runCatching { labelRegionStats(bitmap, boxes, windowAspect) }.getOrNull()?.also { LabelRegionCache.put(key, it) }
            } ?: return@collectLatest
            result.value = LabelRegionResult(key, boxes, stats)
        }
    }
    if (!enabled) return null
    return current?.let { LabelRegions(it.stats, it.boxes) } ?: LabelRegions(null, emptyList())
}

/** The dark-mode dim and scrims over a label, in 20ths, so the dim fading in does not give every label a new region each frame. */
internal fun quantizedShade(alpha: Float): Float = kotlin.math.round(alpha.coerceIn(0f, 1f) * 20f) / 20f

/**
 * The ink for the label over [region] ([HomeDarkening] already applied), or null to use Home's. It starts from Home's ink and
 * follows [nextLabelInk]; the choice is only updated while no page is being swiped, and the change fades through the same stepped
 * blend as Home's ink (a snap under Reduce Motion).
 */
@Composable
internal fun rememberLabelInk(region: RegionStats?): HomeInk? {
    val home = LocalHomeInk.current
    val swiping = LocalHomeSwiping.current
    var choice by remember { mutableStateOf<LabelInkChoice?>(null) }
    val shown = choice ?: region?.let { nextLabelInk(null, home.dark, home.automatic, it, 0L) }
    LaunchedEffect(region, home.dark, home.automatic) {
        // Pending (the grid moved, or its stats are still being worked out): keep the ink it has rather than flip twice.
        if (region == null) return@LaunchedEffect
        snapshotFlow { swiping() }.first { !it }
        choice = nextLabelInk(choice, home.dark, home.automatic, region, SystemClock.elapsedRealtime())
    }
    val fade = animateFloatAsState(if ((shown?.dark ?: home.dark)) 1f else 0f,
        if (LocalReduceMotion.current) snap() else tween(HOME_INK_FADE_MS), label = "label ink")
    val blend by remember(fade) { derivedStateOf { steppedBlend(fade.value) } }
    return shown?.let { home.copy(dark = it.dark, blend = blend, halo = it.halo) }
}
