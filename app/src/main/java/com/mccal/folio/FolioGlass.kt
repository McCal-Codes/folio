package com.mccal.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer

/**
 * One glass language for every Folio overlay (Control Center, Notification Center, Spotlight,
 * pickers): a darker, more solid frost than the Home rail, so busy blurred icons behind never
 * compete with the content, plus a hairline light edge like iOS materials.
 */
internal object FolioGlass {
    /** Dim over the blurred Home behind an overlay. */
    val scrim = Color.Black.copy(alpha = .42f)
    /** Large tiles (Control Center modules). */
    val module = FolioColors.SecondaryBackground.copy(alpha = .76f)
    /** Cards and rows (notifications, Spotlight sections, search field). */
    val card = FolioColors.SurfaceCard.copy(alpha = .82f)
    /** Controls sitting on a card (inactive toggles, pills, chips). */
    val raised = Color.White.copy(alpha = .14f)
    /** Control Center, Frosted: smoky dark tiles that carry their own contrast, with no plate behind them (McCal 25 Oct 2026: "remove that darker background"). */
    val frostedTile = Color.Black.copy(alpha = .38f)
    /** Hairline edge that separates glass from glass. */
    val edge = BorderStroke(1.dp, Color.White.copy(alpha = .08f))
    /** Secondary text on glass. */
    val secondary = FolioColors.SecondaryLabel
}

/**
 * What sits behind an open folder (Home's folder panel and the App Library's category folder). The folder's title is drawn on
 * Home itself, above the card, so the dim has to be strong enough that Home's own text behind never competes with it, and the
 * card has to be nearly opaque so icons and names do not read through it. Home is blurred behind by the same mechanism the app
 * menu uses (a [LauncherSheets] entry); Reduce Transparency, and a missing window blur, get the stronger dim and a solid card.
 */
internal object FolderBackdrop {
    /** Dim behind an open folder. */
    const val SCRIM = .55f
    /** Dim when there is no blur to help: Reduce Transparency, or the system has window blur off. */
    const val SCRIM_SOLID = .78f
    /** Opacity of the folder's glass card. */
    const val CARD = .92f

    /** Home's blur is fully in once the folder has opened this far, so it leads the card instead of arriving after it. */
    const val BLUR_FULL_AT = .6f

    fun scrimAlpha(solid: Boolean): Float = if (solid) SCRIM_SOLID else SCRIM
    /** How much of Home's blurred picture shows for a folder that is [open] (0 to 1) of the way open; none without blur. */
    fun blurLevel(open: Float, solid: Boolean): Float = if (solid) 0f else (open / BLUR_FULL_AT).coerceIn(0f, 1f)
    fun cardAlpha(solid: Boolean): Float = if (solid) 1f else CARD
    fun scrim(solid: Boolean): Color = Color.Black.copy(alpha = scrimAlpha(solid))
    fun card(solid: Boolean): Color = FolioColors.SurfaceCard.copy(alpha = cardAlpha(solid))
}

/** Dark, iOS-like colors for Folio's sheets (settings, app options, setup). */
internal val FolioSheetColors = androidx.compose.material3.darkColorScheme(
    primary = FolioColors.BlueOnDark, onPrimary = Color.White,
    primaryContainer = FolioColors.BlueOnDark, onPrimaryContainer = Color.White,
    secondary = FolioColors.Cyan, onSecondary = Color.Black,
    secondaryContainer = FolioColors.MenuSurface, onSecondaryContainer = Color.White,
    surface = FolioColors.SecondaryBackground, onSurface = Color.White, onSurfaceVariant = FolioColors.LabelVariant,
    surfaceContainerLowest = FolioColors.SurfaceLowest, surfaceContainerLow = FolioColors.SecondaryBackground,
    surfaceContainer = FolioColors.SurfaceCard, surfaceContainerHigh = FolioColors.SheetSurface, surfaceContainerHighest = FolioColors.MenuSurface,
    outline = FolioColors.Outline, outlineVariant = FolioColors.OutlineVariant, error = FolioColors.Red,
)

