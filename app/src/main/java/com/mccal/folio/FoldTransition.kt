package com.mccal.folio

import android.content.SharedPreferences
import androidx.compose.ui.layout.onSizeChanged
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.exp
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import com.mccal.folio.duet.DuetMotion
import com.mccal.folio.duet.DuetMotionMath
import com.mccal.folio.duet.DuetShader
import com.mccal.folio.duet.DuetStyle
import com.mccal.folio.duet.DuetStyles

/**
 * iPhone Duo–style fold effect, as dynamic as a Galaxy Z Fold allows.
 *
 * Android doesn't require the public hinge sensor to be continuous, and on a Galaxy Z Fold8 it reports only 0°, 90°
 * and 180° to apps (Samsung's finer readings stay with its own components); One UI decides when displays switch.
 * So on stepped sensors the effect is *step-anchored and speed-adaptive*: each real step is a checkpoint, the motion
 * between checkpoints is predicted from how fast this person folds (learned over time), and a late or early step
 * bends the animation instead of snapping it. Phones whose sensor proves continuous follow the angle itself
 * (see [HingeTracker]).
 *
 * Visual model (from the MIT Three.js recreation): the half left of the hinge is blurred with
 * radius ∝ m·e^1.35 and darkened toward its outer edge; m is 1 half-folded and 0 flat.
 */
