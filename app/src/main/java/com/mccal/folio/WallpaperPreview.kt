package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.roundToInt

/*
 * The full-screen wallpaper preview (FeatureGate.WALLPAPER_PREVIEW; Lab: wallpaper-apple). Tapping art stages it, and while the
 * gate is open the staged picture is shown here under your real Home with Cancel and Set at the bottom, where a thumb is. Only Set
 * writes, and both buttons go through the controller's own cancelPendingArt and setPendingArt, so this holds no state of its own.
 *
 * A Dialog, not an inline Box: on the Fold8 an inline full-screen Box is clipped by the window's insets.
 * Reduce Motion: a plain fade. Otherwise one 240 ms fade and scale on opening, and the same reversed on Cancel or Back;
 * nothing loops or flashes (WCAG 2.3.1).
 */

/** How long the preview takes to appear, once. */
private const val PREVIEW_MS = 240

/** The first picture, or the sharp one, melting in over what the preview showed: long enough to read as a glide, too short to wait for. */
private const val PICTURE_FADE_MS = 70

/** The scale the preview grows from. */
private const val PREVIEW_FROM = .96f

/** The shape of one Home page as the Settings preview draws it (420 by 720), so a page can be fitted into a screen. */
private const val HOME_PAGE_ASPECT = 420f / 720f

/** Room kept under Home for the name, credit and buttons, so a wide screen's Home does not run under them. */
private const val WALLPAPER_CONTROLS_DP = 176

/** The same for the photo framing screen, which also has the Blur switch and a hint. */
private const val FRAME_CONTROLS_DP = 300

/** The line under a work's name: who made it and under what license, with whatever is blank left out. */
internal fun wallpaperCredit(artist: String, license: String): String =
    listOf(artist, license).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

/**
 * The power-of-two fraction to decode at so the picture still covers a [targetWidth] x [targetHeight] screen when cropped to fill
 * it: both sides stay at least as large as the screen's, so nothing is scaled up. 1 when the source is already no bigger.
 */
internal fun previewSampleSize(sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): Int {
    if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return 1
    var sample = 1
    while (sourceWidth / (sample * 2) >= targetWidth && sourceHeight / (sample * 2) >= targetHeight) sample *= 2
    return sample
}

/** Decodes [id] for the full-screen preview at the screen's size, from the same asset or file Home reads. Call off the main thread. */
internal fun backgroundPreviewBitmap(context: android.content.Context, id: String, screenWidth: Int, screenHeight: Int): Bitmap? = runCatching {
    // Folio's own piece with colors changed is drawn from its recipe at the size that covers the screen.
    tweakedArtBitmap(context, id, maxOf(screenWidth, screenHeight))?.let { return@runCatching it }
    fun options(bounds: android.graphics.BitmapFactory.Options) = android.graphics.BitmapFactory.Options().apply {
        inSampleSize = previewSampleSize(bounds.outWidth, bounds.outHeight, screenWidth, screenHeight)
    }
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (BackgroundLibrary.isBuiltIn(id)) {
        context.assets.open(BackgroundLibrary.assetPath(id)).use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        context.assets.open(BackgroundLibrary.assetPath(id)).use { android.graphics.BitmapFactory.decodeStream(it, null, options(bounds)) }
    } else {
        val path = BackgroundLibrary.artFile(context, id).absolutePath
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        android.graphics.BitmapFactory.decodeFile(path, options(bounds))
    }
}.getOrNull()

/**
 * The Home pages the full-screen preview draws, as the open Fold's Home lays them out (ExpandedWorkspace): on a screen wide enough
 * for two panes the page Home is on ([current]) is the right one and the left one is the page before it, or the unfolded-only
 * leading page when Home is on its first page, which is [LEADING_PAGE]. The first value is null on one pane (the cover screen), where
 * [current] is the only page. [current] is clamped, so a stale value cannot point outside Home.
 */
internal const val LEADING_PAGE = -1

