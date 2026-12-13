package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The tap-anywhere-else backdrop behind a sheet, menu or card. TalkBack reads it as a button named Dismiss instead of a
 * blank full-screen control (A11Y-6); sighted taps behave as before, with no ripple.
 */
@Composable
internal fun dismissScrim(onDismiss: () -> Unit): Modifier {
    val label = androidx.compose.ui.res.stringResource(R.string.dismiss)
    return Modifier
        .clickable(androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null,
            role = androidx.compose.ui.semantics.Role.Button, onClick = onDismiss)
        .semantics { contentDescription = label }
}

/**
 * Fades or slides an overlay into place, and never leaves it invisible.
 *
 * These entrances run on the frame clock, which stops while Folio isn't drawing. A sheet opened just as Folio went
 * behind a system permission screen could stay at its starting value: fully transparent, or slid off screen. The
 * window was still there and still took every tap, so Home sat blurred behind an overlay nobody could see or close,
 * until the phone restarted. The timeout here puts the overlay in place even when no frame ever arrived.
 */
@Composable
internal fun rememberEntrance(spring: Pair<Float, Float>, from: Float = 0f, to: Float = 1f, scenario: PerfScenario? = null) =
    rememberEntrance(stiffness = spring.second, dampingRatio = spring.first, from = from, to = to, scenario = scenario)

@Composable
/** [scenario] tells the Performance log what these frames are, so a slow sheet or menu shows up by name. */
internal fun rememberEntrance(stiffness: Float, dampingRatio: Float = 1f, from: Float = 0f, to: Float = 1f, scenario: PerfScenario? = null):
    androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val reduceMotion = LocalReduceMotion.current
    val entrance = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (reduceMotion) to else from) }
    // The animation runs in the composition, which is where the frame clock lives.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // With the motion pass on, an entrance follows Settings › Gestures › Animation Speed like every other spring.
        scenario?.let(PerfLog::begin)
        try {
            entrance.animateTo(to, if (FolioMotion.v2) MotionSpeed.spring(dampingRatio, stiffness)
                // motion-ratchet: the old entrance, kept as it was while the 0.6.9 motion pass is off.
                else androidx.compose.animation.core.spring(dampingRatio = dampingRatio, stiffness = stiffness)) // motion-ratchet
        } finally { scenario?.let(PerfLog::end) }
    }
    // The timeout must not depend on frames, so it runs on the main thread alone. Snapping cancels the animation.
    DisposableEffect(Unit) {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate)
        scope.launch { kotlinx.coroutines.delay(ENTRANCE_TIMEOUT_MS); if (entrance.value != to) entrance.snapTo(to) }
        onDispose { scope.cancel() }
    }
    return entrance
}

private const val ENTRANCE_TIMEOUT_MS = 900L

/**
 * Reduce Motion's entrance, used next to [rememberEntrance]: with Reduce Motion on, the entrance starts in place and this
 * fades the surface in over [FolioMotion.FADE_MS]; with it off this stays at 1. Like the entrance, it never leaves the
 * surface invisible when frames stop.
 */
@Composable
internal fun rememberReducedFade(): androidx.compose.runtime.State<Float> {
    val reduceMotion = LocalReduceMotion.current
    val fade = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (reduceMotion) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (fade.value < 1f) fade.animateTo(1f, androidx.compose.animation.core.tween(FolioMotion.FADE_MS)) }
    DisposableEffect(Unit) {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate)
        scope.launch { kotlinx.coroutines.delay(ENTRANCE_TIMEOUT_MS); if (fade.value != 1f) fade.snapTo(1f) }
        onDispose { scope.cancel() }
    }
    return fade.asState()
}

/**
 * A 0–1 overlay progress that springs to [target] and, like [rememberEntrance], snaps there if frames stall (Folio in
 * the background, a stuck window), so a closed panel can never stay on screen or leave Home blurred.
 */
@Composable
internal fun rememberSettlingProgress(target: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>,
    /** Longer than the slowest Animation Speed takes to settle, so a normal close never jumps. */
    timeoutMs: Long = 1_500L): androidx.compose.runtime.State<Float> {
    val progress = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(target) }
    androidx.compose.runtime.LaunchedEffect(target) { progress.animateTo(target, spec) }
    DisposableEffect(target) {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate)
        scope.launch { kotlinx.coroutines.delay(timeoutMs); if (progress.value != target) progress.snapTo(target) }
        onDispose { scope.cancel() }
    }
    return progress.asState()
}