/**
 * The sheets, menus or pages one Home screen has open. Each one holds its own entry for as long as it is on screen, so
 * Home can tell which are its own: a hand-counted number shared by every Home instance in the process let one instance's
 * sheet (stopped behind another) keep the other one blurred with nothing in front, until Folio was force-stopped.
 * Closing an entry twice does nothing, and [closeAllOf] clears whatever an instance leaves when it goes.
 */
internal class OpenWindows {
    class Entry internal constructor(internal val owner: Any?, internal val ownBlur: Boolean)

    private val entries = androidx.compose.runtime.mutableStateListOf<Entry>()

    /**
     * Something belonging to [owner] (the activity showing it) is now open; hand the result to [close] when it is not.
     * [ownBlur] is for a window that fades Home's blur with its own opening (see [MenuBlur]): it still counts as open, but Home
     * does not also blur for it on the overlay spring, which would arrive after the window and outlast it.
     */
    fun open(owner: Any?, ownBlur: Boolean = false): Entry = Entry(owner, ownBlur).also { entries.add(it) }
    fun close(entry: Entry) { entries.remove(entry) }
    fun closeAllOf(owner: Any?) { entries.removeAll { it.owner === owner } }
    fun isOpen(owner: Any?): Boolean = entries.any { it.owner === owner }
    /** True while [owner] has a window open that leaves Home's blur to the overlay spring. */
    fun wantsHomeBlur(owner: Any?): Boolean = entries.any { it.owner === owner && !it.ownBlur }
    fun anyOpen(): Boolean = entries.isNotEmpty()
}

/**
 * How much of Home's blurred picture something open over it wants (0 to 1), per activity. It hands over a function that reads its own
 * open progress, and Home reads it while it draws, so the blur moves in the same frame as the dim and the card instead of one
 * frame after a state change and a spring of its own (see [FolderBackdrop.blurLevel]).
 */
internal class HomeBlurLevels {
    private val sources = androidx.compose.runtime.mutableStateMapOf<Any, () -> Float>()
    fun level(owner: Any?): Float = owner?.let { sources[it] }?.invoke()?.coerceIn(0f, 1f) ?: 0f
    /** True while something of [owner]'s is registered, whatever its level. */
    fun active(owner: Any?): Boolean = owner != null && sources.containsKey(owner)
    internal fun register(owner: Any, source: () -> Float): () -> Unit {
        sources[owner] = source
        return { if (sources[owner] === source) sources.remove(owner) }
    }
}

/** An open folder's blur. Home reads it inside its own drawing, so Home redraws on each frame of the folder's opening. */
internal val FolderBlur = HomeBlurLevels()

/**
 * The held-icon menu's blur. Home lays its blurred picture over itself on a layer of its own and reads this only for that layer's
 * opacity, so the menu's 120 Hz opening changes one number a frame and Home is not drawn again (reading it inside Home's drawing,
 * as [FolderBlur] is, halved the menu's frame rate on a Fold).
 */
internal val MenuBlur = HomeBlurLevels()

/**
 * The opacity of Home's blurred picture for the held-icon menu. From the moment the menu registers ([active]) the picture is drawn at
 * one step of 255, too faint to see, so the phone has blurred Home once before the menu's first frame and the fade starts with the
 * menu's dim rather than a few frames after it. [hidden] is a full page or a Settings peek over Home, which show Home sharp or not at all.
 */
internal fun menuBlurAlpha(active: Boolean, level: Float, hidden: Boolean): Float =
    if (!active || hidden) 0f else level.coerceIn(MENU_BLUR_READY, 1f)

internal const val MENU_BLUR_READY = 1f / 255f

/** Gives the activity showing this composition [level] as the blur an open folder wants, for as long as the caller is on screen. */
@androidx.compose.runtime.Composable
internal fun RegisterFolderBlur(level: () -> Float) = RegisterHomeBlur(FolderBlur, level)