internal fun previewHomePages(current: Int, homePages: Int, twoPanes: Boolean): Pair<Int?, Int> {
    val page = current.coerceIn(0, (homePages - 1).coerceAtLeast(0))
    return (if (twoPanes) page - 1 else null) to page
}

/** Room kept under the name for the Customize and Done toggle, when the piece can be customized. */
private const val CUSTOMIZE_TOGGLE_DP = 44

/** The way Home tells the open Fold from a phone-shaped screen: wider than tall shows two pages, and the color panel at the side. */
internal fun previewIsOpen(widthDp: Float, heightDp: Float) = widthDp > heightDp

/** Room Home leaves at the end side for the side panel: the panel, the screen's edge margin, and a gap between the two. */
internal const val TWEAK_SIDE_ROOM_DP = WALLPAPER_TWEAK_SIDE_MAX_WIDTH_DP + FolioSpace.XXL + FolioSpace.LARGE

/** The height of [pages] Home pages fitted into a [width] by [height] area without cropping or stretching one. */
internal fun homeFitHeight(width: Float, height: Float, pages: Int): Float = minOf(height, width / (HOME_PAGE_ASPECT * pages)).coerceAtLeast(0f)

/**
 * How large Home is drawn, as a fraction of its size without Customize, when Customize is [progress] of the way open (0 closed, 1 open)
 * and the color panel takes [end] from the end side and [bottom] from the bottom of a [width] by [height] area (any one unit). Never
 * larger than 1, and past either end of [progress] it holds, so a spring cannot push Home past where it settles.
 */
internal fun customizeHomeScale(width: Float, height: Float, pages: Int, end: Float, bottom: Float, progress: Float): Float {
    val full = homeFitHeight(width, height, pages)
    if (full <= 0f) return 1f
    val open = homeFitHeight((width - end).coerceAtLeast(0f), (height - bottom).coerceAtLeast(0f), pages) / full
    return 1f + (open.coerceAtMost(1f) - 1f) * progress.coerceIn(0f, 1f)
}