/**
 * Folio's sheet: same API as Material's ModalBottomSheet (this package-level function shadows the
 * star-imported one in launcher files), but dark iOS-style glass, a slim handle, and Home blurred behind.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    /** iOS Settings-style full-screen page that slides in, instead of a bottom sheet. */
    fullScreen: Boolean = false,
    /** Widest the sheet gets when shown as a centered form sheet on a regular-size screen. */
    formWidth: androidx.compose.ui.unit.Dp = 560.dp,
    /** Leave Home sharp behind a bottom sheet (a light scrim, no blur), for a sheet that changes how Home looks and should be seen doing it. */
    keepHomeSharp: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!keepHomeSharp) RegisterOpenWindow(LauncherSheets)
    if (fullScreen) { FullScreenPage(onDismissRequest, content); return }
    // Regular size (inner screen, either orientation): an iPad-style form sheet centered over Home instead of a stretched bottom sheet.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    if (configuration.fitsRegularHomeLayout()) {
        FormSheet(onDismissRequest, properties.shouldDismissOnBackPress, formWidth, modifier, content, lightScrim = keepHomeSharp); return
    }
    MaterialTheme(colorScheme = FolioSheetColors, typography = MaterialTheme.typography) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = FolioColors.SecondaryBackground.copy(alpha = .97f), contentColor = Color.White,
            scrimColor = Color.Black.copy(alpha = if (keepHomeSharp) .08f else .35f),
            dragHandle = { Box(Modifier.padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.SNUG.dp).size(width = 36.dp, height = 5.dp)
                .background(Color.White.copy(alpha = .3f), RoundedCornerShape(3.dp))) },
            properties = properties, content = {
                // The sheet is its own window; hide the status bar there too so Home stays edge to edge.
                val view = androidx.compose.ui.platform.LocalView.current
                androidx.compose.runtime.LaunchedEffect(view) {
                    (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                        androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                        }
                    }
                }
                content()
            },
        )
    }
}

/**
 * A Compose Dialog that keeps what its content saved (rememberSaveable) when Compose builds its window again.
 *
 * Compose throws a Dialog's window away and makes a new one when the density changes, which is what Display size in
 * Android's settings does, and everything remembered inside it goes with the old window. The Market and Settings live in
 * a dialog, so they came back on the Market's Featured tab with the page gone. Their saved state is held here, above the
 * window, and handed to the new one.
 */
@Composable
internal fun FolioDialog(onDismissRequest: () -> Unit, properties: androidx.compose.ui.window.DialogProperties = androidx.compose.ui.window.DialogProperties(),
    content: @Composable () -> Unit) {
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        holder.SaveableStateProvider("folio-dialog") { content() }
    }
}

/**
 * No dim of Android's own for the Dialog window this is composed in, set before the window's first frame. Set in a LaunchedEffect
 * it arrives a frame late: Android's dim shows, is taken away, and the panel's own scrim then fades in (dark, bright, dark; beta 9).
 */
@Composable
internal fun NoSystemDim() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) { (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f); onDispose { } }
}

/** A dialog window's own dim set to [dim] and its window animation off, for the window [view] is in. */
internal fun dialogWindowDim(view: android.view.View, dim: Float = 0f) {
    (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w -> w.setDimAmount(dim); w.setWindowAnimations(0) }
}