/** Gives the activity showing this composition [level] in [levels], for as long as the caller is on screen. */
@androidx.compose.runtime.Composable
internal fun RegisterHomeBlur(levels: HomeBlurLevels, level: () -> Float) {
    val owner = androidx.compose.ui.platform.LocalContext.current.asActivity() ?: return
    val latest = androidx.compose.runtime.rememberUpdatedState(level)
    androidx.compose.runtime.DisposableEffect(owner) { onDispose(levels.register(owner) { latest.value() }) }
}

/**
 * Draws Home's blurred picture over its sharp one by [level]: [blurred] holds a second copy of [home] with the blur on it, shown at
 * that opacity, so the blur fades in with the folder instead of switching on. The sharp picture is skipped once the blur is complete.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFolderBlur(
    home: androidx.compose.ui.graphics.layer.GraphicsLayer, blurred: androidx.compose.ui.graphics.layer.GraphicsLayer,
    effect: androidx.compose.ui.graphics.RenderEffect, level: Float,
) {
    if (level < 1f) drawLayer(home)
    if (level > 0f) {
        blurred.renderEffect = effect
        blurred.alpha = level
        blurred.record(size = home.size) { drawLayer(home) }
        drawLayer(blurred)
    }
}

/**
 * True when the overlay's blur starts fully on instead of a few frames into its spring: an overlay that [blurs] Home has just
 * replaced a window that was fading the blur itself ([ownBlurWasOpen], the held-icon menu), so the blur carries straight over.
 */
internal fun overlayBlursFromStart(blurs: Boolean, ownBlurWasOpen: Boolean): Boolean = blurs && ownBlurWasOpen

/** Open while any launcher sheet is up, so Home blurs behind it like the other overlays. */
internal val LauncherSheets = OpenWindows()

/** Full-screen pages (Setup, Settings pages): nothing behind them is visible, so Home skips its blur while one is up. */
internal val LauncherPages = OpenWindows()

/** Holds an entry in [windows] for the activity showing this composition while the caller is on screen. */
@androidx.compose.runtime.Composable
internal fun RegisterOpenWindow(windows: OpenWindows, active: Boolean = true, ownBlur: Boolean = false) {
    val owner = androidx.compose.ui.platform.LocalContext.current.asActivity()
    androidx.compose.runtime.DisposableEffect(owner, active) {
        val entry = if (active) windows.open(owner, ownBlur) else null
        onDispose { entry?.let(windows::close) }
    }
}

/** How far a back swipe has gone over the full-screen Settings page (0–1), for predictive back. */
internal val SheetBackProgress = androidx.compose.runtime.mutableFloatStateOf(0f)

/** A Home layout slider being dragged in Settings, with its bounds in the Settings window (see [SettingsPeek]). */
internal data class PeekSlider(val label: String, val valueLabel: String, val fraction: Float, val bounds: androidx.compose.ui.geometry.Rect)

/** Set while a Home layout slider is dragged: Settings fades so the real Home shows the change, like iOS. */
internal val SettingsPeek = androidx.compose.runtime.mutableStateOf<PeekSlider?>(null)

/**
 * Top-safe insets that respect the real camera cutout. Folio hides the status bar on Home, which
 * makes `statusBarsPadding()` zero, so content slid under the camera; the display cutout is still
 * reported while bars are hidden, so union both.
 */
internal val WindowInsets.Companion.folioSafeTop: WindowInsets
    @androidx.compose.runtime.Composable get() = WindowInsets.statusBars.union(WindowInsets.displayCutout).union(rememberHiddenCameraInsets())

/** Per-folder tint colors, provided from saved settings. */
internal val LocalFolderColors = androidx.compose.runtime.compositionLocalOf { emptyMap<String, Long>() }