@Composable
fun FoldTransitionHost(enabled: Boolean = true, intensity: Float = 1f, stayAwake: Boolean = true,
    snapshotMorph: Boolean = false, haptics: Boolean = true, style: DuetStyle = DuetStyles.DEFAULT,
    direction: com.mccal.folio.duet.DuetDirection = com.mccal.folio.duet.DuetDirection.BOTH, reduceMotion: Boolean = false,
    /** Changes whenever the cover's Home would look different (its apps, widgets, dock or layout), so a stale picture of it is never shown (Dual-screen fold). */
    coverKey: Any? = null,
    content: @Composable () -> Unit) {
    // Which screen we're on, by size in both dimensions, so rotating the cover to landscape never looks like an unfold.
    val expanded = LocalConfiguration.current.fitsRegularHomeLayout()
    val view = LocalView.current
    val context = LocalContext.current
    // Where the hinge is and which half moves, from the real fold and the display's rotation, so the effect is
    // right in portrait, upside down and on a rotated cover, not just in the unfolded landscape it was tuned in.
    val hinge = LocalHinge.current
    val rotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) DuetShader() else null }
    val tilt = remember { DuetMotion(context) }
    DisposableEffect(tilt) { onDispose { tilt.run(false) } }
    val fold = remember { FoldTimeline(context) }
    // A device that cannot fold starts on its one screen: a tablet launched wide was not just unfolded, so nothing plays on its first frames.
    remember(fold) { foldStartsExpanded(hasHinge(context), expanded).also { fold.expanded = it } }
    fold.unfoldStart = style.startAt
    fold.coverByProgress = style.clip
    fold.reduceMotion = reduceMotion
    // The screen's own corner radius, so a tilted pane and the slightly shrunk open screen have the panel's corners.
    // Read when a fold starts rather than at first composition: the window's insets (and so its rounded corners) can
    // arrive after the first frame, and a 0 kept from then would square off the panel's corners until the next switch.
    // One state for the whole life of the view: the frame loop below is launched once and keeps writing to the state it first saw, so a state made per
    // display (remember(view, expanded)) was left at 0 after the first switch and squared off the panel's corners; a new display asks again instead.
    var cornerPx by remember(view) { mutableFloatStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(expanded) { cornerPx = 0f }
    // Android 15+ files a layer with no motion hint as "normal", which the Fold8 runs at 60 Hz. While the fold
    // animates, ask for the display's top rate; once it settles, hand the choice back to the system (dynamic).
    val fastest = remember(view, expanded) { view.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 0f }
    var fast by remember { mutableStateOf(false) }
    fun animating(on: Boolean) {
        if (Build.VERSION.SDK_INT < 35 || on == fast || fastest <= 0f) return
        fast = on
        view.requestedFrameRate = if (on) fastest else android.view.View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
    }
    DisposableEffect(view) { onDispose { animating(false) } }
    fold.stayAwake = stayAwake
    // One light tick as the hinge passes halfway, opening or closing (idea from FoldFX).
    val tick by androidx.compose.runtime.rememberUpdatedState(enabled && haptics)
    // Read by the frame loop, which is launched once, so a style change still reaches it.
    val clipStyle by androidx.compose.runtime.rememberUpdatedState(style.clip)
    fold.onHalfway = { if (tick) view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 34) android.view.HapticFeedbackConstants.SEGMENT_TICK else android.view.HapticFeedbackConstants.CLOCK_TICK) }
    // Hinge detents replace that single tick with a stop at 45, 90 and 135 degrees, the ends and flat (see HingeDetents.kt).
    val detentContext = LocalContext.current
    val detentOptions by rememberHingeDetentOptions(detentContext)
    val detentsOpen = rememberGateOpen(FeatureGate.HINGE_DETENTS)
    fold.detentsOn = detentsOpen && detentOptions.on
    fold.onDetent = { d -> if (tick) view.performHapticFeedback(HingeDetents.hapticFor(d.kind, detentOptions.strength, Build.VERSION.SDK_INT)) }
    // m: 0 = clean, 1 = fully half-folded look. cover = whole-screen mode on the cover display.
    var m by remember { mutableFloatStateOf(0f) }
    // Screenshot morph (fallback style): snapshots of Folio's own screen taken the moment the hinge
    // starts moving, drawn over the new display and melted into the live UI. Memory only, never saved.
    val contentLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var coverShot by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var innerShot by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    // Cover first: how black the open screen is drawn before Home moves to the cover (0 clear, 1 black).
    var blackout by remember { mutableFloatStateOf(0f) }
    var morph by remember { mutableFloatStateOf(1f) } // 0 = snapshot fully shown, 1 = done
    val morphEnabled by androidx.compose.runtime.rememberUpdatedState(enabled && snapshotMorph)
    // Dual-screen fold (DualScreenFold.kt): off unless its switch on the Duet page is on. While it is, the cover is lit as the open screen
    // starts to fold and shows the cover's Home coming into focus, driven by this same timeline.
    val dualOptions by rememberDualFoldOptions(context)
    val dualGate = rememberGateOpen(FeatureGate.DUAL_SCREEN_FOLD)
    val foldable = remember(context) { hasHinge(context) }
    val dualOn by androidx.compose.runtime.rememberUpdatedState(dualGate && foldable && enabled && dualOptions.on)
    val dualProbe by androidx.compose.runtime.rememberUpdatedState(dualGate && foldable && dualOptions.probe)
    val dualCoverFirst by androidx.compose.runtime.rememberUpdatedState(dualOptions.coverFirst)
    val dualActivity = context.asActivity()
    val dualPresenter = remember(dualActivity, dualOn || dualProbe) { if ((dualOn || dualProbe) && dualActivity != null) DualFoldPresenter(dualActivity) else null }
    val dual by androidx.compose.runtime.rememberUpdatedState(dualPresenter)
    val dualPlays by androidx.compose.runtime.rememberUpdatedState(direction)
    val previewStyle by androidx.compose.runtime.rememberUpdatedState(style)
    val previewIntensity by androidx.compose.runtime.rememberUpdatedState(intensity)
    // The cover's Home as it was last left, in memory only: taken as the cover starts to open, dropped when Home changes underneath it.
    var coverStill by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(coverKey, dualPresenter == null) { if (fold.expanded || dualPresenter == null) coverStill = null }
    fold.onOpeningStarted = {
        if (morphEnabled && direction.allows(true) && !fold.expanded) scope.launch { coverShot = runCatching { FoldLog.timed("picture of the screen") { contentLayer.toImageBitmap() } }.getOrNull() }
        if (dual != null && !fold.expanded && rotation == android.view.Surface.ROTATION_0) scope.launch { coverStill = runCatching { FoldLog.timed("picture of the screen") { contentLayer.toImageBitmap() } }.getOrNull() }
    }
    fold.coverFirstStyle = style; fold.coverFirstIntensity = intensity
    fold.onCoverFirstAbandoned = { why -> DualFoldLog.event("cover first abandoned", why); dual?.endTransfer(why) }
    fold.onClosingStarted = { if (dual != null) DualFoldLog.event("closing started", "hinge=${fold.hingeAngle} angleEstimated=${fold.closingAngleEstimated} coverPicture=${coverStill != null}"); if (morphEnabled && direction.allows(false) && fold.expanded) scope.launch { innerShot = runCatching { FoldLog.timed("picture of the screen") { contentLayer.toImageBitmap() } }.getOrNull() } }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> fold.start()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> { fold.stop(); dual?.release("home left the foreground"); dual?.endTransfer("home left the foreground") }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); fold.stop() }
    }

    // Decide during composition so the very first frame on the new display is already covered.
    if (expanded != fold.expanded) {
        // Dual-screen fold: if the cover's preview was really on screen during this fold, Home carries on from the strength it was last
        // drawn at. Otherwise (no session, refused, ended early, or the option off) this is null and the cover starts as it always has.
        // Cover first: Folio asked Android to move Home here while the phone is still closing, so the fold carries on, on the cover.
        val coverFirst = !expanded && dualOn && dual?.transferActive == true
        val seed = if (!expanded && dualOn && coverStill != null && !coverFirst) dual?.takeSeed() else null
        fold.expanded = expanded
        fold.onDisplaySwitched(SystemClock.uptimeMillis(), seed, coverFirst)
        FoldLog.mark(if (expanded) "Home on the open screen" else if (coverFirst) "Home on the cover, ahead of the hinge" else "Home on the cover", SystemClock.uptimeMillis())
        if (dual != null) DualFoldLog.event("home layout switch", "expanded=$expanded seed=$seed coverFirst=$coverFirst hinge=${fold.hingeAngle}")
        m = if (expanded) fold.unfoldStart else seed ?: START_M_ON_COVER
        // Cover the very first frame on the new display with the snapshot (held until the panel is lit).
        if (seed == null && !coverFirst && enabled && snapshotMorph && (if (expanded) coverShot != null else innerShot != null)) morph = 0f
    }

    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
        var litFrames = 0
        var lastFrame = 0L
        // The Performance log counts the fold animation as one thing, with its own frame timing.
        var measuring = false
        try {
        while (true) {
            // Idle: sleep until the hinge moves or the display switches, so a fold starts on its first frame rather
            // than up to one poll later. The timeout is only a backstop.
            if (!fold.busy && m == 0f && blackout == 0f && !(dual != null && fold.previewShowing)) {
                if (measuring) {
                    PerfLog.end(PerfScenario.FOLD); measuring = false
                    // One line for this fold, kept for a bug report and added to its recent events.
                    FoldLog.end(SystemClock.uptimeMillis())?.let { Diagnostics.event("Fold: $it") }
                }
                // Nothing is folding: the cover's preview has no reason to be up (the probe keeps it lit while Home is open, to test with).
                dual?.let { it.coverM = 0f; it.tick(wanted = dualProbe && fold.expanded, onCover = !fold.expanded, hinge = fold.hingeAngle, idle = true)
                    it.tickTransfer(closing = false, ready = false, expanded = fold.expanded, hinge = fold.hingeAngle) }
                animating(false); lastFrame = 0L; kotlinx.coroutines.withTimeoutOrNull(IDLE_WAIT_MS) { fold.wake.receive() }; continue
            }
            if (!measuring) {
                PerfLog.noteFold(); PerfLog.begin(PerfScenario.FOLD); measuring = true
                FoldLog.begin(SystemClock.uptimeMillis(), closing = !fold.opening, setup = foldSetup(enabled, clipStyle, fold.closingAngleEstimated, fold.stayAwake,
                    dualOn = dualOn, testPattern = dualProbe, canTransfer = dualCoverFirst && dual?.canTransfer == true, reduceMotion = fold.reduceMotion))
            }
            animating(enabled)
            if (cornerPx == 0f) cornerPx = screenCornerPx(view)
            withFrameNanos { frame ->
                val now = SystemClock.uptimeMillis()
                val frameMs = if (lastFrame == 0L) 16f else (frame - lastFrame) / 1_000_000f
                val dt = frameMs.coerceIn(1f, FRAME_STEP_MAX_MS)
                // A frame the phone held up (it does for 50 to 120 ms just after the new screen lights) pushes the fades back by the time lost,
                // so they carry on from where they froze instead of jumping ahead to catch up.
                if (lastFrame != 0L) { fold.absorbStall(stallToAbsorb(frameMs)); FoldLog.frame(frameMs, now) }
                if (fold.opening) { if (fold.flat) FoldLog.mark("flat", now) } else if (fold.shut) FoldLog.mark("shut", now)
                lastFrame = frame
                if (fold.waitingForPanel) {
                    val lit = view.display?.state == Display.STATE_ON
                    litFrames = if (lit) litFrames + 1 else 0
                    if (litFrames >= 2 || now - fold.switchedAt > LIT_TIMEOUT_MS) {
                        fold.onPanelLit(now); litFrames = 0
                        FoldLog.mark(if (fold.expanded) "open screen lit" else "cover lit", now)
                        if (!fold.coverSeeded && morphEnabled && (if (fold.expanded) coverShot != null else innerShot != null)) { fold.morphFrom = now; morph = 0f }
                    }
                }
                // Cover first only where it is asked for (its own switch) and the phone can move Home itself across; otherwise the cover's
                // preview, which lights the cover while the open screen is still folding. The test pattern needs the cover for itself.
                val coverFirst = dual?.let { dualOn && !dualProbe && dualCoverFirst && it.canTransfer } == true
                // A request that was refused is not waited for: the open screen keeps its light and the fold plays as it always has.
                fold.coverFirstArmed = coverFirst && dualPlays.allows(false) && dual?.transferRefused != true
                // The black rises with the fold, and lets go gently if the fold is given up. On the cover there is none.
                val black = fold.coverFirstBlackoutTarget(now)
                val blackNext = blackout + (black - blackout) * (1f - exp(-dt / (if (black >= blackout) fold.followMs else COVER_FIRST_BLACK_RELEASE_MS)))
                blackout = if (!fold.expanded || (black == 0f && blackNext < .004f)) 0f else blackNext
                val target = fold.targetM(now)
                // Follow the target closely but never jump: small time constant, frame-rate independent.
                val next = m + (target - m) * (1f - exp(-dt / fold.followMs))
                fold.trace(now, target, next)
                m = if (target == 0f && next < settleBelow(clipStyle)) 0f else next
                // The cover's preview takes its light from the same timeline, on the same frame, and is driven at the strength that shows that
                // much light under this style; it is wanted only while a fold is under way (or its light is still being let down),
                // and only with a picture of the cover's Home to show (without one the cover would light up empty, so the fold plays as before).
                dual?.let { d ->
                    val preview = fold.coverPreviewLight(now)
                    d.coverM = if (preview == null || coverFirst) 0f else coverPreviewStrength(preview, previewStyle, previewIntensity)
                    d.tick(wanted = !coverFirst && fold.expanded && (dualProbe || (dualOn && coverStill != null && preview != null && dualPlays.allows(false))), onCover = !fold.expanded, hinge = fold.hingeAngle)
                    d.tickTransfer(closing = coverFirst && fold.closing && dualPlays.allows(false), ready = fold.coverFirstLeadOver(now) && blackout >= COVER_FIRST_BLACK_ENOUGH,
                        expanded = fold.expanded, hinge = fold.hingeAngle)
                }
                if (fold.morphFrom >= 0) {
                    val t = ((now - fold.morphFrom) / (if (fold.expanded) MORPH_UNFOLD_MS else MORPH_FOLD_MS)).coerceIn(0f, 1f)
                    morph = easeInOutSine(t)
                    if (t >= 1f) { fold.morphFrom = -1L; morph = 1f; if (fold.expanded) coverShot = null }
                }
            }
        }
        } finally { if (measuring) { PerfLog.end(PerfScenario.FOLD); FoldLog.end(SystemClock.uptimeMillis())?.let { Diagnostics.event("Fold: $it") } } }
    } }

    // The Duo shader always drives the rotating half; the iPhone Duo style adds the still right half on top.
    // Opening only or closing only: the other way plays nothing. Read per frame, since the way can change mid-fold.
    val plays by androidx.compose.runtime.rememberUpdatedState(direction)
    fun useBlurEffect() = enabled && plays.allows(fold.opening)
    fun useMotion() = useBlurEffect()
    // Duo Clip blurs and shades the phone's wallpaper too, when All files access lets Folio read it (see PhoneWallpaperCopy.kt).
    // A folding phone can have a different wallpaper, or a different cut of the same one, on each screen: each screen's copy is read
    // while Home is on that screen, and the cover's preview draws the cover's.
    val phoneWallpapers = rememberPhoneWallpapers(enabled && (style.clip || dualOn) && context.asActivity()?.showsWallpaper == true, onOpenScreen = expanded)
    val phoneWallpaper = phoneWallpapers.open
    // What the system takes off the real wallpaper in Dark mode, so the copy is as dark as the picture it stands in for.
    val wallpaperDim = remember(context, LocalConfiguration.current.uiMode) { wallpaperSystemDim(context) }
    // What the cover draws during a dual-screen fold: handed to the presenter with this composition as its parent, so it has Home's settings.
    val dualParent = androidx.compose.runtime.rememberCompositionContext()
    val dualStyle by androidx.compose.runtime.rememberUpdatedState(style)
    val dualIntensity by androidx.compose.runtime.rememberUpdatedState(intensity)
    val dualWallpaper by androidx.compose.runtime.rememberUpdatedState(phoneWallpapers.cover ?: phoneWallpapers.open)
    DisposableEffect(dualPresenter) {
        dualPresenter?.let { p ->
            p.parentComposition = dualParent
            p.content = { DualFoldCover(p, { coverStill }, { dualWallpaper }, { dualStyle }, { dualIntensity }, { dualProbe }) }
        }
        onDispose { dualPresenter?.release("the option was turned off or Home closed"); dualPresenter?.endTransfer("the option was turned off or Home closed") }
    }
    if (dualPresenter != null) LaunchedEffect(dualPresenter, lifecycle) { lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { dualPresenter.watch() } }
    // Duo Clip turns the glass with the phone while the fold plays; the sensor runs only then, and not at all with Tilt at zero or Reduce Motion on.
    val tiltOn by androidx.compose.runtime.rememberUpdatedState(enabled && style.clip && style.perspective > 0f && !reduceMotion)
    LaunchedEffect(tilt) { androidx.compose.runtime.snapshotFlow { tiltOn && fold.expanded && useBlurEffect() && m > 0f }.collect { tilt.run(it) } }
    // Fold motion (ripple, depth, light) on the open screen: follows m, both ways, off under Reduce Motion.
    val motionOptions by rememberFoldMotionOptions(context)
    var hostSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val motion = remember(motionOptions, rotation, hinge, hostSize, enabled, reduceMotion, style.clip) {
        if (!enabled || reduceMotion || !motionOptions.any || hostSize.width == 0) null
        else {
            val g = foldGeometry(rotation, hinge, hostSize.width.toFloat(), hostSize.height.toFloat())
            val extent = (if (g.horizontal) hostSize.height else hostSize.width).toFloat()
            // Duo Clip changes only the half that folds: the half that stays open keeps its icons as they are.
            FoldMotionScope({ if (fold.expanded && useMotion()) m else 0f }, motionOptions, g.horizontal, g.hingePx, maxOf(g.hingePx, extent - g.hingePx),
                stillSide = if (!style.clip) 0 else if (g.movingAfterHinge) -1 else 1)
        }
    }

    // The Duo effect wraps both the live screen and the still picture (so the cover's blur applies to both),
    // while the recording below it captures the clean screen (a snapshot must never have blur baked in).
    Box(Modifier.fillMaxSize().onSizeChanged { hostSize = it }.then(
        if (shader != null) Modifier.graphicsLayer {
            renderEffect = if (useBlurEffect() && m > 0f && Build.VERSION.SDK_INT >= 33) shader.effect(size.width, size.height, (m * intensity).coerceIn(0f, 1.5f),
                cover = !fold.expanded, geometry = foldGeometry(rotation, hinge, size.width, size.height), style = style,
                cornerPx = cornerPx, tiltX = DuetMotionMath.rotate(tilt.x, tilt.y, rotation).first,
                tiltY = DuetMotionMath.rotate(tilt.x, tilt.y, rotation).second, clipDoneAt = fold.clipDoneAt) else null
            // The screen stays full size. It used to shrink a few percent, which showed the window's own background
            // around it as a flat rim that the blur and shade never touch (#567587, 1.5% a side on the Fold8).
        } else Modifier.drawWithContent {
            drawContent()
            if (useBlurEffect() && m > 0f) {
                if (fold.expanded) drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = (m * style.darkening).coerceIn(0f, 1f)),
                    .5f to Color.Transparent, startX = 0f, endX = size.width))
                else drawRect(Color.Black.copy(alpha = (.5f * m * style.darkening).coerceIn(0f, 1f)))
            }
        })) {
        // Under everything, and outside the recording below: the wallpaper's copy exists only while the half folds.
        if (phoneWallpaper != null && style.clip) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            if (fold.expanded && useBlurEffect() && m > 0f) drawPhoneWallpaper(phoneWallpaper, foldGeometry(rotation, hinge, size.width, size.height), wallpaperDim)
        }
        Box(Modifier.fillMaxSize()
            // Keep a live recording of Folio's screen so a snapshot can be taken instantly when folding starts.
            .then(if ((enabled && snapshotMorph) || dualPresenter != null) Modifier.drawWithContent {
                contentLayer.record { this@drawWithContent.drawContent() }
                drawLayer(contentLayer)
            } else Modifier)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalFoldMotion provides motion) { content() }
        }
        // A faint light travelling down the hinge as the open screen unfolds or folds.
        motion?.takeIf { it.options.light }?.let { FoldMotionLight(it) }
        // The still picture maps the cover 1:1 onto the inner half only in the natural orientation; rotated, the
        // pictures don't line up, so the blur carries the transition on its own.
        if (snapshotMorph && morph < 1f && rotation == android.view.Surface.ROTATION_0) SnapshotMorph(fold.expanded, coverShot, innerShot) { morph }
        // A faint light along the hinge edge while the cover opens.
        if (enabled && !fold.expanded && fold.opening && useBlurEffect() && !reduceMotion) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val a = coverLightAlpha(m, false)
            if (a <= 0.002f) return@Canvas
            val light = Color.White.copy(alpha = a)
            val geometry = foldGeometry(rotation, hinge, size.width, size.height)
            val brush = when (coverHingeEdge(geometry)) {
                CoverEdge.LEFT -> Brush.horizontalGradient(0f to light, 1f to Color.Transparent, startX = 0f, endX = size.width * COVER_LIGHT_REACH)
                CoverEdge.RIGHT -> Brush.horizontalGradient(0f to Color.Transparent, 1f to light, startX = size.width * (1f - COVER_LIGHT_REACH), endX = size.width)
                CoverEdge.TOP -> Brush.verticalGradient(0f to light, 1f to Color.Transparent, startY = 0f, endY = size.height * COVER_LIGHT_REACH)
                CoverEdge.BOTTOM -> Brush.verticalGradient(0f to Color.Transparent, 1f to light, startY = size.height * (1f - COVER_LIGHT_REACH), endY = size.height)
            }
            drawRect(brush)
        }
        // Whole screen dims as it folds, like the display powering down with the hinge.
        // It lets go with a spring as the fold reopens or stops, instead of vanishing while the fold is still easing back (a visible pop in a half fold).
        val dimGate by androidx.compose.animation.core.animateFloatAsState(if (enabled && direction.allows(false) && fold.closing) 1f else 0f,
            MotionSpeed.spring(.9f, androidx.compose.animation.core.Spring.StiffnessMedium), label = "fold dim")
        // Duo Clip changes only the moving half, so the whole screen keeps its light.
        if (enabled && !style.clip && dimGate > .002f) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black.copy(alpha = (m * FOLD_DIM).coerceIn(0f, FOLD_DIM) * dimGate))
        }
        // Cover first: the whole open screen dims to black before Home moves to the cover, so Android turning the screen off shows nothing.
        if (dualPresenter != null) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val black = blackout
            if (fold.expanded && black > .002f) drawRect(Color.Black.copy(alpha = black.coerceIn(0f, 1f)))
        }
    }
}