@Composable
private fun FullScreenPage(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // New motion: Done and Back (through LocalOverlayExit) slide the page back out the way it came.
    val exit = rememberOverlayExit(uncoverFrames = PAGE_UNCOVER_FRAMES)
    FolioDialog(onDismissRequest = { exit.close(onDismissRequest) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnBackPress = false)) {
        val view = androidx.compose.ui.platform.LocalView.current
        // No dim and no window animation of Android's own, set before the window's first frame (as the app menu does). Set a frame
        // later, Android had already dimmed Home: opening Settings from the Edit menu dimmed Home, popped it bright again, then the
        // page slid in dark (beta 9, about 0.6 s). The page's own slide is the only change now.
        DisposableEffect(view) { dialogWindowDim(view); onDispose { } }
        androidx.compose.runtime.LaunchedEffect(view) {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
        }
        val slide = rememberEntrance(FolioMotion.pick(old = 1f to 500f, new = FolioMotion.Sheet), from = 1f, to = 0f, scenario = PerfScenario.SHEET)
        val pageFade = rememberReducedFade()
        // Once the page covers Home, drawing and blurring Home is work nobody sees, and it shows up as stutter
        // while you're moving between Folio and Android's permission screens. It comes back the moment it's needed.
        // A closing page uncovers Home the moment the close starts, and slides only after Home's first frames back are done
        // (PAGE_UNCOVER_FRAMES), so the heavy frames land while the page still hides everything and the slide stays smooth.
        val covering = OverlayExits.covering(slide.value, if (exit.leaving) 1f else 0f)
        RegisterOpenWindow(LauncherPages, active = covering)
        // Dragging a Home layout slider: the page fades to a trace so the real Home behind shows the change, and only
        // the slider stays readable (a capsule drawn where it is).
        val peek = SettingsPeek.value
        val fade = androidx.compose.animation.core.animateFloatAsState(if (peek != null) .14f else 1f,
            if (LocalReduceMotion.current) androidx.compose.animation.core.snap() else FolioMotion.spring<Float>(FolioMotion.Sheet), label = "settings peek")
        DisposableEffect(Unit) { onDispose { SettingsPeek.value = null } }
        androidx.compose.runtime.CompositionLocalProvider(LocalOverlayExit provides exit) {
        MaterialTheme(colorScheme = FolioSheetColors, typography = MaterialTheme.typography) {
            Box(Modifier.fillMaxSize()) {
                // The page background stays as a faint trace; its text and controls fade out completely, so nothing
                // half-readable competes with Home (only the dragged slider's capsule shows).
                // Predictive back: the page eases right and shrinks a little with the swipe, like Android's own screens.
                val back = androidx.compose.animation.core.animateFloatAsState(SheetBackProgress.floatValue,
                    FolioMotion.spring(1f to 1400f), label = "sheet back").value
                androidx.compose.material3.Surface(Modifier.fillMaxSize().graphicsLayer {
                    val leave = exit.progress.value
                    translationX = size.width * slide.value + size.width * .08f * back +
                        size.width * OverlayExits.pageShift(leave, exit.reduce)
                    alpha = pageFade.value * OverlayExits.alpha(leave, fades = false, reduce = exit.reduce)
                    scaleX = 1f - .1f * back; scaleY = scaleX
                    shape = androidx.compose.foundation.shape.RoundedCornerShape((28 * back).dp); clip = back > 0f
                }, color = Color.Black.copy(alpha = fade.value), contentColor = Color.White) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()
                        .graphicsLayer { alpha = ((fade.value - .14f) / .86f).coerceIn(0f, 1f) }
                        .windowInsetsPadding(WindowInsets.folioSafeTop).navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.ime), content = content)
                }
                peek?.let { PeekCapsule(it) }
            }
        }
        }
    }
}

/** The side margin of the peek capsule: wide beside the Side Bar on a big screen, small on a narrow one (a cover screen is about 360 dp). */
internal fun peekSideMargin(screenWidthDp: Int): androidx.compose.ui.unit.Dp = if (screenWidthDp < 600) 16.dp else 96.dp

/** The dragged slider over the faded Settings page: its name, live value and track, where the slider is. */
@Composable
private fun PeekCapsule(peek: PeekSlider) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val height = with(density) { peek.bounds.height.toDp() }
    // Along the bottom of the Home area, clear of the Side Bar and dock, so the whole page stays in view.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()
        .padding(horizontal = peekSideMargin(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)).padding(bottom = 64.dp), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
    androidx.compose.foundation.layout.Column(Modifier
        .size(minOf(maxWidth, 440.dp), height).clip(RoundedCornerShape(FolioRadius.GROUP.dp)).background(FolioColors.SecondaryBackground.copy(alpha = .94f))
        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween) {
        androidx.compose.foundation.layout.Row {
            androidx.compose.material3.Text(peek.label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.BODY.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            androidx.compose.material3.Text(peek.valueLabel, color = Color.White.copy(alpha = .6f), fontSize = FolioType.BODY.sp, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .22f))) {
                Box(Modifier.fillMaxWidth(peek.fraction).height(4.dp).background(LocalAccent.current.fill))
            }
            // The thumb, where the finger is.
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                Box(Modifier.padding(start = (maxWidth - 28.dp) * peek.fraction.coerceIn(0f, 1f)).size(28.dp)
                    .background(Color.White, androidx.compose.foundation.shape.CircleShape))
            }
        }
    }
    }
}