@Composable
internal fun WallpaperPreviewDialog(
    artId: String, thumbnail: () -> Bitmap?, sharp: () -> Bitmap?, state: LauncherState, onCancel: () -> Unit, onSet: () -> Unit,
    tweaks: () -> WallpaperTweaks = { WallpaperTweaks.NONE }, onTweaks: ((WallpaperTweaks) -> Unit)? = null,
) {
    val context = LocalContext.current
    // Folio's own pieces can have their colors changed here. On the open Fold the panel is a column at the end side and Home moves
    // over beside it; on a phone-shaped screen it opens under the name and Home shrinks to fit above it.
    val customizable = onTweaks != null && WallpaperRecipes.isCustomizable(artId)
    var customizing by remember { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    val art = produceState<Artwork?>(null, artId) { value = withContext(Dispatchers.IO) { BackgroundLibrary.find(context, artId) } }.value
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(if (reduceMotion) FolioMotion.FADE_MS else PREVIEW_MS)) }
    // Cancel and Back close it the way it opened, reversed: it fades and shrinks back a little (a fade with Reduce Motion), then
    // [onCancel] runs. Set still closes at once: the page that shows the preview takes it away as the wallpaper is set.
    val scope = rememberCoroutineScope()
    val exit = remember { SurfaceExit() }
    val cancel: () -> Unit = { if (exit.leave()) scope.launch { appear.exit(tween(if (reduceMotion) FolioMotion.FADE_MS else PREVIEW_MS), onCancel) } }
    RequestFastFrames(appear.isRunning)
    val description = stringResource(R.string.wallpaper_preview)
    // The pictures are read through these, never here: a slider makes a new picture many times a second, and only the picture
    // itself should redraw for it, not Home (the light or dark ink is worked out on the side and changes only when it flips).
    val tone = rememberPictureTone { sharp() ?: thumbnail() }.value

    // Opening and closing Customize: [room] moves Home and makes room for the panel, [fade] shows the panel. Both follow the toggle from
    // wherever they are, so a second tap mid-way turns them around. With Reduce Motion the room snaps and the panel only fades, and on
    // closing it fades out before the room closes, so it is never drawn over Home.
    val room = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(customizing, reduceMotion) {
        val target = if (customizing) 1f else 0f
        if (reduceMotion) {
            if (customizing) { room.snapTo(target); fade.animateTo(target, tween(FolioMotion.FADE_MS)) }
            else { fade.animateTo(target, tween(FolioMotion.FADE_MS)); room.snapTo(target) }
        } else coroutineScope {
            launch { fade.animateTo(target, FolioMotion.spring(FolioMotion.Sheet)) }
            room.animateTo(target, FolioMotion.spring(FolioMotion.Sheet))
        }
    }
    val panelShown by remember { derivedStateOf { customizing || fade.value > 0f || room.value > 0f } }
    // The panel's measured height, read only while drawing and laying out; the estimate stands in for the first frame.
    var panelHeight by remember { mutableIntStateOf(0) }

    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = androidx.compose.ui.platform.LocalView.current
        RequestFastFrames(appear.isRunning)
        // While it closes, its window takes no touches, so the page beneath answers at once and Set cannot be pressed on the way out.
        LaunchedEffect(view, exit.leaving) {
            if (exit.leaving) (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                ?.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .graphicsLayer {
                    alpha = appear.value
                    if (!reduceMotion) {
                        val s = PREVIEW_FROM + (1f - PREVIEW_FROM) * appear.value
                        scaleX = s; scaleY = s
                    }
                }
                .semantics { contentDescription = description }
                .testTag("wallpaper-preview-dialog"),
        ) {
            val side = previewIsOpen(maxWidth.value, maxHeight.value)
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val density = LocalDensity.current.density
            PreviewPicture(thumbnail, sharp)
            // Home has a scrim behind its text and so does this, so the bottom text and buttons read over a pale picture.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .25f), Color.Transparent, Color.Black.copy(alpha = .6f)))))

            // Edge to edge like Apple's: Home fills the screen and the name and buttons float over its bottom edge.
            RealHome(state, tone, (WALLPAPER_CONTROLS_DP + (if (customizable) CUSTOMIZE_TOGGLE_DP else 0)).dp,
                endRoom = if (customizable && side) TWEAK_SIDE_ROOM_DP.dp else 0.dp,
                bottomRoomPx = { if (side) 0f else (if (panelHeight > 0) panelHeight.toFloat() else WALLPAPER_TWEAK_PANEL_DP * density) + FolioSpace.SMALL * density },
                progress = { room.value })
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = FolioSpace.XXL.dp, vertical = FolioSpace.LARGE.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val panel = customizable && panelShown && onTweaks != null
                if (side) {
                    // Centered in the room above the name, at the end side, sliding in a little from that edge as it fades in.
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        if (panel && onTweaks != null) WallpaperTweakPanel(tweaks, onTweaks, maxWidth = WALLPAPER_TWEAK_SIDE_MAX_WIDTH_DP,
                            modifier = Modifier.graphicsLayer {
                                val shown = fade.value.coerceIn(0f, 1f)
                                alpha = shown
                                translationX = (1f - shown) * FolioSpace.XXL.dp.toPx() * (if (rtl) -1f else 1f)
                            })
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    // Opens upward from behind the name: the room it takes grows with [room], so the name, the buttons and Home move together.
                    if (panel && onTweaks != null) WallpaperTweakPanel(tweaks, onTweaks,
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                val shown = (placeable.height * room.value.coerceIn(0f, 1f)).roundToInt()
                                layout(placeable.width, shown) { placeable.place(0, shown - placeable.height) }
                            }
                            .graphicsLayer { alpha = fade.value.coerceIn(0f, 1f) }
                            .onSizeChanged { panelHeight = it.height })
                }
                if (art != null) {
                    Text(art.title, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = FolioSpace.MEDIUM.dp))
                    Text(wallpaperCredit(art.artist, art.license), color = Color.White.copy(alpha = .8f), fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (customizable) {
                    Text(
                        stringResource(if (customizing) R.string.done else R.string.customize), color = Color.White, fontSize = FolioType.FOOTNOTE.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { customizing = !customizing }
                            .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp).testTag("wallpaper-preview-customize"),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = FolioSpace.LARGE.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)) {
                    PreviewButton(stringResource(R.string.cancel), Color.White.copy(alpha = .22f), Color.White, "wallpaper-preview-cancel", cancel, Modifier.weight(1f))
                    PreviewButton(stringResource(R.string.set), LocalAccent.current.fill, Color.White, "wallpaper-preview-set", { if (!exit.leaving) onSet() }, Modifier.weight(1f))
                }
            }
        }
    }
}