/** Velvet/ColorFlow tint options, provided from settings. */
@androidx.compose.runtime.Immutable
internal data class TintOptions(
    val notifications: Boolean = false,
    val media: Boolean = true,
    val notificationAppRow: Boolean = true,
    val mediaIsland: Boolean = true,
    val appMenu: Boolean = true,
    val islandNotifications: Boolean = true,
    /** Palette's strength, as a multiple of what it was before it had a setting, and the packages it leaves alone. */
    val palette: Float = 1f,
    val plain: Set<String> = emptySet(),
    /** The colors picked for an app by its package, in place of its icon's. */
    val own: Map<String, Int> = emptyMap(),
    val album: AlbumTint = AlbumTint(),
    val mediaCabinet: Boolean = true,
)
internal val LocalTintOptions = androidx.compose.runtime.staticCompositionLocalOf { TintOptions() }

/** The tint choices for the screen a window of this size is: Home and the panels drawn over other apps read them the same way. */
internal fun tintOptionsFor(state: LauncherState, wide: Boolean): TintOptions {
    val screen = screenFor(wide)
    val options = state.tweakOptions
    val paletteOn = FeatureScopes.on(state.featureScopes, PALETTE_ID, state.tintNotifications, screen)
    val afterglowOn = FeatureScopes.on(state.featureScopes, AFTERGLOW_ID, state.tintMedia, screen)
    return TintOptions(
        notifications = paletteOn && TweakOptions.on(options, PALETTE_ID, "cards"),
        media = afterglowOn && TweakOptions.on(options, AFTERGLOW_ID, "card"),
        notificationAppRow = FeatureScopes.on(state.featureScopes, "notificationAppRow", state.notificationAppRow, screen),
        mediaIsland = afterglowOn && TweakOptions.on(options, AFTERGLOW_ID, "island"),
        appMenu = paletteOn && TweakOptions.on(options, PALETTE_ID, "appMenu"),
        islandNotifications = paletteOn && TweakOptions.on(options, PALETTE_ID, "island"),
        palette = paletteStrength(options),
        plain = TweakOptions.apps(options, PALETTE_ID, "plain"),
        own = TweakOptions.appColors(TweakOptions.value(options, PALETTE_ID, "colors")),
        album = albumTint(options),
        mediaCabinet = afterglowOn && TweakOptions.on(options, AFTERGLOW_ID, "cabinet"),
    )
}

/** How strong Home's glass is: widget frost and the outline around widgets and Side Bar capsules (Settings › Glass). */
internal data class GlassLook(val widget: Float = .26f, val outline: Float = .16f) {
    val outlineColor get() = androidx.compose.ui.graphics.Color.White.copy(alpha = outline)
}
internal val LocalGlassLook = androidx.compose.runtime.staticCompositionLocalOf { GlassLook() }

/** Settings › Home Screen & Dock › Folders. */
enum class FolderBackground(@androidx.annotation.StringRes val label: Int) { GLASS(R.string.glass), SOLID(R.string.solid), CLEAR(R.string.clear) }
internal data class FolderLook(val columns: Int = 0, val background: FolderBackground = FolderBackground.GLASS)
internal val LocalFolderLook = androidx.compose.runtime.staticCompositionLocalOf { FolderLook() }

/** App name size on Home (Settings › Icons & Side Bar). */
enum class LabelSize(@androidx.annotation.StringRes val label: Int, val sp: Float, val lineSp: Float) { SMALL(R.string.small, 10f, 13f), STANDARD(R.string.standard, 11f, 14f), LARGE(R.string.large, 13f, 16f) }
internal val LocalLabelSize = androidx.compose.runtime.staticCompositionLocalOf { LabelSize.STANDARD }

/**
 * Animation Speed (Settings › Gestures & Actions): scales the stiffness of Folio's springs, so panels, folders, menus
 * and page snaps all move faster or slower together. Android's Remove animations still turns motion off.
 */