/** Which screen the fold effect believes it starts on: a cover until it is told otherwise on a phone that folds, the screen it is on for one that does not. */
internal fun foldStartsExpanded(hasHinge: Boolean, expanded: Boolean): Boolean = if (hasHinge) false else expanded

/**
 * iPhone Duo's trick (per hands-on reviews and chuspeeism/iphone-duo): content doesn't move. The panel with the
 * rear cameras stays put, so the cover screen's picture is shown on the inner screen's right half at the same
 * physical size and position (hinge-side edge on the hinge, top-aligned) while the left half comes into focus
 * (the Duo shader on the live screen). Folding does the reverse. The still picture then fades into the live UI.
 * Both Fold screens share a density, so 1:1 pixels means the same physical size.
 */
@Composable
private fun SnapshotMorph(expanded: Boolean, coverShot: androidx.compose.ui.graphics.ImageBitmap?,
    innerShot: androidx.compose.ui.graphics.ImageBitmap?, progress: () -> Float) {
    // Hold the still picture while the rotating half clears, then hand over to the live UI.
    fun stillAlpha(p: Float) = 1f - ((p - STILL_HOLD) / (1f - STILL_HOLD)).coerceIn(0f, 1f)
    if (expanded) coverShot?.let { shot ->
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = stillAlpha(progress()) }) {
            val hinge = size.width / 2
            clipRect(left = hinge) {
                drawImage(shot, dstOffset = androidx.compose.ui.unit.IntOffset(hinge.toInt(), 0),
                    dstSize = androidx.compose.ui.unit.IntSize(shot.width, shot.height))
            }
        }
    } else innerShot?.let { shot ->
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = stillAlpha(progress()) }) {
            // The inner right half, 1:1, with the hinge on the cover's left edge.
            val hinge = shot.width / 2
            drawImage(shot, srcOffset = androidx.compose.ui.unit.IntOffset(hinge, 0),
                srcSize = androidx.compose.ui.unit.IntSize(shot.width - hinge, shot.height),
                dstOffset = androidx.compose.ui.unit.IntOffset.Zero,
                dstSize = androidx.compose.ui.unit.IntSize(shot.width - hinge, shot.height))
        }
    }
}

/** Hinge steps + learned timing → target effect strength over time. */
internal class FoldTimeline(private val context: Context, private val suLauncher: SuLauncher = ProcessSuLauncher) : SensorEventListener {
    /** Rung whenever something happens that can start the effect, so the idle loop wakes at once. */
    val wake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val hinge: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
    private val prefs = context.getSharedPreferences("folio", 0)

    var expanded = false
    var stayAwake = true
    var switchedAt = -1L; private set
    var waitingForPanel = false; private set

    // What this phone's hinge sensor reports, learned from its readings and remembered. The Fold8's public sensor is
    // stepped (0/90/180), so the motion between steps is predicted from learned timing; a continuous sensor is
    // followed directly.
    private fun publicTracker() = HingeTracker(if (hinge == null) HingeCapability.POSTURE_ONLY
        else if (prefs.getString(hingeCapabilityKey(HingeSource.PUBLIC_SENSOR), null) == HingeCapability.CONTINUOUS.name) HingeCapability.CONTINUOUS else HingeCapability.STEPPED)
    private var tracker = publicTracker()
    // Which feed the readings come from (ADR 0012): the public sensor, or the root helper when the owner has tested it and switched it on.
    private var source = HingeSource.PUBLIC_SENSOR
    private var rootFeed: RootHingeFeed? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val continuous get() = tracker.capability == HingeCapability.CONTINUOUS
    private var angleAt = 0L
    // A real movement, not sensor jitter: what the stall checks measure from on continuous sensors.
    private var movedAt = 0L
    private var movedFrom = 0f
    // Highest angle while not folding, and lowest while folding: a fold or a reopen is a real change from these.
    private var peak = 0f
    private var trough = 0f

    // Unfold (inner display): lit → flat.
    private var litAt = -1L
    private var flatAt = -1L
    private var litAngle = HingeTracker.FLAT_ENTER_DEG
    // A saved time that is 0, NaN or wild (a restored backup, say) would make the fold's progress NaN, so it is checked on the way in.
    private fun savedMs(key: String, default: Float, min: Float, max: Float): Float =
        prefs.getFloat(key, default).let { if (it.isFinite()) it.coerceIn(min, max) else default }
    private var predictedOpenMs = savedMs("fold_open_ms", 520f, 200f, 1400f)

    // Fold (inner display): 180→90 step → 0 step.
    private var closeStartAt = -1L
    private var closedAt = -1L
    private var reopenedAt = -1L
    private var predictedCloseMs = savedMs("fold_close_ms", 650f, 250f, 1800f)
    /**
     * How far into the fold Duo Clip's open screen reaches its end picture on this hinge (see [com.mccal.folio.duet.DuetClip.doneAt]).
     * With a real angle that is [CLIP_DONE_DEG] from shut, measured from wherever this fold's curve starts ([zeroDeg]).
     */
    val clipDoneAt: Float get() = if (continuous) ((zeroDeg - CLIP_DONE_DEG) / (zeroDeg - HingeTracker.CLOSED_ENTER_DEG)).coerceIn(.2f, 1f)
        else com.mccal.folio.duet.DuetClip.doneAt(false, predictedCloseMs)
    /**
     * The hinge angle at which the fold's curve is at nothing. Opening, that is where flat is read. A fold from flat only begins once the
     * hinge has left flat, ten degrees further on, so its curve starts from the angle it began at: read from flat's own mark it was
     * already a tenth of the way in on its first frame, and half the blur arrived in that one frame (recorded on a Fold8, 3 Dec 2026).
     */
    private var zeroDeg = HingeTracker.FLAT_ENTER_DEG
    /** This fold's stay-awake helper has been started (see [startClosing]). */
    private var bridgeAsked = false
    /**
     * The hinge angle the open screen draws from on a real angle: a glide from where it stood to each new reading, over the time
     * between readings. A Fold8's angle sensor reports every 40 ms while it moves, 25 times a second, and its screen draws 120: read
     * straight (even smoothed, which only moved when a reading came), the fold advanced in 25 steps a second, each with a rush and a
     * stall, and looked choppy beside the timed fold of a stepped hinge (seen on a Fold8, 3 Dec 2026). Gliding trails the hand by one
     * reading, less than the smoothing did, lands exactly on the last reading when the hinge stops, and never jumps.
     */
    private var glideFrom = HingeTracker.FLAT_ENTER_DEG
    private var glideTo = HingeTracker.FLAT_ENTER_DEG
    private var glideFromAt = 0L
    private var glideToAt = 0L
    private var glideReadAt = 0L
    /** The frame being worked out, for the angle the glide has reached. */
    private var frameAt = 0L