/** A rectangle of a photo, in its own pixels: what the person framed. */
internal data class PhotoCrop(val left: Int, val top: Int, val width: Int, val height: Int) {
    fun fitsIn(bitmapWidth: Int, bitmapHeight: Int) =
        width > 0 && height > 0 && left >= 0 && top >= 0 && left + width <= bitmapWidth && top + height <= bitmapHeight
}

private const val MAX_FRAME_ZOOM = 5f

/** How far the picture may be moved at this zoom before an edge of it would show inside the screen. */
internal fun maxPan(container: Float, bitmap: Int, base: Float, zoom: Float) = ((bitmap * base * zoom - container) / 2f).coerceAtLeast(0f)

/**
 * The part of a photo showing on screen. The picture is first scaled to just cover the screen, then zoomed ([zoom], at least 1)
 * and moved ([offsetX], [offsetY] in screen pixels from its centered position), which is what the editor draws.
 */
internal fun photoCrop(containerWidth: Float, containerHeight: Float, bitmapWidth: Int, bitmapHeight: Int,
    zoom: Float, offsetX: Float, offsetY: Float): PhotoCrop {
    val base = maxOf(containerWidth / bitmapWidth, containerHeight / bitmapHeight)
    val scale = base * zoom.coerceAtLeast(1f)
    val visibleWidth = (containerWidth / scale).coerceAtMost(bitmapWidth.toFloat())
    val visibleHeight = (containerHeight / scale).coerceAtMost(bitmapHeight.toFloat())
    val centerX = bitmapWidth / 2f - offsetX / scale
    val centerY = bitmapHeight / 2f - offsetY / scale
    val left = (centerX - visibleWidth / 2f).coerceIn(0f, bitmapWidth - visibleWidth)
    val top = (centerY - visibleHeight / 2f).coerceIn(0f, bitmapHeight - visibleHeight)
    val width = visibleWidth.roundToInt().coerceIn(1, bitmapWidth)
    val height = visibleHeight.roundToInt().coerceIn(1, bitmapHeight)
    return PhotoCrop(left.roundToInt().coerceIn(0, bitmapWidth - width), top.roundToInt().coerceIn(0, bitmapHeight - height), width, height)
}

/**
 * Apple's Add Wallpaper step for a photo: the picture fills the screen under a drawn Home, pinch to zoom and drag to frame
 * it, then Set keeps what you framed. Cancel leaves the wallpaper as it was.
 */