enum class MotionSpeed(@androidx.annotation.StringRes val label: Int, val factor: Float) {
    RELAXED(R.string.relaxed, .55f), STANDARD(R.string.standard, 1f), SNAPPY(R.string.snappy, 1.8f);
    companion object {
        @Volatile var current: MotionSpeed = STANDARD
        fun <T> spring(dampingRatio: Float, stiffness: Float, visibilityThreshold: T? = null) =
            androidx.compose.animation.core.spring(dampingRatio = dampingRatio, stiffness = stiffness * current.factor, visibilityThreshold = visibilityThreshold)
    }
}

/**
 * Soft edges on scrolling content, like iOS: rows fade out toward an edge where there's more to scroll. The fade
 * follows an eased curve rather than a straight ramp, and grows in over the first [size] of scrolling instead of
 * popping in, so a list at rest (or barely nudged) keeps crisp first and last rows. [top] and [bottom] return how much
 * of each fade to show, from 0 to 1, given the fade depth in pixels.
 */
internal fun androidx.compose.ui.Modifier.edgeFade(top: (Float) -> Float, bottom: (Float) -> Float,
    size: androidx.compose.ui.unit.Dp = 28.dp, bottomSize: androidx.compose.ui.unit.Dp = size): androidx.compose.ui.Modifier =
    // An offscreen layer only while an edge is actually fading, so a list at rest draws normally.
    graphicsLayer {
        val px = size.toPx()
        compositingStrategy = if (top(px) > 0f || bottom(bottomSize.toPx()) > 0f) androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            else androidx.compose.ui.graphics.CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val px = size.toPx().coerceAtMost(this.size.height / 3f)
        val pxB = bottomSize.toPx().coerceAtMost(this.size.height / 3f)
        val t = top(px).coerceIn(0f, 1f)
        val b = bottom(pxB).coerceIn(0f, 1f)
        if (t > 0f) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(*fadeStops(t, towardEnd = false), startY = 0f, endY = px),
            size = androidx.compose.ui.geometry.Size(this.size.width, px), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (b > 0f) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(*fadeStops(b, towardEnd = true),
            startY = this.size.height - pxB, endY = this.size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, this.size.height - pxB),
            size = androidx.compose.ui.geometry.Size(this.size.width, pxB), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Mask stops for one fade: fully kept away from the edge, easing (smoothstep) down to 1 − [amount] at the edge. */
private fun fadeStops(amount: Float, towardEnd: Boolean): Array<Pair<Float, Color>> = Array(FADE_STEPS + 1) { i ->
    val s = i / FADE_STEPS.toFloat()
    val fromEdge = if (towardEnd) 1f - s else s
    val eased = fromEdge * fromEdge * (3f - 2f * fromEdge)
    s to Color.Black.copy(alpha = (1f - amount) + amount * eased)
}

private const val FADE_STEPS = 6

internal fun androidx.compose.ui.Modifier.edgeFade(state: androidx.compose.foundation.ScrollState) =
    edgeFade({ px -> state.value / px }, { px -> if (state.maxValue == Int.MAX_VALUE) 0f else (state.maxValue - state.value) / px })

internal fun androidx.compose.ui.Modifier.edgeFade(state: androidx.compose.foundation.lazy.LazyListState, size: androidx.compose.ui.unit.Dp = 28.dp,
    bottomSize: androidx.compose.ui.unit.Dp = size,
    /** False where the top edge is drawn another way ([topEdgeBlur]). */
    fadeTop: Boolean = true) =
    edgeFade({ px -> if (fadeTop) scrolledPast(state, px) else 0f }, { px ->
        val info = state.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return@edgeFade 0f
        if (last.index < info.totalItemsCount - 1) 1f
        else (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset) / px
    }, size, bottomSize = bottomSize)

/** How far a list has scrolled past its top, as a share of [px]: 0 at the top, 1 once that much has gone by. */
private fun scrolledPast(state: androidx.compose.foundation.lazy.LazyListState, px: Float): Float =
    if (state.firstVisibleItemIndex > 0) 1f else if (px <= 0f) 0f else (state.firstVisibleItemScrollOffset / px).coerceIn(0f, 1f)

/** The blur of [topEdgeBlur], and the share of its band, from the top, over which the blurred rows then fade away. */
internal const val EDGE_BLUR_DP = 10
internal const val EDGE_BLUR_FADE_PART = .45f
/** Above this share of the band (from the top) rows are fully blurred; below it they ease back to sharp at the band's lower end. */
internal const val EDGE_BLUR_FULL_PART = .4f

/**
 * How much of the blurred picture shows at [fromTop] (0 at the list's top edge, 1 at the band's lower end) once the list has
 * scrolled [amount] (0 to 1) past its top: all of it near the edge, easing (smoothstep) to none where the band ends.
 */
internal fun edgeBlurLevel(fromTop: Float, amount: Float): Float {
    val s = ((1f - fromTop.coerceIn(0f, 1f)) / (1f - EDGE_BLUR_FULL_PART)).coerceIn(0f, 1f)
    return amount.coerceIn(0f, 1f) * s * s * (3f - 2f * s)
}

private fun blurStops(amount: Float): Array<Pair<Float, Color>> = Array(FADE_STEPS + 1) { i ->
    val s = i / FADE_STEPS.toFloat()
    s to Color.Black.copy(alpha = edgeBlurLevel(s, amount))
}

/**
 * A scrolling list's top edge without the see-through rows of [edgeFade]: rows blur as they leave, the way the iPhone's App
 * Library does it, and only the last part, already fully blurred, fades away. With the list at its top nothing is drawn
 * differently and there is no extra layer. Only a strip [band] tall is blurred, so scrolling costs a strip, not the list.
 * Reduce Transparency keeps the plain fade, and so does a phone that cannot blur (the blurred picture is then the sharp one).
 */
@androidx.compose.runtime.Composable
internal fun androidx.compose.ui.Modifier.topEdgeBlur(state: androidx.compose.foundation.lazy.LazyListState,
    band: androidx.compose.ui.unit.Dp): androidx.compose.ui.Modifier {
    if (LocalSolidGlass.current) return edgeFade({ px -> scrolledPast(state, px) }, { 0f }, band)
    val content = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val blurred = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val masked = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { EDGE_BLUR_DP.dp.toPx() }
    val effect = androidx.compose.runtime.remember(blurPx) {
        androidx.compose.ui.graphics.BlurEffect(blurPx, blurPx, androidx.compose.ui.graphics.TileMode.Clamp)
    }
    return graphicsLayer {
        // An offscreen layer only while the edge is at work, so a list at its top draws normally.
        compositingStrategy = if (scrolledPast(state, band.toPx()) > 0f) androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            else androidx.compose.ui.graphics.CompositingStrategy.Auto
    }.drawWithContent {
        val px = band.toPx().coerceAtMost(size.height / 3f)
        val amount = scrolledPast(state, px)
        if (amount <= 0f || px < 1f) { drawContent(); return@drawWithContent }
        content.record { this@drawWithContent.drawContent() }
        drawLayer(content)
        val strip = androidx.compose.ui.geometry.Size(size.width, px)
        val stops = blurStops(amount)
        // The sharp rows give way over the band by exactly as much as the blurred ones come in, so no sharp edge shows through.
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(*stops, startY = 0f, endY = px), size = strip,
            blendMode = androidx.compose.ui.graphics.BlendMode.DstOut)
        // Blurred a little past the band, so the blur's own edge falls where the mask has already let go.
        blurred.renderEffect = effect; blurred.clip = true
        blurred.record(size = androidx.compose.ui.unit.IntSize(size.width.toInt(), (px + blurPx * 2).toInt())) { drawLayer(content) }
        masked.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen; masked.clip = true
        masked.record(size = androidx.compose.ui.unit.IntSize(size.width.toInt(), px.toInt())) {
            drawLayer(blurred)
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(*stops, startY = 0f, endY = px),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
        drawLayer(masked)
        // The last part, where every row is already fully blurred, fades away, so the list has no cut line at its top.
        val fade = px * EDGE_BLUR_FADE_PART
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(*fadeStops(amount, towardEnd = false), startY = 0f, endY = fade),
            size = androidx.compose.ui.geometry.Size(size.width, fade), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }
}

internal fun androidx.compose.ui.Modifier.edgeFade(state: androidx.compose.foundation.lazy.grid.LazyGridState,
    bottomSize: androidx.compose.ui.unit.Dp = 28.dp) =
    edgeFade({ px -> if (state.firstVisibleItemIndex > 0) 1f else state.firstVisibleItemScrollOffset / px }, { px ->
        val info = state.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return@edgeFade 0f
        if (last.index < info.totalItemsCount - 1) 1f
        else (last.offset.y + last.size.height + info.afterContentPadding - info.viewportEndOffset) / px
    }, bottomSize = bottomSize)

/** Horizontal edge fade for scrollable rows or docks. */
internal fun androidx.compose.ui.Modifier.horizontalEdgeFade(
    state: androidx.compose.foundation.ScrollState,
    size: androidx.compose.ui.unit.Dp = 20.dp,
): androidx.compose.ui.Modifier =
    graphicsLayer {
        val px = size.toPx()
        val left = if (state.value > 0) (state.value / px).coerceIn(0f, 1f) else 0f
        val right = if (state.maxValue > state.value) ((state.maxValue - state.value) / px).coerceIn(0f, 1f) else 0f
        compositingStrategy = if (left > 0f || right > 0f) androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            else androidx.compose.ui.graphics.CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val px = size.toPx().coerceAtMost(this.size.width / 4f)
        val l = (state.value / px).coerceIn(0f, 1f)
        val r = (if (state.maxValue == Int.MAX_VALUE) 0f else (state.maxValue - state.value) / px).coerceIn(0f, 1f)
        if (l > 0f) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(*fadeStops(l, towardEnd = false), startX = 0f, endX = px),
            size = androidx.compose.ui.geometry.Size(px, this.size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (r > 0f) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(*fadeStops(r, towardEnd = true),
            startX = this.size.width - px, endX = this.size.width),
            topLeft = androidx.compose.ui.geometry.Offset(this.size.width - px, 0f),
            size = androidx.compose.ui.geometry.Size(px, this.size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** verticalScroll with soft edges (see edgeFade). */
internal fun androidx.compose.ui.Modifier.fadingVerticalScroll() = composed {
    val state = androidx.compose.foundation.rememberScrollState()
    edgeFade(state).verticalScroll(state)
}

/** The same on a scroll state the caller owns, for a page that has to scroll itself (a held control near its edge, Control Center's editor). */
internal fun androidx.compose.ui.Modifier.fadingVerticalScroll(state: androidx.compose.foundation.ScrollState) = edgeFade(state).verticalScroll(state)

/** Reduce Transparency is in effect (the setting, or Android's high contrast): glass controls show as nearly solid. */
internal val LocalSolidGlass = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Android 14+ high contrast (Settings › Accessibility › Contrast). Earlier versions don't expose it, so it's off. */
@androidx.compose.runtime.Composable
internal fun rememberSystemHighContrast(): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 34) return false
    val context = androidx.compose.ui.platform.LocalContext.current
    val ui = androidx.compose.runtime.remember { context.getSystemService(android.app.UiModeManager::class.java) }
    val contrast = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(ui?.contrast ?: 0f) }
    androidx.compose.runtime.DisposableEffect(ui) {
        val listener = android.app.UiModeManager.ContrastChangeListener { contrast.floatValue = it }
        ui?.addContrastChangeListener(context.mainExecutor, listener)
        onDispose { ui?.removeContrastChangeListener(listener) }
    }
    // Android's levels are 0 (standard), 0.5 (medium) and 1 (high).
    return contrast.floatValue >= .5f
}