    private fun glideAngle(now: Long): Float =
        if (glideToAt <= glideFromAt) glideTo else glideFrom + (glideTo - glideFrom) * ((now - glideFromAt).toFloat() / (glideToAt - glideFromAt)).coerceIn(0f, 1f)

    private fun glideTo(value: Float, now: Long) {
        // Readings come 40 ms apart while the hinge moves and not at all while it rests: the first after a rest is given one usual gap.
        val gap = if (glideReadAt == 0L) GLIDE_USUAL_MS else (now - glideReadAt).coerceIn(GLIDE_MIN_MS, GLIDE_MAX_MS)
        glideFrom = if (glideReadAt == 0L) value else glideAngle(now)
        glideFromAt = now; glideTo = value; glideToAt = now + gap; glideReadAt = now
    }
    /** Opening by hinge: how much of the fold still shows (its progress) and when that was worked out, so it never clears faster than [OPEN_CLEAR_MS] allows. */
    private var openShown = 0f
    private var openShownAt = -1L
    /** Mutes folds after a closed reading that never switched the display, so a misreading sensor can't keep dimming Home. */
    private val falseFolds = FalseFoldGuard()

    // Cover display after folding, and while starting to open from the cover.
    private var coverLitAt = -1L
    private var coverOpeningAt = -1L
    /**
     * The hinge angle for the cover, smoothed far less than [HingeTracker.visual]: the 70 ms filter trails a 300 deg/s opening by about 20
     * degrees (traced 7 Oct 2026), so the cover blur reacted about 60 ms behind the hand. Only the cover uses it.
     */
    internal var coverAngle: Float? = null; private set
    private var coverAngleNs = 0L
    // The cover's effect can rise only so fast (see COVER_RISE_PER_S), and always falls as fast as the hand goes back.
    private var coverTarget = 0f
    private var coverTargetAt = 0L
    private val appContext = context.applicationContext

    /** Frame-by-frame log for tuning, read with logcat. Off unless `adb shell setprop log.tag.FolioFoldTrace DEBUG` was run. */
    private var tracing = false
    fun trace(now: Long, target: Float, m: Float) {
        if (!tracing) return
        runCatching {
            android.util.Log.d(TRACE_TAG, "t=$now src=$source cap=${tracker.capability} raw=${tracker.raw} vis=${tracker.visual?.let { "%.1f".format(it) }} " +
                "exp=$expanded wait=$waitingForPanel close=${closeStartAt >= 0} reopen=${reopenedAt >= 0} coverOpen=${coverOpeningAt >= 0} lit=${litAt >= 0} " +
                "target=${"%.3f".format(target)} m=${"%.3f".format(m)} follow=${followMs.toInt()}")
        }
    }
    private fun traceEvent(text: String) { if (tracing) runCatching { android.util.Log.d(TRACE_TAG, "event $text raw=${tracker.raw} expanded=$expanded") } }

    var onOpeningStarted: (() -> Unit)? = null
    var onClosingStarted: (() -> Unit)? = null
    var onHalfway: (() -> Unit)? = null
    /** Hinge detents: when on, a stop is reported instead of the single halfway tick. */
    var detentsOn = false
    var onDetent: ((Detent) -> Unit)? = null
    private val detents = HingeDetents.Tracker()
    /** Uptime when the screenshot morph started on the new display, or -1. */
    var morphFrom = -1L
    /** Folding from the open screen right now. */
    val closing get() = closeStartAt >= 0 && expanded
    /** How frosted the open screen is when it lights: the style's own start (iPhone Duo starts where the real hinge is). */
    var unfoldStart = START_M_ON_UNFOLD
    /**
     * Duo Clip times the cover's fades by how far the fold has gone, not by strength. Its look changes only in the last eighth or so of
     * the strength, so a fade eased in strength left the cover dark and frosted for most of its length, then cleared the blur in about
     * ten frames at the end (traced on the Fold8, 24 Nov 2026), and opening from the cover went from sharp to full blur in three or four.
     */
    var coverByProgress = false
    /** With Reduce Motion on, the fades keep their short, plain lengths. */
    var reduceMotion = false
    /** Which way the hinge last went: true once it starts opening or lands on the open screen, false once it folds. */
    var opening = true
        private set
    val busy get() = morphFrom >= 0 || waitingForPanel || litAt >= 0 || closeStartAt >= 0 || reopenedAt >= 0 || coverLitAt >= 0 || coverOpeningAt >= 0 || coverFirstAt >= 0