@Composable
internal fun PhotoFrameDialog(photo: Bitmap, state: LauncherState, onCancel: () -> Unit, onSet: (PhotoCrop, PhotoAdjust) -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(if (reduceMotion) FolioMotion.FADE_MS else PREVIEW_MS)) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    // Blur and dim follow the sliders as they move: the GPU blurs the picture (Android 12 and up, which is all Folio runs on) and a
    // black layer dims it, so nothing is drawn ahead or waited for. Set saves a copy with the same amounts (see PhotoAdjust).
    var blur by remember { mutableFloatStateOf(0f) }
    var dim by remember { mutableFloatStateOf(0f) }
    val description = stringResource(R.string.wallpaper_preview)
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).graphicsLayer { alpha = appear.value }
            .semantics { contentDescription = description }.testTag("wallpaper-frame-dialog")) {
            val image = remember(photo) { photo.asImageBitmap() }
            // The whole picture is drawn at its covering size (zoom 1) and moved from the middle, which is what photoCrop reads back.
            Canvas(Modifier.fillMaxSize().onSizeChanged { area = it }
                    .graphicsLayer {
                        // Clamp repeats the picture's edge pixels, as the saved copy's blur does, so the edges do not go dark or see through.
                        renderEffect = if (blur > 0f) androidx.compose.ui.graphics.BlurEffect(
                            blurSigmaFraction(blur) * maxOf(size.width, size.height), blurSigmaFraction(blur) * maxOf(size.width, size.height),
                            androidx.compose.ui.graphics.TileMode.Clamp) else null
                    }
                    .pointerInput(photo) {
                        detectTransformGestures { centroid, pan, gestureZoom, _ ->
                            val width = area.width.toFloat(); val height = area.height.toFloat()
                            if (width <= 0f || height <= 0f) return@detectTransformGestures
                            val base = maxOf(width / photo.width, height / photo.height)
                            val next = (zoom * gestureZoom).coerceIn(1f, MAX_FRAME_ZOOM)
                            val ratio = next / zoom
                            // Zoom about the fingers, not the middle, then follow them.
                            val about = Offset(centroid.x - width / 2f, centroid.y - height / 2f)
                            val moved = (offset - about) * ratio + about + pan
                            val limitX = maxPan(width, photo.width, base, next); val limitY = maxPan(height, photo.height, base, next)
                            zoom = next
                            offset = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
                        }
                    }
            ) {
                val scale = maxOf(this.size.width / photo.width, this.size.height / photo.height) * zoom
                val width = photo.width * scale; val height = photo.height * scale
                val place = IntOffset(((this.size.width - width) / 2f + offset.x).roundToInt(), ((this.size.height - height) / 2f + offset.y).roundToInt())
                val placed = IntSize(width.roundToInt(), height.roundToInt())
                drawImage(image, dstOffset = place, dstSize = placed, filterQuality = FilterQuality.Medium)
            }
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dimAlpha(dim))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .25f), Color.Transparent, Color.Black.copy(alpha = .6f)))))
            RealHome(state, rememberPictureTone { photo }.value, FRAME_CONTROLS_DP.dp)
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = FolioSpace.XXL.dp, vertical = FolioSpace.LARGE.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(1f))
                PhotoAdjustPanel(blur, { blur = it }, dim, { dim = it })
                Text(stringResource(R.string.wallpaper_frame_hint), color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = FolioSpace.MEDIUM.dp))
                Row(Modifier.fillMaxWidth().padding(top = FolioSpace.LARGE.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)) {
                    PreviewButton(stringResource(R.string.cancel), Color.White.copy(alpha = .22f), Color.White, "wallpaper-frame-cancel", onCancel, Modifier.weight(1f))
                    PreviewButton(stringResource(R.string.set), LocalAccent.current.fill, Color.White, "wallpaper-frame-set",
                        { onSet(photoCrop(area.width.toFloat(), area.height.toFloat(), photo.width, photo.height, zoom, offset.x, offset.y), PhotoAdjust(blur, dim)) }, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Blur and Dim for the photo: two sliders that change the picture behind Home while they move, so icons can be made to stand out on a busy photo. */
@Composable
private fun PhotoAdjustPanel(blur: Float, onBlur: (Float) -> Unit, dim: Float, onDim: (Float) -> Unit) {
    Column(Modifier.padding(top = FolioSpace.MEDIUM.dp).widthIn(max = PHOTO_ADJUST_MAX_WIDTH_DP.dp).fillMaxWidth()
        .clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(Color.Black.copy(alpha = .6f))
        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp)) {
        AdjustSlider(stringResource(R.string.wallpaper_blur), blur, onBlur, "wallpaper-frame-blur")
        AdjustSlider(stringResource(R.string.wallpaper_dim), dim, onDim, "wallpaper-frame-dim")
    }
}

@Composable
private fun AdjustSlider(label: String, value: Float, onValue: (Float) -> Unit, tag: String) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, maxLines = 1, modifier = Modifier.width(72.dp))
        IosSlider(value, onValue, 0f..1f, Modifier.weight(1f).testTag(tag).semantics { contentDescription = label })
    }
}