@Composable
private fun FormSheet(onDismissRequest: () -> Unit, dismissOnBack: Boolean, width: androidx.compose.ui.unit.Dp, modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit, lightScrim: Boolean = false) {
    // New motion: a tap outside, Back, or Done (through LocalOverlayExit) drops the sheet back the way it rose.
    val exit = rememberOverlayExit()
    val dismiss = { exit.close(onDismissRequest) }
    FolioDialog(onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnBackPress = dismissOnBack)) {
        FolioDialogWindow(dim = 0f)
        val appear = rememberEntrance(FolioMotion.pick(old = 1f to 520f, new = FolioMotion.Sheet), scenario = PerfScenario.SHEET)
        val fade = rememberReducedFade()
        androidx.compose.runtime.CompositionLocalProvider(LocalOverlayExit provides exit) {
        MaterialTheme(colorScheme = FolioSheetColors, typography = MaterialTheme.typography) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value * fade.value * OverlayExits.alpha(exit.progress.value, fades = true, reduce = exit.reduce) }
                .background(Color.Black.copy(alpha = if (lightScrim) .08f else .35f))
                .then(dismissScrim(dismiss)))
            FoldAvoidingBox(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(FolioSpace.XXL.dp)) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    val maxSheetHeight = minOf(maxHeight, 760.dp)
                    androidx.compose.material3.Surface(modifier.widthIn(max = width).fillMaxWidth().heightIn(max = maxSheetHeight)
                        .graphicsLayer {
                            // Slides up into place, like a sheet presented on iPad.
                            val leave = exit.progress.value
                            alpha = appear.value * fade.value * OverlayExits.alpha(leave, fades = true, reduce = exit.reduce)
                            translationY = (1f - appear.value) * size.height * .12f + OverlayExits.formDrop(leave, exit.reduce) * size.height
                        },
                        shape = RoundedCornerShape(FolioRadius.CARD.dp), color = FolioColors.SecondaryBackground, contentColor = Color.White) {
                        androidx.compose.foundation.layout.Column(Modifier.padding(top = FolioSpace.COMFY.dp), content = content)
                    }
                }
            }
        }
        }
    }
}

/** The alert is always dark: its title is white and its message white at 85%. */
internal val AlertTitleColor = Color.White
internal val AlertTextColor = Color.White.copy(alpha = .85f)

/**
 * iOS alert with Material's AlertDialog API (this package-level function shadows the star-imported one):
 * a 270dp rounded card, centered title and message, and full-width text buttons split by hairlines.
 */