    fun start() {
        tracing = runCatching { android.util.Log.isLoggable(TRACE_TAG, android.util.Log.DEBUG) }.getOrDefault(false)
        val apk = context.applicationInfo.sourceDir
        val su = RootHingeStore.suPath(context)
        // The kill switch and the root options are read again whenever they change, so turning them off stops the helper at once.
        listOf(SystemBridge.PREFS, RootHingeStore.PREFS).forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(rootGate) }
        if (su != null && rootAllowed()) startRootFeed(apk, su) else registerPublic()
    }

    /** A continuous feed proven by the owner's test: followed directly, remembered apart from the public sensor's. */
    private fun startRootFeed(apk: String, su: String) {
        useSource(HingeSource.ROOT_HELPER, HingeCapability.CONTINUOUS)
        rootFeed = RootHingeFeed(suLauncher, apk, su,
            onSample = { s -> main.post { if (source == HingeSource.ROOT_HELPER) { onAngle(s.angleDegrees, s.timestampNanos, SystemClock.uptimeMillis()); wake.trySend(Unit) } } },
            onLost = { main.post { rootLost() } }, now = { SystemClock.elapsedRealtime() }).also { it.start() }
    }

    fun stop() {
        listOf(SystemBridge.PREFS, RootHingeStore.PREFS).forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(rootGate) }
        rootFeed?.stop(); rootFeed = null
        sensors?.unregisterListener(this)
    }

    /** Whether the root hinge feed may run right now: the owner's options and the System Bridge switch. */
    private fun rootAllowed() = RootHingeStore.advanced(context) && RootHingeStore.useInFold(context) &&
        hingeSource(SystemBridge.broker(context)) == HingeSource.ROOT_HELPER

    private val rootGate = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        main.post {
            traceEvent("root gate: $key changed, feed=${rootFeed != null} allowed=${rootAllowed()} off=${SystemBridge.isOff(context)} advanced=${RootHingeStore.advanced(context)} use=${RootHingeStore.useInFold(context)}")
            val allowed = rootAllowed()
            if (rootFeed != null && !allowed) {
                traceEvent("root feed stopped by the gate")
                rootFeed?.stop(); rootFeed = null
                registerPublic()
                wake.trySend(Unit)
            } else if (rootFeed == null && allowed) {
                // Switched back on (or the root options turned on) while Home is open: start the feed now, not at the next start.
                val su = RootHingeStore.suPath(context)
                if (su != null) {
                    traceEvent("root feed started by the gate")
                    sensors?.unregisterListener(this)
                    startRootFeed(context.applicationInfo.sourceDir, su)
                    wake.trySend(Unit)
                }
            }
        }
    }

    private fun registerPublic() {
        useSource(HingeSource.PUBLIC_SENSOR, null)
        hinge?.let { sensors?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    /** The root feed ended by itself: say so, and carry on with the public sensor, whose stepped prediction always works. */
    private fun rootLost() {
        if (source != HingeSource.ROOT_HELPER) return
        rootFeed?.stop(); rootFeed = null
        RootHingeStore.markLost(context)
        registerPublic()
        wake.trySend(Unit)
    }

    private fun useSource(next: HingeSource, learned: HingeCapability?) {
        if (source == next && learned == null) return
        source = next
        tracker = if (next == HingeSource.ROOT_HELPER) HingeTracker(learned ?: HingeCapability.CONTINUOUS) else publicTracker()
    }

    /**
     * [coverSeed]: Dual-screen fold only. The strength the cover's preview was last drawn at, when it was really on screen during this fold;
     * the cover then carries on from there instead of starting again at [START_M_ON_COVER]. Null is the usual start.
     *
     * [coverFirst]: Dual-screen fold moved Home to the cover itself while the phone is still closing (see [coverFirstM]). The fold that
     * was under way carries on from the same start, now on the cover.
     */
    fun onDisplaySwitched(now: Long, coverSeed: Float? = null, coverFirst: Boolean = false) {
        traceEvent("display switched, now expanded=$expanded seed=$coverSeed coverFirst=$coverFirst")
        coverSeeded = coverSeed != null && !expanded
        coverStartM = if (coverSeed != null && !expanded) coverSeed.coerceIn(0f, START_M_ON_COVER) else START_M_ON_COVER
        val closeStarted = closeStartAt
        switchedAt = now; waitingForPanel = true; opening = expanded
        falseFolds.realFold()
        wake.trySend(Unit)
        litAt = -1L; flatAt = -1L; closeStartAt = -1L; closedAt = -1L; reopenedAt = -1L; coverLitAt = -1L; coverOpeningAt = -1L
        // Home has just reached the open screen: a fold is a drop from here, not from where the hinge stood before the last fold. Opened
        // again within a second of shutting, the old high mark was still in place, and the half-open hinge read as a fold under way.
        if (expanded) peak = tracker.raw ?: 0f
        zeroDeg = HingeTracker.FLAT_ENTER_DEG; openShownAt = -1L
        coverFirstLight.reset()
        if (coverFirst && !expanded) {
            coverFirstAt = now; coverFirstCloseStart = if (closeStarted >= 0) closeStarted else now
            coverFirstTrough = tracker.raw ?: HingeTracker.FLAT_ENTER_DEG; opening = false
        } else coverFirstAt = -1L
    }

    fun onPanelLit(now: Long) {
        traceEvent("panel lit")
        waitingForPanel = false
        if (expanded) { litAt = now; litAngle = tracker.visual ?: HingeTracker.FLAT_ENTER_DEG; if (tracker.flat) flatAt = now; openShownAt = -1L; if (opensByHinge) followMs = FOLLOW_MS }
        // Seeded from the cover's preview: join the usual focus fade at the point that already looks like the preview did, and play out the rest.
        // Cover first: the cover's light follows the fold itself, so the timed focus fade is not started.
        else if (coverFirstAt >= 0) coverLitAt = -1L
        else coverLitAt = if (coverSeeded) now - (coverFocusStartFor(coverStartM, coverByProgress) * coverFocusMs(reduceMotion)).toLong() else now
    }

    /**
     * Shifts the timed fades (the open screen clearing, the cover coming into focus, the cover's timed opening and the still picture's
     * melt) later by [lostMs], so a held-up frame freezes them rather than skipping them on. The fold away is left alone: its start
     * also teaches how long this person's fold takes, and a stall must not shorten that.
     */
    fun absorbStall(lostMs: Long) {
        if (lostMs <= 0L) return
        if (litAt >= 0) litAt += lostMs
        if (openShownAt >= 0) openShownAt += lostMs
        if (coverLitAt >= 0) coverLitAt += lostMs
        if (coverOpeningAt >= 0) coverOpeningAt += lostMs
        if (coverTargetAt > 0L) coverTargetAt += lostMs
        if (morphFrom >= 0) morphFrom += lostMs
        // The glide between hinge readings too, so a hitch holds a fold that follows the hand where it was instead of jumping it ahead.
        glideFromAt += lostMs; glideToAt += lostMs
    }

    override fun onSensorChanged(event: SensorEvent) {
        onAngle(event.values.firstOrNull() ?: return, event.timestamp, SystemClock.uptimeMillis())
        wake.trySend(Unit)
    }

    /** One hinge reading: split from [onSensorChanged] so recorded folds can be played through it in tests. */
    internal fun onAngle(value: Float, timestampNs: Long, now: Long) {
        val previous = tracker.raw
        val wasFlat = tracker.flat
        val wasClosed = tracker.closed
        if (tracker.feed(value, timestampNs)) prefs.edit().putString(hingeCapabilityKey(source), tracker.capability.name).apply()
        angleAt = now
        if (previous != value) glideTo(value, now)
        if (!expanded) {
            val before = coverAngle
            coverAngle = if (before == null || timestampNs <= coverAngleNs) value
                else before + (1f - kotlin.math.exp(-((timestampNs - coverAngleNs) / 1e9f) / COVER_SMOOTH_S)) * (value - before)
            coverAngleNs = timestampNs
        } else coverAngle = null
        if (detentsOn) detents.feed(value, continuous, now)?.let { onDetent?.invoke(it) } else detents.reset()
        if (previous == null) { peak = value; movedFrom = value; movedAt = now; return }
        if (previous == value) return
        // A phone held still for a while starts a fresh reference, so an old maximum can't turn a small move into a fold.
        if (now - movedAt > STALL_MS && closeStartAt < 0) peak = previous
        if (kotlin.math.abs(value - movedFrom) >= MOVE_DEG) { movedFrom = value; movedAt = now }
        if (!detentsOn && HingeTracker.crossedHalfway(previous, value)) onHalfway?.invoke()
        if (expanded) {
            when {
                // Reached flat while revealing: learn how long lit → flat takes for this person.
                tracker.flat && !wasFlat && litAt >= 0 && flatAt < 0 -> {
                    flatAt = now
                    learnOpen((now - litAt).toFloat())
                }
                // Started folding from flat: keep One UI from sleeping, and start the fold-away.
                wasFlat && !tracker.flat && !falseFolds.muted(now) -> {
                    startClosing(now, value)
                    // The curve begins here, at nothing, and not a tenth of the way in.
                    if (continuous) zeroDeg = glideAngle(now).coerceIn(HingeTracker.FLAT_EXIT_DEG - 5f, HingeTracker.FLAT_ENTER_DEG)
                }
                // Nearly closed: learn how long the fold takes, and make sure the bridge is up.
                tracker.closed && closeStartAt >= 0 && closedAt < 0 -> {
                    closedAt = now
                    learnClose((now - closeStartAt).toFloat())
                    if (stayAwake) FoldLog.timed("stay-awake bridge") { FoldBridgeActivity.start(appContext) }
                }
                // Folding that didn't start from flat (e.g. from half-open): only a real drop counts,
                // so sensor jitter or adjusting a propped phone never starts the bridge.
                !tracker.flat && closeStartAt < 0 && peak - value >= MIN_FOLD_DROP_DEG && !falseFolds.muted(now) -> {
                    startClosing(now, value)
                    if (tracker.closed) closedAt = now
                }
                // Opened back up before closing.
                closeStartAt >= 0 && value - trough >= REOPEN_DEG -> {
                    // It read closed yet the display never switched to the cover: the sensor was wrong, not the hand.
                    if (closedAt >= 0 || wasClosed) falseAlarm(now)
                    // A continuous hinge goes on following the angle back up; a stepped one settles to nothing, so it lets go gently.
                    followMs = if (continuous) FOLLOW_MS else RELEASE_FOLLOW_MS
                    closeStartAt = -1L; closedAt = -1L; reopenedAt = now; peak = value; opening = true
                    FoldBridgeActivity.cancel()
                }
            }
            if (closeStartAt >= 0) trough = minOf(trough, value) else peak = maxOf(peak, value)
            if (stayAwake && closeStartAt >= 0 && !bridgeAsked && value <= BRIDGE_START_DEG) {
                bridgeAsked = true
                FoldLog.timed("stay-awake bridge") { FoldBridgeActivity.start(appContext) }
            }
        } else {
            when {
                // Cover first, and the hand went back before the phone closed: Home returns to the open screen.
                coverFirstAt >= 0 && coverFirstReopened(value, coverFirstTrough) -> abandonCoverFirst("the phone was opened again")
                // Cover first, and the phone is shut: this is how long the fold took.
                coverFirstAt >= 0 && tracker.closed && !wasClosed -> { learnClose((now - coverFirstCloseStart).toFloat()); FoldBridgeActivity.handOff() }
                // Starting to open on the cover: blur the whole cover screen.
                wasClosed && !tracker.closed -> { followMs = FOLLOW_MS; coverOpeningAt = now; coverTarget = 0f; coverTargetAt = 0L; opening = true; onOpeningStarted?.invoke() }
                tracker.closed -> { coverOpeningAt = -1L; coverTarget = 0f; coverTargetAt = 0L }
            }
            if (coverFirstAt >= 0) coverFirstTrough = minOf(coverFirstTrough, value)
        }
    }

    /**
     * The hinge read closed and the open screen stayed. With StandBy lighting the inside of a tent that is how it should be (a narrow tent
     * reads 0), and counting it would mute the fold, and the helper that keeps the phone awake, for minutes after each tent.
     */
    private fun falseAlarm(now: Long) { if (RearPresentation.current != RearPresentation.Holder.STANDBY) falseFolds.falseAlarm(now) }

    private fun startClosing(now: Long, value: Float) {
        followMs = FOLLOW_MS
        // A timed opening fade is checked before the fold below, so a fold begun while it plays was ignored until it ended and then appeared
        // part way in. The fold takes over at once instead; its curve starts from nothing. (By hinge, opening already follows the angle.)
        if (!opensByHinge) { litAt = -1L; flatAt = -1L }
        closeStartAt = now; closedAt = -1L; reopenedAt = -1L; trough = value; opening = false
        onClosingStarted?.invoke()
        // The stay-awake helper is an activity in this app: starting it costs the main thread 40 to 60 ms over the next few frames, and at
        // the very start of a fold that left about ten frames drawn in the first quarter second where thirty were due (frame statistics
        // from a Fold8, 3 Dec 2026). With a real hinge angle it is started further into the fold, where the open screen can hardly be
        // seen ([BRIDGE_START_DEG]); it is only needed by the time the phone shuts, and the shut reading starts it anyway if this did not.
        bridgeAsked = !continuous
        if (stayAwake && !continuous) FoldLog.timed("stay-awake bridge") { FoldBridgeActivity.start(appContext) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** How fast the effect follows its target. Quick while it tracks the hand; slower when it lets go, so a release is not a snap. */
    var followMs = FOLLOW_MS; private set

    /** The effect strength for the hinge as it is now: nothing at flat, growing as the phone closes, a little short of full at closed. */
    private fun foldStrengthAtAngle(): Float = easeInOutSine(foldProgressAtAngle()) * HOLD_M_BEFORE_CLOSED

    /** How far the fold has gone for the hinge as it is now: 0 at [zeroDeg], 1 where shut is read. */
    private fun foldProgressAtAngle(): Float = foldProgressAt(if (continuous) glideAngle(frameAt) else tracker.visual ?: zeroDeg)
    private fun foldProgressAt(degrees: Float): Float = ((zeroDeg - degrees) / (zeroDeg - HingeTracker.CLOSED_ENTER_DEG)).coerceIn(0f, 1f)

    /**
     * With a real hinge angle, opening is the fold played backward, as the Duo's is: at each angle the open screen shows what the
     * fold showed there, so it follows the hand and not a clock. Steps cannot say where the hinge is, and Reduce Motion keeps its
     * short fade, so both stay timed.
     */
    private val opensByHinge get() = continuous && !reduceMotion

    fun targetM(now: Long): Float { frameAt = now; return targetAt(now) }

    private fun targetAt(now: Long): Float = when {
        waitingForPanel -> if (expanded) (if (opensByHinge) foldStrengthAtAngle() else unfoldStart) else coverStartM

        // Unfold with a real hinge angle: the fold played backward, from the angle where the panel lights to flat.
        expanded && litAt >= 0 && opensByHinge -> {
            // It follows the hand, but never clears faster than the whole fold in OPEN_CLEAR_MS: a quick hand is flat before the screen has
            // drawn a few frames, and the fold would be gone without being seen. A hand that stops part way (flex mode), or never reaches
            // flat, lets it clear at that same pace, so Home is never left blurred.
            val stalled = now - maxOf(movedAt, litAt) > STALL_MS || now - litAt > REOPEN_FOLLOW_MS
            // Flat is read from the hinge itself, so the last few degrees of the glide do not hold the picture back.
            val hinge = if (tracker.flat) 0f else foldProgressAtAngle()
            val floor = if (openShownAt < 0) hinge else openShown - (now - openShownAt).coerceAtLeast(0L) / OPEN_CLEAR_MS
            openShown = (if (stalled) floor else maxOf(hinge, floor)).coerceAtLeast(0f); openShownAt = now
            if (openShown <= 0f) { litAt = -1L; flatAt = -1L; openShownAt = -1L; 0f } else easeInOutSine(openShown) * HOLD_M_BEFORE_CLOSED
        }

        // Unfold, like iPhone Duo: the rotating (left) half fades from dark and blurred to clear. Recording the
        // Fold8 showed the panel lights only as the hinge is nearly flat, so a hinge-bound fade was over before it
        // was visible. The fade is a steady, fixed-length ease from the moment the panel is lit instead.
        expanded && litAt >= 0 -> {
            val t = ((now - litAt) / unfoldFadeMs(reduceMotion)).coerceIn(0f, 1f)
            if (t >= 1f) { litAt = -1L; flatAt = -1L; 0f }
            else {
                val timed = unfoldStart * (1f - easeInOutSine(t))
                // With a continuous sensor, a hand that's already flat clears sooner; the timed fade still caps it,
                // so holding the phone half open never leaves Home blurred.
                val flatDeg = HingeTracker.FLAT_ENTER_DEG
                val byAngle = (tracker.visual ?: flatDeg).let { a -> if (litAngle >= flatDeg) 0f else ((flatDeg - a) / (flatDeg - litAngle)).coerceIn(0f, 1f) }
                if (continuous) minOf(timed, unfoldStart * byAngle) else timed
            }
        }

        // Fold: blur builds with the hinge (continuous) or at the learned speed (stepped), complete at closed.
        expanded && closeStartAt >= 0 -> {
            val since = (now - closeStartAt).toFloat()
            val stalled = closedAt < 0 && (if (continuous) now - movedAt > STALL_MS else now - angleAt > predictedCloseMs + STALL_MS)
            when {
                stalled -> {
                    // Still reading closed with the inner screen up: the sensor was wrong. Half-open (flex mode) is not a strike.
                    if (tracker.closed) { falseAlarm(now); FoldBridgeActivity.cancel() }
                    closeStartAt = -1L; peak = tracker.raw ?: 0f; followMs = RELEASE_FOLLOW_MS; 0f // deliberately half-open (flex mode): clear, gently, on a stepped hinge as on a continuous one
                }
                // Never stuck dimmed. Closed for this long and still on the inner screen means the closed reading was false.
                closedAt >= 0 && now - closedAt > CLOSED_STALL_MS -> { falseAlarm(now); FoldBridgeActivity.cancel(); closeStartAt = -1L; closedAt = -1L; followMs = RELEASE_FOLLOW_MS; 0f }
                closedAt >= 0 -> 1f
                continuous -> foldStrengthAtAngle()
                else -> easeInOutSine((since / predictedCloseMs).coerceIn(0f, 1f)) * HOLD_M_BEFORE_CLOSED
            }
        }

        // Reopened before closing. With a continuous angle the effect keeps following the hinge back up to flat, so closing
        // halfway and opening again is one smooth motion in both directions; with steps it settles back.
        expanded && reopenedAt >= 0 -> {
            if (continuous) {
                when {
                    tracker.flat -> { reopenedAt = -1L; 0f }
                    // Held part way (flex mode) or never reaching flat: let go, gently, rather than hold or snap.
                    now - movedAt > STALL_MS || now - reopenedAt > REOPEN_FOLLOW_MS -> { reopenedAt = -1L; followMs = RELEASE_FOLLOW_MS; 0f }
                    else -> foldStrengthAtAngle()
                }
            } else { if (now - reopenedAt > FINISH_MS * 2) reopenedAt = -1L; 0f }
        }

        // Cover first (Dual-screen fold): Home is already on the cover and the phone is still closing.
        !expanded && coverFirstAt >= 0 -> coverFirstM(now)

        // Opening from the cover: quick whole-screen blur until the inner display takes over.
        !expanded && coverOpeningAt >= 0 -> {
            if (now - coverOpeningAt > COVER_OPEN_STALL_MS) { coverOpeningAt = -1L; 0f }
            else if (continuous) {
                val want = coverBuildAtAngle(coverAngle ?: tracker.visual ?: 0f)
                // Going up it may rise at most COVER_RISE_PER_S, so a flick still builds over a visible moment and never steps by a fifth in a frame;
                // going back down it follows the hand at once.
                coverTarget = if (coverTargetAt == 0L) minOf(want, COVER_FIRST_STEP) // the first frame starts gently
                    else if (want <= coverTarget) want
                    else minOf(want, coverTarget + COVER_RISE_PER_S * ((now - coverTargetAt).coerceIn(0L, 100L) / 1000f))
                coverTargetAt = now
                coverTarget
            }
            else ((now - coverOpeningAt) / COVER_OPEN_MS).coerceIn(0f, 1f).let { t ->
                if (coverByProgress) com.mccal.folio.duet.DuetClip.strength(coverOpenProgress(t)) else easeInOutSine(t)
            }.also {
                // Remembered, so a angle that turns out to be continuous carries on from here and not from nothing.
                coverTarget = it; coverTargetAt = now
            }
        }

        // Cover after folding: short focus-in.
        !expanded && coverLitAt >= 0 -> {
            val t = ((now - coverLitAt) / coverFocusMs(reduceMotion)).coerceIn(0f, 1f)
            if (t >= 1f) { coverLitAt = -1L; 0f } else coverFocusM(t, coverByProgress)
        }
        else -> 0f
    }

    /** Whether this switch to the cover carried on from the cover's preview (Dual-screen fold), so nothing else covers its first frames. */
    var coverSeeded = false; private set
    private var coverStartM = START_M_ON_COVER
    /** The hinge reads shut, or flat: steps of a fold worth a line in a bug report ([FoldLog]). */
    val shut get() = tracker.closed
    val flat get() = tracker.flat
    /** The hinge angle as the fold effect sees it, for the Dual-screen fold log. */
    val hingeAngle: Float? get() = tracker.visual
    /** True where the angle between the hinge's steps is a guess from learned timing (the Fold8's public sensor reports only 0, 90 and 180). */
    val closingAngleEstimated get() = !continuous

    /**
     * Dual-screen fold: how much of its light the cover shows right now while the open screen folds (0 dark, 1 clean), or null when no fold
     * is under way and nothing is left showing. The light aims at a straight line across the whole fold ([previewLightAt]) and moves toward
     * it by at most [PREVIEW_LIGHT_PER_S] ([PreviewLight]), so it rises evenly and nothing can make it jump: not a hinge that reports
     * "closed" early, not a late frame, not a fast hand. A fold that is abandoned lets the light down the same way instead of cutting it.
     * On a continuous angle it follows the hinge; on a stepped one the angle is estimated from how long this person's fold takes
     * ([estimatedClosingAngle]), so the motion between steps is a prediction, as the open screen's is.
     *
     * It used to be the cover's opening look run backwards ([coverBuildAtAngle]): Duo Clip then kept the lit cover 97% dark until about
     * 38 degrees from shut and brought the last quarter of its light in over the final two degrees, a frame or two (1 Dec 2026).
     */
    fun coverPreviewLight(now: Long): Float? {
        // Home is on the cover now: the preview has handed over, and its light starts from nothing at the next fold.
        if (!expanded) { preview.reset(); return null }
        val target = if (!closing) null else when {
            // The glide, not the last reading: readings come 25 a second, and the light stepped with each of them.
            continuous -> glideAngle(now)
            closedAt >= 0 -> 0f
            else -> estimatedClosingAngle((now - closeStartAt) / predictedCloseMs)
        }.let { angle -> previewLightAt(foldFraction(angle)) * previewLetDown(angle) }
        return preview.step(now, target)
    }
    private val preview = PreviewLight()
    /** True while the cover's preview still shows some light, so the frame loop keeps running until it has been let down. */
    val previewShowing get() = expanded && preview.showing

    // Cover first (Dual-screen fold). Folio asked Android to move Home onto the cover as the fold began, so Home itself is live there
    // while the hinge is still moving, and closing the phone changes nothing on the cover: no black frame and no second start.
    private var coverFirstAt = -1L
    private var coverFirstCloseStart = -1L
    private var coverFirstTrough = 0f
    private val coverFirstLight = PreviewLight()
    /** True while Home is on the cover ahead of the hinge. */
    val coverFirst get() = coverFirstAt >= 0 && !expanded
    /** This fold will move Home to the cover, so the open screen dims to black first ([coverFirstBlackout]). Set each frame by [FoldTransitionHost]. */
    var coverFirstArmed = false
    /** How black the open screen should be while a cover-first fold waits to move Home: 0 clear, 1 black. 0 whenever no such fold is closing. */
    fun coverFirstBlackoutTarget(now: Long): Float =
        if (coverFirstArmed && expanded && closeStartAt >= 0) coverFirstBlackout((now - closeStartAt).toFloat(), coverFirstLeadMs(predictedCloseMs)) else 0f
    /** The open screen has had its time to dim and the phone is not shut yet: Home can be asked onto the cover without cutting anything off. */
    fun coverFirstLeadOver(now: Long): Boolean =
        closeStartAt >= 0 && !tracker.closed && now - closeStartAt >= coverFirstLeadMs(predictedCloseMs)
    /** The look and Intensity the cover is drawn with, so its light can be turned into a strength. Set by [FoldTransitionHost]. */
    var coverFirstStyle: com.mccal.folio.duet.DuetStyle? = null
    var coverFirstIntensity = 1f
    /** The fold was given up with Home already on the cover: whoever moved Home there moves it back. */
    var onCoverFirstAbandoned: ((String) -> Unit)? = null

    private fun abandonCoverFirst(why: String) {
        if (coverFirstAt < 0) return
        traceEvent("cover first abandoned: $why")
        coverFirstAt = -1L; coverFirstLight.reset(); opening = true
        FoldBridgeActivity.cancel()
        onCoverFirstAbandoned?.invoke(why)
    }

    /**
     * The cover's strength while Home is there ahead of the hinge. Its light rises with the fold exactly as the preview's did
     * ([previewLightAt] under [PreviewLight]'s cap), so it follows the hand, cannot jump, and is clean as the phone shuts. A phone that
     * stays part open gives Home back to the open screen after [COVER_FIRST_STALL_MS].
     */
    private fun coverFirstM(now: Long): Float {
        val shut = tracker.closed
        if (!shut && now - coverFirstAt > COVER_FIRST_STALL_MS) { abandonCoverFirst("the phone stayed part open"); return 0f }
        val angle = coverFirstAngle(shut, continuous, if (continuous) glideAngle(now) else tracker.visual, (now - coverFirstCloseStart).toFloat(), predictedCloseMs)
        val light = coverFirstLight.step(now, previewLightAt(foldFraction(angle))) ?: 0f
        if (coverFirstDone(shut, light)) { coverFirstAt = -1L; coverFirstLight.reset(); FoldBridgeActivity.handOff(); return 0f }
        val style = coverFirstStyle ?: return 1f - light
        return coverPreviewStrength(light, style, coverFirstIntensity)
    }

    private fun learnOpen(ms: Float) {
        predictedOpenMs = (predictedOpenMs * .7f + ms.coerceIn(200f, 1400f) * .3f)
        prefs.edit().putFloat("fold_open_ms", predictedOpenMs).apply()
    }

    private fun learnClose(ms: Float) {
        predictedCloseMs = (predictedCloseMs * .7f + ms.coerceIn(250f, 1800f) * .3f)
        prefs.edit().putFloat("fold_close_ms", predictedCloseMs).apply()
    }
}
/**
 * How far along the cover's opening is, at a hinge angle: a straight ramp from closed to the handoff. The Duo shader eases it once (a
 * smoothstep, as Apple's outer screen does with angle / 90), so this must stay linear: an ease here as well stacked a second one on
 * top and made the frost appear late and rush in through the middle (found 7 Oct 2026, comparing with the Duo model).
 */
internal fun coverBuildAtAngle(angle: Float): Float =
    ((angle - COVER_BUILD_START_DEG) / (COVER_BUILD_END_DEG - COVER_BUILD_START_DEG)).coerceIn(0f, 1f)

/**
 * A soft light along the cover's hinge edge while it opens: nothing at the start, strongest half way, gone by the handoff, like light
 * spilling out of the gap. Kept faint on purpose; none under Reduce Motion.
 */
internal fun coverLightAlpha(m: Float, reduceMotion: Boolean): Float =
    if (reduceMotion) 0f else kotlin.math.sin(Math.PI.toFloat() * m.coerceIn(0f, 1f)) * COVER_LIGHT

/** Which edge of the cover is the hinge edge: left in the natural orientation, bottom at 90, right at 180, top at 270 (as [foldGeometry]). */
internal enum class CoverEdge { LEFT, RIGHT, TOP, BOTTOM }
internal fun coverHingeEdge(g: FoldGeometry): CoverEdge = when {
    !g.horizontal && !g.movingAfterHinge -> CoverEdge.LEFT
    !g.horizontal -> CoverEdge.RIGHT
    !g.movingAfterHinge -> CoverEdge.TOP
    else -> CoverEdge.BOTTOM
}

/**
 * How long the open screen takes to come into focus once its panel lights. The Duo clip's own frost takes about a second to clear (traced
 * 24 Nov 2026: Folio's cleared in 0.65 s), so the fade is longer than it was; with Reduce Motion on it keeps the short, plain length.
 * Where the hinge angle is continuous, the angle still sets the pace and this only caps it (see [FoldTimeline.targetM]).
 */
internal fun unfoldFadeMs(reduceMotion: Boolean): Float = if (reduceMotion) UNFOLD_FADE_MS else UNFOLD_FADE_LONG_MS

/** The same for the cover, which comes into focus after folding. */
internal fun coverFocusMs(reduceMotion: Boolean): Float = if (reduceMotion) COVER_MS else COVER_FOCUS_LONG_MS

/**
 * How much of a frame the timed fades should not count: the part over [FRAME_STEP_MAX_MS] for a hitch someone sees (traced on the Fold8,
 * 24 Nov 2026: one of 50 to 120 ms just after each new screen lights), and nothing for a gap longer than [STALL_ABSORB_MAX_MS], which
 * is a pause (the screen off) that nobody watched, so the fade does not wait on it.
 */
internal fun stallToAbsorb(frameMs: Float): Long =
    if (frameMs <= FRAME_STEP_MAX_MS || frameMs > STALL_ABSORB_MAX_MS) 0L else (frameMs - FRAME_STEP_MAX_MS).toLong()

/**
 * How far the fold has gone at [t] (0 to 1) of Duo Clip's cover coming into focus. Falling as (1 - t)² gives the part that shows (the
 * shade lifting and the blur letting go, below about 0.15) the last 40% of the fade, about as long as the open screen's own, and it
 * eases out at the end; the start goes quickly, through a stretch that is dark on screen anyway.
 */
internal fun coverClearProgress(t: Float): Float { val left = 1f - t.coerceIn(0f, 1f); return left * left }

/**
 * Below this the effect is let go to exactly 0 once its target is 0. Duo Clip's blur is already about half at 0.003 (its look
 * changes most at the low end), so letting go there dropped half the blur in one frame at the end of every fade; it waits until
 * nothing shows. The other styles change evenly with the strength, so 0.003 is already invisible for them.
 */
internal fun settleBelow(clip: Boolean): Float = if (clip) CLIP_SETTLE else .003f
private const val CLIP_SETTLE = 1e-6f

/** The cover coming into focus after a fold, at [t] (0 to 1) of its fade: Duo Clip is timed by how far the fold has gone, the others by strength. */
internal fun coverFocusM(t: Float, byProgress: Boolean): Float =
    if (byProgress) com.mccal.folio.duet.DuetClip.strength(coverClearProgress(t)) else START_M_ON_COVER * (1f - easeInOutSine(t.coerceIn(0f, 1f)))

/**
 * Where in the cover's focus fade the strength is [m]: 0 for a cover as strong as the fade's start (or stronger), 1 for a clean one. The fade
 * only falls, so the place is found by halving. A fold seeded from the cover's preview joins the fade here, so it neither repeats nor jumps.
 */
internal fun coverFocusStartFor(m: Float, byProgress: Boolean): Float {
    if (m >= coverFocusM(0f, byProgress)) return 0f
    if (m <= 0f) return 1f
    var low = 0f; var high = 1f
    repeat(24) { val mid = (low + high) / 2f; if (coverFocusM(mid, byProgress) > m) low = mid else high = mid }
    return (low + high) / 2f
}

/** How far a fold has gone at a hinge angle: 0 while flat, 1 at closed, a straight line between. */
internal fun foldFraction(angle: Float): Float =
    ((HingeTracker.FLAT_ENTER_DEG - angle) / (HingeTracker.FLAT_ENTER_DEG - HingeTracker.CLOSED_ENTER_DEG)).coerceIn(0f, 1f)

/** The light the cover's preview aims for at [fraction] of the fold: a dim, frosted Home as the fold begins, clean at closed, a straight line between. */
/**
 * How much of its light the cover's preview keeps near the shut. As the phone shuts Android ends the preview, and the cover is dark
 * for 0.3 to 0.5 s before Home's own picture is lit there. With the preview at full light that read as the cover blinking black
 * (seen on a Fold8, 3 Dec 2026), and it cannot be asked away: Android turns the cover off and on whenever Home moves onto it. So
 * the light is let down again over the last of the fold, from [PREVIEW_FALL_FROM_DEG] to nothing by [PREVIEW_DARK_DEG], and the dark
 * gap falls on a cover that is already dark. Home then comes into focus from the dark, as it does after any fold.
 */
internal fun previewLetDown(angle: Float): Float {
    val t = ((angle - PREVIEW_DARK_DEG) / (PREVIEW_FALL_FROM_DEG - PREVIEW_DARK_DEG)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
internal const val PREVIEW_FALL_FROM_DEG = 55f
internal const val PREVIEW_DARK_DEG = 15f

internal fun previewLightAt(fraction: Float): Float = PREVIEW_LIGHT_START + (1f - PREVIEW_LIGHT_START) * fraction.coerceIn(0f, 1f)

/** Where the preview's light begins: dim enough to read as a screen waking, far from black so the cover never sits lit and empty. */
internal const val PREVIEW_LIGHT_START = .2f
/** The most the preview's light may change in a second, up or down: all of it takes at least 0.4 s. An ordinary fold asks for about 1 a second. */
internal const val PREVIEW_LIGHT_PER_S = 2.5f
/** A late frame counts as at most this long, so a hitch cannot be made up in one step (at the cap that is 8% of the cover's light). */
internal const val PREVIEW_STEP_MAX_MS = 32f
/** Under this the preview shows nothing, and an abandoned fold's light is done going down. */
internal const val PREVIEW_LIGHT_GONE = .01f

/** One frame's move of the preview's light toward [target]: never more than the cap allows for the time that passed. */
internal fun previewLightStep(light: Float, target: Float, dtMs: Float): Float {
    val most = PREVIEW_LIGHT_PER_S * dtMs.coerceIn(0f, PREVIEW_STEP_MAX_MS) / 1000f
    return (light + (target - light).coerceIn(-most, most)).coerceIn(0f, 1f)
}

/**
 * The cover preview's light through one fold. It starts from nothing (the cover was dark), follows the target under the cap, and when the
 * fold stops being a fold (reopened, or a false reading) it is let down to nothing the same way before it says there is nothing to show.
 */
internal class PreviewLight {
    var light = 0f; private set
    private var at = -1L
    val showing get() = light > 0f

    /** [target]: the light to aim for, or null when no fold is under way. Returns the light to show now, or null once nothing shows. */
    fun step(now: Long, target: Float?): Float? {
        if (target == null && light <= 0f) { at = -1L; return null }
        val dt = if (at < 0) 0f else (now - at).toFloat()
        at = now
        light = previewLightStep(light, target ?: 0f, dt)
        if (target == null && light <= PREVIEW_LIGHT_GONE) { reset(); return null }
        return light
    }

    fun reset() { light = 0f; at = -1L }
}

/** The hinge angle guessed at [fraction] (0 to 1) of a fold whose length was learned, where the sensor reports only steps: a steady close from flat. */
internal fun estimatedClosingAngle(fraction: Float): Float = 180f * (1f - fraction.coerceIn(0f, 1f))

/**
 * Cover first: the hinge angle the cover's light follows. Shut is shut; a continuous sensor is read as it is; a stepped one is guessed
 * from how long this person's fold takes, counted from where the fold began on the open screen.
 */
internal fun coverFirstAngle(shut: Boolean, continuous: Boolean, visual: Float?, sinceCloseStartMs: Float, predictedCloseMs: Float): Float = when {
    shut -> 0f
    continuous -> visual ?: HingeTracker.FLAT_ENTER_DEG
    else -> estimatedClosingAngle(sinceCloseStartMs / predictedCloseMs.coerceAtLeast(1f))
}

/** Cover first is over once the phone is shut and the cover shows all of its light. */
internal fun coverFirstDone(shut: Boolean, light: Float): Boolean = shut && light >= COVER_FIRST_CLEAN

/** Cover first: the hinge came back up by a real amount from its lowest reading, so the fold was given up. */
internal fun coverFirstReopened(value: Float, lowest: Float): Boolean = value - lowest >= COVER_FIRST_REOPEN_DEG

/**
 * Cover first: how long the open screen takes to dim to black before Home is asked onto the cover. Android turns the open screen off
 * for about a third of a second when Home moves (measured on a Fold8, 2 Dec 2026) and there is no drawing on it through that, so the
 * move waits until the screen is black and the cut shows nothing. Most of how long this phone's folds take, the way the Duo's own
 * dim runs for most of its fold (about 1.4 s in a recording), which still leaves time for Home to reach the cover as the phone shuts.
 */
internal fun coverFirstLeadMs(predictedCloseMs: Float): Float =
    (predictedCloseMs * COVER_FIRST_LEAD_PART).coerceIn(COVER_FIRST_LEAD_MIN_MS, COVER_FIRST_LEAD_MAX_MS)

/**
 * How black the open screen is during that lead, 0 clear to 1 black: a straight rise in the black laid over it. Light falls faster
 * than the black rises (about the square of what is left), which is the shape of the Duo's dim: quick at first, a long dark tail.
 * It is fully black a little before the lead is over, so the drawn screen has caught up by the time Home is asked across.
 */
internal fun coverFirstBlackout(sinceMs: Float, leadMs: Float): Float =
    (sinceMs / (leadMs * COVER_FIRST_LEAD_BLACK_PART).coerceAtLeast(1f)).coerceIn(0f, 1f)

internal const val COVER_FIRST_LEAD_PART = .75f
internal const val COVER_FIRST_LEAD_MIN_MS = 400f
internal const val COVER_FIRST_LEAD_MAX_MS = 1_400f
private const val COVER_FIRST_LEAD_BLACK_PART = .92f
/** The open screen counts as black from here: Home may move. */
internal const val COVER_FIRST_BLACK_ENOUGH = .97f
/** How gently the black lets go when a fold is given up before Home has moved, so the screen comes back without a pop. */
private const val COVER_FIRST_BLACK_RELEASE_MS = 150f

/** The cover counts as clean from here; the last sliver is not worth another frame. */
internal const val COVER_FIRST_CLEAN = .995f
/** With Home on the cover, a phone still not shut after this long is being held part open, and Home goes back to the open screen. */
internal const val COVER_FIRST_STALL_MS = 3_000L
/** A real change of the hinge, the same size that counts as opening again on the open screen. */
internal const val COVER_FIRST_REOPEN_DEG = 15f

/** The same while the cover opens: an ease in how far the fold has gone, so the blur comes in over about 70 ms instead of a few frames. */
internal fun coverOpenProgress(t: Float): Float = easeInOutSine(t.coerceIn(0f, 1f))

private fun easeInOutSine(t: Float): Float = (-(kotlin.math.cos(Math.PI * t) - 1) / 2).toFloat()

@RequiresApi(33)
/** Share of the morph during which the still picture stays fully visible. */
private const val STILL_HOLD = .55f
private const val MORPH_UNFOLD_MS = 650f
private const val MORPH_FOLD_MS = 420f
/** Inner panel lights around 120–135° on Z Fold: the cover half is still ~50° from flat. */
private const val START_M_ON_UNFOLD = 1f
/** Unfold fade length (the iPhone Duo reveal reads as ~half a second). */
private const val UNFOLD_FADE_MS = 520f
private const val UNFOLD_FADE_LONG_MS = 900f
private const val COVER_FOCUS_LONG_MS = 820f
/** Strongest whole-screen dim while folding. */
private const val FOLD_DIM = .6f
private const val HOLD_M_BEFORE_CLOSED = .9f
// Measured on a Galaxy Z Fold8: the hinge reports only 0/90/180° on a 200 ms grid, so "flat" can arrive up to
// 200 ms after the panel is really flat. Finish faster once it does so the reveal doesn't trail the hand.
private const val FINISH_MS = 120f
private const val STALL_MS = 900f
/** Traced on the Fold8 (28 Sep 2026): at 380 ms with an ease-out, the cover had cleared before Samsung's own screen-on
 * fade was over, so nobody saw it. Longer, and held at first, it reads as the cover coming into focus. */
private const val COVER_MS = 560f
/** The cover lights right at closed, where the Duo outer screen is nearly clean: a light settle. */
private const val START_M_ON_COVER = 1f
private const val COVER_OPEN_MS = 300f
/** The cover's own angle filter: about 7 degrees behind a 300 deg/s opening, against about 21 for the shared one. */
private const val COVER_SMOOTH_S = .025f
/**
 * The cover effect rises by at most this much per second (a full build takes at least 0.17 s): traced flicks stepped 16 to 31% in one frame. At 5 a
 * 557 deg/s flick reached only 85% before the inner screen took over (traced 7 Oct 2026), so 6, which reaches full in time.
 */
private const val COVER_RISE_PER_S = 6f
/** The very first frame of a continuous opening can show at most this much, so the effect starts from nothing. */
private const val COVER_FIRST_STEP = .02f
/** From the closed threshold to 90 degrees, as the Duo model (angle / 90): the cover reads open past 12 degrees and is full by the handoff. */
private const val COVER_BUILD_START_DEG = 5f
private const val COVER_BUILD_END_DEG = 90f
/** The brightest the hinge light gets (white at 14%): a hint of light, not a glow. */
private const val COVER_LIGHT = .14f
/** How far into the cover the light reaches from the hinge edge. */
private const val COVER_LIGHT_REACH = .42f
private const val COVER_OPEN_STALL_MS = 2_000L
private const val FOLLOW_MS = 28f
private const val TRACE_TAG = "FolioFoldTrace"
/** Letting go of the effect (a held, half-open phone): a short, soft release instead of a snap. */
private const val RELEASE_FOLLOW_MS = 150f
/** After reopening, how long the effect may keep following the hinge before it lets go on its own. */
private const val REOPEN_FOLLOW_MS = 4_000L
/** With a real hinge angle, the angle at which a fold starts the stay-awake helper. */
private const val BRIDGE_START_DEG = 70f
/** The hinge angle at which Duo Clip's open screen has reached its end picture on a real angle (see DuetClip.DONE_AT_ANGLE). */
internal const val CLIP_DONE_DEG = 20f
/** The glide between hinge readings: the usual gap on a Fold8, and the least and most one gap is taken to be. */
private const val GLIDE_USUAL_MS = 40L
private const val GLIDE_MIN_MS = 8L
private const val GLIDE_MAX_MS = 80L
/** Opening by hinge: the least time the whole fold may take to clear. The Duo's own opening clears its half of that in about 0.8 s. */
private const val OPEN_CLEAR_MS = 1_600f
private const val MIN_FOLD_DROP_DEG = 20f
private const val CLOSED_STALL_MS = 1_800L
private const val LIT_TIMEOUT_MS = 1_200L
private const val IDLE_WAIT_MS = 500L
/** The longest step one frame may move the effect: 1.5 frames at 60 Hz, three at 120 Hz. */
internal const val FRAME_STEP_MAX_MS = 25f
/** Past this a gap is a pause, not a hitch (see [stallToAbsorb]). */
internal const val STALL_ABSORB_MAX_MS = 300f
private const val MOVE_DEG = 3f
private const val REOPEN_DEG = 15f

/**
 * The fold effect on a preview (Settings): [m] 0 is open and clear, 1 half folded. Same shader and sweep as Home,
 * with the hinge down the middle and the left half moving.
 */
@Composable
internal fun Modifier.foldPreviewEffect(style: DuetStyle = DuetStyles.DEFAULT, m: () -> Float): Modifier {
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) DuetShader() else null }
    return graphicsLayer {
        val value = m()
        if (shader != null && Build.VERSION.SDK_INT >= 33) renderEffect = if (value > 0f)
            shader.effect(size.width, size.height, value, cover = false, geometry = FoldGeometry(false, size.width / 2f, false), style = style) else null
    }.then(if (shader == null) Modifier.drawWithContent {
        drawContent()
        // Below Android 13 there's no shader, so a style only sets how dark the shade gets.
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = (m() * style.darkening).coerceIn(0f, 1f)), .5f to Color.Transparent, startX = 0f, endX = size.width))
    } else Modifier)
}