/** On a wide screen the sliders stay a comfortable width. */
private const val PHOTO_ADJUST_MAX_WIDTH_DP = 520

/**
 * Home as it will be: your own icons, widgets, folders, status and dock, drawn by the same code as the Settings preview,
 * over the picture this screen already draws, so the art is judged under what will really sit on it. A phone-shaped
 * screen shows one page; a wide one (the unfolded Fold) shows two pages and one Side Bar, as the open Fold does.
 */
/**
 * The light or dark tone of the picture [picture] returns, for Automatic ink, as Home reads it once the picture is set (the same
 * WallpaperColors read), so dark text shows over a pale picture here too instead of the current wallpaper's white. Worked out on a
 * background thread for each new picture.
 *
 * The last tone is kept while the next one is worked out: a recolor slider changes the picture many times a second, and falling back to
 * the wallpaper in use each time showed that wallpaper's ink (dark text on a dark picture) between reads. And while pictures keep coming
 * only a flip between light and dark ink is passed on at once; the rest of the tone (its colors, which change with every step of a
 * slider) waits until the picture has rested for [TWEAK_SETTLE_MS]. Changing the tone redraws all of Home, so passing on every step
 * would redraw it for every picture.
 */
@Composable
private fun rememberPictureTone(picture: () -> Bitmap?): androidx.compose.runtime.State<WallpaperTone> {
    val current = LocalWallpaperTone.current
    val tone = remember { mutableStateOf(current) }
    val read by androidx.compose.runtime.rememberUpdatedState(picture)
    LaunchedEffect(Unit) {
        snapshotFlow { read() }.collectLatest { source ->
            if (source == null || source.isRecycled) return@collectLatest
            val next = withContext(Dispatchers.Default) { runCatching { android.app.WallpaperColors.fromBitmap(source).tone() }.getOrNull() }
                ?: return@collectLatest
            if (next.prefersDarkText == tone.value.prefersDarkText) delay(TWEAK_SETTLE_MS)
            if (next != tone.value) tone.value = next
        }
    }
    return tone
}

/**
 * The picture behind Home: the sharp one once it is decoded, the thumbnail until then (no blank frame). The first picture, and a sharp
 * one replacing the quick copy or the thumbnail, fade in over what was there. While a slider moves, each quick copy simply replaces the
 * last: two copies a step apart are nearly the same, so there is nothing to soften, and a fade per copy stacked several full-screen
 * pictures mid-fade and kept the color behind the finger. A snap with Reduce Motion. Nothing cuts between pictures that differ a lot.
 *
 * Read and drawn in the draw phase only, so a new picture redraws this layer and nothing else.
 */