@Composable
internal fun AlertDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null,
    /** A third choice between the two: with it the buttons stack, the preferred one first and in bold, like iOS. */
    neutralButton: (@Composable () -> Unit)? = null,
    /** False for an alert that must be answered (its dismiss does nothing): a tap outside or Back then plays no exit. */
    dismissible: Boolean = true) {
    // New motion: a tap outside, Back, or a button that closes through LocalOverlayExit shrinks the alert a little as it fades.
    val exit = rememberOverlayExit()
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (dismissible) exit.close(onDismissRequest) else onDismissRequest() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FolioDialogWindow(dim = .3f)
        val appear = rememberEntrance(FolioMotion.pick(old = .85f to 900f, new = FolioMotion.Menu), scenario = PerfScenario.MENU)
        val fade = rememberReducedFade()
        val base = MaterialTheme.typography
        // The accent's ink, not its fill: the alert is always dark, and a fill-weight color on its grey fails
        // contrast (iOS blue measures 3.82:1 there).
        val blue = LocalAccent.current.ink
        fun buttons(weight: androidx.compose.ui.text.font.FontWeight) = base.copy(labelLarge = androidx.compose.ui.text.TextStyle(fontSize = FolioType.BODY.sp, fontWeight = weight,
            textDirection = base.labelLarge.textDirection, textAlign = base.labelLarge.textAlign))
        FoldAvoidingBox(Modifier.windowInsetsPadding(WindowInsets.safeDrawing), role = FoldRole.INFO) {
            androidx.compose.runtime.CompositionLocalProvider(LocalOverlayExit provides exit) {
            MaterialTheme(colorScheme = FolioSheetColors.copy(primary = blue), typography = base) {
                androidx.compose.foundation.layout.Column(modifier.width(270.dp)
                    .graphicsLayer {
                        val leave = exit.progress.value
                        alpha = appear.value * fade.value * OverlayExits.alpha(leave, fades = true, reduce = exit.reduce)
                        scaleX = (1.12f - .12f * appear.value) * OverlayExits.alertScale(leave, exit.reduce); scaleY = scaleX
                    }
                    .clip(RoundedCornerShape(FolioRadius.CARD.dp)).background(FolioColors.SheetSurface.copy(alpha = .98f))) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = FolioSpace.LARGE.dp, end = FolioSpace.LARGE.dp, top = 19.dp, bottom = FolioSpace.LARGE.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                        // LocalContentColor too: a Text with its own style (bodySmall) drops the text style below and reads it.
                        title?.let { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides AlertTitleColor) {
                            androidx.compose.material3.ProvideTextStyle(androidx.compose.ui.text.TextStyle(color = AlertTitleColor, fontSize = FolioType.BODY.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center), it) } }
                        text?.let { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides AlertTextColor) {
                            androidx.compose.material3.ProvideTextStyle(androidx.compose.ui.text.TextStyle(color = AlertTextColor, fontSize = FolioType.FOOTNOTE.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)) { Box(Modifier.heightIn(max = 420.dp)) { it() } } } }
                    }
                    androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .16f), thickness = .5.dp)
                    if (neutralButton != null) {
                        // Three choices stack, each a full-width 48 dp cell split by hairlines.
                        @Composable fun cell(weight: androidx.compose.ui.text.font.FontWeight, content: @Composable () -> Unit) {
                            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                MaterialTheme(colorScheme = FolioSheetColors.copy(primary = blue), typography = buttons(weight), content = content)
                            }
                        }
                        cell(androidx.compose.ui.text.font.FontWeight.SemiBold, confirmButton)
                        androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .16f), thickness = .5.dp)
                        cell(androidx.compose.ui.text.font.FontWeight.Normal, neutralButton)
                        dismissButton?.let { dismiss ->
                            androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .16f), thickness = .5.dp)
                            cell(androidx.compose.ui.text.font.FontWeight.Normal, dismiss)
                        }
                    } else
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        dismissButton?.let { dismiss ->
                            Box(Modifier.weight(1f).heightIn(min = 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                MaterialTheme(colorScheme = FolioSheetColors.copy(primary = blue), typography = buttons(androidx.compose.ui.text.font.FontWeight.Normal), content = dismiss)
                            }
                            androidx.compose.material3.VerticalDivider(color = Color.White.copy(alpha = .16f), thickness = .5.dp)
                        }
                        Box(Modifier.weight(1f).heightIn(min = 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            MaterialTheme(colorScheme = FolioSheetColors.copy(primary = blue), typography = buttons(androidx.compose.ui.text.font.FontWeight.SemiBold), content = confirmButton)
                        }
                    }
                }
            }
            }
        }
    }
}

/**
 * Folio's overlay windows (form sheets, alerts, folders): no system window animation, Android's status bar
 * stays hidden like on Home (so nothing shifts), and Home dims and blurs behind, like iOS materials.
 */
@Composable
internal fun FolioDialogWindow(dim: Float, blurRadiusDp: Int = 0) {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Before the first frame, so Android's default dim never shows for a frame or two first (see FullScreenPage).
    DisposableEffect(view) { dialogWindowDim(view, dim); onDispose { } }
    androidx.compose.runtime.LaunchedEffect(view) {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            if (blurRadiusDp > 0) {
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                w.attributes = w.attributes.apply { blurBehindRadius = with(density) { blurRadiusDp.dp.roundToPx() } }
            }
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            }
        }
    }
}