/** The display's corner radius in pixels (the top-left one; the Fold8's four match), or 0 where Android doesn't say. */
internal fun screenCornerPx(view: android.view.View): Float =
    if (Build.VERSION.SDK_INT >= 31) view.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f
    else 0f

/** The fold effect's layout: which way the hinge runs, where it is, and which side of it moves. */
internal data class FoldGeometry(val horizontal: Boolean, val hingePx: Float, val movingAfterHinge: Boolean)

/**
 * In the natural orientation (unfolded landscape; cover portrait) the moving half, or the cover's hinge edge, is
 * on the left. Display rotation moves that edge: 90° to the bottom, 180° to the right, 270° to the top. A real
 * hinge from WindowManager gives the exact position; otherwise it's the middle.
 */
internal fun foldGeometry(rotation: Int, hinge: Hinge?, width: Float, height: Float): FoldGeometry {
    val horizontal = rotation == android.view.Surface.ROTATION_90 || rotation == android.view.Surface.ROTATION_270
    val after = rotation == android.view.Surface.ROTATION_90 || rotation == android.view.Surface.ROTATION_180
    val middle = if (horizontal) height / 2f else width / 2f
    val position = hinge?.takeIf { it.vertical != horizontal }?.let { (it.startPx + it.endPx) / 2f } ?: middle
    return FoldGeometry(horizontal, position, after)
}