@Composable
private fun PreviewPicture(thumbnail: () -> Bitmap?, sharp: () -> Bitmap?) {
    val reduceMotion = LocalReduceMotion.current
    var under by remember { mutableStateOf<Bitmap?>(null) }
    var over by remember { mutableStateOf<Bitmap?>(null) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(reduceMotion) {
        snapshotFlow { sharp() ?: thumbnail() }.collectLatest { next ->
            val first = under == null && over == null
            if (next == null || reduceMotion || !(first || next === sharp())) { under = next; over = null; return@collectLatest }
            // A fade cut short by a newer picture leaves its picture underneath, and the new one fades in over it.
            over?.let { under = it }
            over = next
            fade.snapTo(0f)
            fade.animateTo(1f, tween(PICTURE_FADE_MS))
            under = next; over = null
        }
    }
    Box(Modifier.fillMaxSize().drawBehind {
        under?.let { drawCovering(it, 1f) }
        over?.let { drawCovering(it, fade.value) }
    })
}

/** Draws [bitmap] centered and scaled to cover the whole area, cropping what does not fit, as ContentScale.Crop does. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCovering(bitmap: Bitmap, alpha: Float) {
    if (bitmap.isRecycled || alpha <= 0f || bitmap.width <= 0 || bitmap.height <= 0) return
    val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
    val width = bitmap.width * scale; val height = bitmap.height * scale
    drawImage(bitmap.asImageBitmap(), dstOffset = IntOffset(((size.width - width) / 2f).roundToInt(), ((size.height - height) / 2f).roundToInt()),
        dstSize = IntSize(width.roundToInt(), height.roundToInt()), alpha = alpha.coerceIn(0f, 1f))
}

/**
 * [endRoom] and [bottomRoomPx] are what the color panel takes at the end side and the bottom once Customize is fully open, and
 * [progress] how far open it is. They are read only while drawing: Home is laid out once at its size without the panel and scaled
 * into the room left, so opening the panel, or a slider moving, never lays out or recomposes Home.
 */
@Composable
private fun RealHome(state: LauncherState, tone: WallpaperTone, reserve: androidx.compose.ui.unit.Dp,
    endRoom: androidx.compose.ui.unit.Dp = 0.dp, bottomRoomPx: () -> Float = { 0f }, progress: () -> Float = { 0f }) {
    // Home's own darkening and "Darken behind text" shade, from the same code, over the whole screen: white labels on a pale
    // picture are only readable on Home because of it.
    val ink = homeInkFor(state.homeInk, tone.prefersDarkText)
    val dim = if (state.dimWallpaperDark && LocalDuoPalette.current.dark) .3f else 0f
    val scrim = HomeScrim.of(state.homeScrim, ink.dark, dim)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    CompositionLocalProvider(LocalWallpaperTone provides tone) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Open or closed is the screen's shape, not the room left above the controls: with a panel open that room is wider than
            // tall even on a phone, and a phone's Home must stay one page.
            val open = previewIsOpen(maxWidth.value, maxHeight.value)
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            if (scrim.draws) Box(Modifier.fillMaxSize().homeScrim(scrim))
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(bottom = reserve), contentAlignment = Alignment.TopCenter) {
                val pages = if (open) 2 else 1
                val (leftPage, rightPage) = previewHomePages(LocalPreviewPage.current, state.homePages, open)
                // Home keeps Today View in the leading pane's place when it is set to sit beside Home; that is not drawn here, so the
                // pane is left without apps (a page past the last one has none).
                val leftShown = if (leftPage == LEADING_PAGE && state.leftPage == "TODAY" && state.todayUnfolded == "BESIDE") state.homePages else leftPage
                // Home is drawn on a cover-sized page; fit as many of them as the room allows without cropping or stretching one.
                val height = homeFitHeight(maxWidth.value, maxHeight.value, pages).dp
                val areaWidth = constraints.maxWidth.toFloat(); val areaHeight = constraints.maxHeight.toFloat()
                Row(Modifier.graphicsLayer {
                    val p = progress().coerceIn(0f, 1f)
                    if (p > 0f) {
                        // Shrunk about its top middle, and moved toward the start by half the side room, so it stays centered in what is left.
                        val end = endRoom.toPx()
                        val s = customizeHomeScale(areaWidth, areaHeight, pages, end, bottomRoomPx(), p)
                        transformOrigin = TransformOrigin(.5f, 0f)
                        scaleX = s; scaleY = s
                        translationX = end / 2f * p * (if (rtl) 1f else -1f)
                    }
                }) {
                    if (open) {
                        MiniHomePreview(null, state, height, framed = false, sideBar = state.leftHanded, preset = state.expanded, page = leftShown ?: rightPage, background = false)
                        MiniHomePreview(null, state, height, framed = false, sideBar = !state.leftHanded, preset = state.expanded, page = rightPage, background = false)
                    } else {
                        MiniHomePreview(null, state, height, framed = false, background = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewButton(label: String, fill: Color, ink: Color, tag: String, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.defaultMinSize(minHeight = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.RAIL.dp)).background(fill)
            .clickable(onClick = onClick).semantics { role = Role.Button; contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = FolioSpace.COMPACT.dp)) }
}
