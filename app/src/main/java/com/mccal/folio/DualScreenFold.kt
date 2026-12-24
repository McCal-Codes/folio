@file:OptIn(androidx.window.core.ExperimentalWindowApi::class)

package com.mccal.folio

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaInfo
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSession
import androidx.window.area.WindowAreaSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import com.mccal.folio.duet.DuetClip
import com.mccal.folio.duet.DuetShader
import com.mccal.folio.duet.DuetStyle

/**
 * Dual-screen fold (experimental, off by default): while the open Fold closes from Home, the cover screen is lit early and shows
 * the cover's Home coming into focus, so for part of the fold both screens animate; when Android moves Home onto the cover, Home
 * carries on from the strength the cover was last drawn at instead of starting its blur again.
 *
 * It asks Android for the rear-facing window area ([WindowAreaController.presentContentOnWindowArea], the same public API
 * StandBy's ambient glow uses). Whether a Galaxy Z Fold8 grants that area, lights the cover while the hinge is moving, or keeps
 * it lit as the phone closes is not known from the documentation, so everything here is written to fall back: with no area, no
 * session or no first frame on the cover, Folio's fold plays exactly as before ([FoldTransitionHost]'s panel-lit path).
 *
 * Cover first (2 Dec 2026). Where the phone lets Folio move Home itself onto the cover ([WindowAreaController.transferActivityToWindowArea],
 * the library's rear display mode), that is what a fold does: Home is asked across as the fold begins, runs live on the cover while the
 * hinge is still moving, and closing the phone then changes nothing there. Measured on two Fold8s on 1 Dec 2026: the request is
 * granted to a launcher with no dialog, and a real close from that state left the cover at a steady brightness, where the preview
 * above left it black for 0.3 to 0.47 s while Android ended the session and moved Home. The open screen goes dark at the move. The
 * preview is still what a phone without that operation gets, and what the test pattern uses.
 *
 * There is one owner of the hinge, the direction and the progress: [FoldTimeline]. The cover's light comes from
 * [FoldTimeline.coverPreviewLight], which rises evenly over the fold and can only change so fast, and is turned into the strength that
 * shows that much light ([coverPreviewStrength]) once a frame by the fold's own frame loop; nothing in this file has a clock.
 */
/**
 * [coverFirst] picks the other order, for a phone that can move Home across itself: the open screen dims to black, then Home moves
 * to the cover. Off (the start), the cover lights and comes into focus while the open screen is still folding. On a Fold8 the first
 * shows the cover only in the fold's last degrees, because Android switches the open screen off for about 0.3 s at the move; the second
 * has the cover black for 0.3 to 0.5 s as the phone shuts. McCal asked for the second back as the usual one on 2 Dec 2026.
 */
internal data class DualFoldOptions(val on: Boolean = false, val probe: Boolean = false, val coverFirst: Boolean = false) {
    companion object {
        const val KEY_ON = "fold_dual_screen"
        const val KEY_PROBE = "fold_dual_probe"
        const val KEY_COVER_FIRST = "fold_dual_cover_first"
        fun read(prefs: SharedPreferences) = DualFoldOptions(prefs.getBoolean(KEY_ON, false), prefs.getBoolean(KEY_PROBE, false), prefs.getBoolean(KEY_COVER_FIRST, false))
        fun write(prefs: SharedPreferences, o: DualFoldOptions) {
            prefs.edit().putBoolean(KEY_ON, o.on).putBoolean(KEY_PROBE, o.probe).putBoolean(KEY_COVER_FIRST, o.coverFirst).apply()
        }
    }
}

@Composable
internal fun rememberDualFoldOptions(context: Context): State<DualFoldOptions> {
    val prefs = remember { FoldMotionOptions.prefs(context) }
    val state = remember { mutableStateOf(DualFoldOptions.read(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == DualFoldOptions.KEY_ON || key == DualFoldOptions.KEY_PROBE || key == DualFoldOptions.KEY_COVER_FIRST) state.value = DualFoldOptions.read(p)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

/** What the phone last said about presenting on its rear-facing (cover) screen, for Settings and the log. */
internal enum class RearAreaStatus(val label: Int) {
    UNKNOWN(R.string.duet_dual_status_unknown),
    NO_AREA(R.string.duet_dual_status_no_area),
    UNSUPPORTED(R.string.duet_dual_status_unsupported),
    UNAVAILABLE(R.string.duet_dual_status_unavailable),
    AVAILABLE(R.string.duet_dual_status_available),
    ACTIVE(R.string.duet_dual_status_active);

    companion object {
        /** From the library's status, by name so a status added later reads as unknown rather than failing. */
        fun of(hasRearArea: Boolean, status: String?): RearAreaStatus = when {
            !hasRearArea -> NO_AREA
            status == null -> UNSUPPORTED
            "UNSUPPORTED" in status -> UNSUPPORTED
            "UNAVAILABLE" in status -> UNAVAILABLE
            "AVAILABLE" in status -> AVAILABLE
            "ACTIVE" in status || "PRESENT" in status -> ACTIVE
            else -> UNKNOWN
        }
    }
}

/**
 * The probe's log. Every line starts `t=<SystemClock.uptimeMillis()>`, the same clock [FoldTimeline] stamps `FolioFoldTrace` with,
 * so `adb logcat -s FolioDualFold FolioFoldTrace` lines up the capability, the session, the first frame on the cover, the hinge and
 * Home's own switch on one time base. It logs whenever the feature or the probe is on, and says so plainly when the phone has no
 * rear area at all.
 */
internal object DualFoldLog {
    const val TAG = "FolioDualFold"
    /** The last capability read, for the status line in Settings. */
    val status = mutableStateOf(RearAreaStatus.UNKNOWN)
    fun event(name: String, detail: String = "") {
        val now = SystemClock.uptimeMillis()
        runCatching { Log.i(TAG, "t=$now $name${if (detail.isEmpty()) "" else " $detail"}") }
        // The steps of a fold also go into its line in a bug report, without the detail.
        FoldLog.dualEvent(name, now)
    }
}

/**
 * Who has the rear screen. Android gives one presentation session at a time, and StandBy's ambient glow asks for the same area, so
 * both ask here first. StandBy outranks the fold: it stays up for hours and the fold's preview lasts a second, so a fold never
 * takes the screen from StandBy, and StandBy asking ends the fold's session.
 */
internal object RearPresentation {
    enum class Holder { STANDBY, FOLD }
    private var holder: Holder? = null
    private var revoke: (() -> Unit)? = null
    val current: Holder? get() = holder

    /** True when [who] may present now. [onRevoked] is called if a holder that outranks it takes the screen later. */
    fun claim(who: Holder, onRevoked: () -> Unit = {}): Boolean {
        when (holder) {
            who -> { revoke = onRevoked; return true }
            Holder.STANDBY -> return false
            Holder.FOLD -> { val end = revoke; holder = null; revoke = null; end?.invoke() }
            null -> Unit
        }
        holder = who; revoke = onRevoked
        return true
    }

    fun release(who: Holder) { if (holder == who) { holder = null; revoke = null } }
}

/**
 * The strength Home starts from on the cover after a fold, or null to start as it always has. Only a preview that was really on
 * the cover during this fold counts: its window became visible and at least one frame of it was drawn since the fold began.
 * Android may end the session a moment before it tells Home about the new screen ([msSinceEnded], null while it is still up); that
 * still counts while the gap is short enough that the cover's last frame is what the eye just saw.
 */
internal fun dualFoldSeed(becameVisible: Boolean, drewThisFold: Boolean, lastDrawnM: Float, msSinceEnded: Long?): Float? =
    if (becameVisible && drewThisFold && lastDrawnM >= 0f && (msSinceEnded == null || msSinceEnded in 0..SEED_AFTER_END_MS)) lastDrawnM.coerceIn(0f, 1f) else null

/**
 * The share of its light the cover keeps when the Duet shader is driven at [strength] (Intensity already applied): 1 is untouched,
 * 0 is black. It is the shader's own shade arithmetic for the cover (DuetShader.kt: Duo Clip's shade with its lift, or the older
 * looks' darkening toward the free edge), averaged across the screen. The reflection Duo Clip adds part way is left out.
 */
internal fun coverLightAt(strength: Float, style: DuetStyle): Float {
    var kept = 0f
    if (style.clip) {
        val fold = DuetClip.progress(strength)
        for (i in 0 until LIGHT_SAMPLES) {
            val edge = (i + .5f) / LIGHT_SAMPLES
            kept += 1f - DuetClip.lifted(minOf(1f, DuetClip.shade(fold, edge) * style.darkening), edge)
        }
    } else {
        val m = strength.coerceIn(0f, 1f)
        val eased = m * m * (3f - 2f * m) * maxOf(1f, strength)
        for (i in 0 until LIGHT_SAMPLES) {
            val away = (((i + .5f) / LIGHT_SAMPLES - .2f) / .8f).coerceIn(0f, 1f)
            kept += 1f - minOf(1f, 2f * eased * style.darkening * Math.pow(away.toDouble(), 1.35).toFloat())
        }
    }
    return kept / LIGHT_SAMPLES
}
private const val LIGHT_SAMPLES = 32
/** The preview is never driven harder than the cover's own start after a fold. */
internal const val PREVIEW_MAX_STRENGTH = 1f
/** A style that darkens the cover by less than this at full strength (Darkening turned right down) has no light to steer by. */
private const val FLAT_STYLE_SPAN = .05f

/**
 * The strength at which the cover shows [light] of its light under [style]: [coverLightAt] turned round, found by halving (the light
 * only falls as the strength grows). Darker than the style can go gives its full strength. A style that hardly darkens at all is
 * driven straight from the light instead, so its blur still clears evenly.
 */
internal fun coverStrengthForLight(light: Float, style: DuetStyle): Float {
    val darkest = coverLightAt(PREVIEW_MAX_STRENGTH, style)
    if (1f - darkest < FLAT_STYLE_SPAN) return PREVIEW_MAX_STRENGTH * (1f - light.coerceIn(0f, 1f))
    if (light >= 1f) return 0f
    if (light <= darkest) return PREVIEW_MAX_STRENGTH
    var low = 0f; var high = PREVIEW_MAX_STRENGTH
    repeat(20) { val mid = (low + high) / 2f; if (coverLightAt(mid, style) > light) low = mid else high = mid }
    return (low + high) / 2f
}

/** The strength to hand the preview (before Intensity, as Home's own is) so the cover shows [light] of its light. */
internal fun coverPreviewStrength(light: Float, style: DuetStyle, intensity: Float): Float =
    (coverStrengthForLight(light, style) / intensity.coerceAtLeast(.05f)).coerceIn(0f, PREVIEW_MAX_STRENGTH)

/** What the cover-first fold does on one frame. */
internal enum class TransferStep { NONE, REQUEST, END }

/**
 * Cover first, decided once a frame. Home is asked onto the cover while the open screen is folding, once per fold ([spent]: a request
 * that was refused or ended by itself is not repeated in the same fold), and only once the open screen has dimmed to black
 * ([ready]): Android turns that screen off the moment Home moves, so asking sooner cuts its fold off. A fold that ends on the open
 * screen with Home still on its way gives it back. Once Home is on the cover ([expanded] false) nothing here ends it: the hinge
 * does, or [FoldTimeline] when the fold is given up.
 */
internal fun transferStep(closing: Boolean, ready: Boolean, expanded: Boolean, active: Boolean, spent: Boolean): TransferStep = when {
    expanded && closing && ready && !active && !spent -> TransferStep.REQUEST
    expanded && !closing && active -> TransferStep.END
    else -> TransferStep.NONE
}

/** How long after Android ends the cover's session Home may still carry on from it. */
internal const val SEED_AFTER_END_MS = 800L

/** How many of Home's own frames on the cover the preview stays up for, so the cover is never bare between the two. */
private const val HANDOFF_FRAMES = 2

/**
 * The cover's window during a fold. Made only while the option or the probe is on. All calls are on the main thread.
 */
internal class DualFoldPresenter(private val activity: Activity) {
    /** The cover's effect strength, written by the fold's frame loop from [FoldTimeline.coverPreviewLight] ([coverPreviewStrength]). */
    var coverM by mutableFloatStateOf(0f)
    /** What the cover draws, set by [FoldTransitionHost]. */
    var content: @Composable () -> Unit = {}
    var parentComposition: CompositionContext? = null

    private val controller = runCatching { WindowAreaController.getOrCreate() }.onFailure { DualFoldLog.event("no controller", it.toString()) }.getOrNull()
    private var rear: WindowAreaInfo? = null
    private var lastSeen = ""
    private var session: WindowAreaSessionPresenter? = null
    private var owner: OverlayOwner? = null
    private var requestedAt = -1L
    private var generation = 0
    private var containerVisible = false
    // What this fold's preview got as far as: kept after the session ends, until Home asks for its seed or the next fold begins.
    private var becameVisible = false
    private var endedAt = -1L
    /** A session that ended by itself is not asked for again in the same fold. */
    private var spent = false
    private var drewThisFold = false
    private var lastDrawnM = -1f
    private var framesOnCover = 0
    private var hadFocus = true
    private var refused = false

    val active get() = requestedAt >= 0

    // Cover first: Android moves Home itself to the cover. One session a fold, ended by the hinge closing or by [endTransfer].
    private var transfer: WindowAreaSession? = null
    private var transferAt = -1L
    private var transferGeneration = 0
    private var transferSpent = false
    /** True from the request until the session ends: Home is on its way to the cover, or there. */
    val transferActive get() = transferAt >= 0
    /** This fold's request was refused, ended by itself or was given back, and will not be made again in this fold. */
    val transferRefused get() = transferSpent && !transferActive
    /** Whether this phone will move Home to the cover now, or already has. */
    val canTransfer get() = transferActive ||
        rear?.getCapability(WindowAreaCapability.Operation.OPERATION_TRANSFER_ACTIVITY_TO_AREA)?.status == WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE

    /** Called once a frame by the fold's loop, and each time it wakes while idle. [closing]: the open screen is folding and a fold may play. */
    fun tickTransfer(closing: Boolean, ready: Boolean, expanded: Boolean, hinge: Float?) {
        if (expanded && !closing && !transferActive) transferSpent = false
        when (transferStep(closing, ready, expanded, transferActive, transferSpent)) {
            TransferStep.REQUEST -> requestTransfer(hinge)
            TransferStep.END -> endTransfer("the fold ended on the open screen")
            TransferStep.NONE -> Unit
        }
    }

    private fun requestTransfer(hinge: Float?) {
        val c = controller ?: return
        val info = rear ?: return
        if (active) release("home is moving to the cover")
        if (!RearPresentation.claim(RearPresentation.Holder.FOLD) { endTransfer("standby took the rear screen") }) {
            transferSpent = true; DualFoldLog.event("transfer not requested", "StandBy has the rear screen"); return
        }
        transferAt = SystemClock.uptimeMillis()
        val mine = ++transferGeneration
        // The bridge stays up on the cover until the phone is shut, as it does in an ordinary fold, so One UI still sees an app carrying on.
        FoldBridgeActivity.coverFirst = true
        DualFoldLog.event("transfer request", "hinge=$hinge focused=${activity.hasWindowFocus()} homeState=${(activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState}")
        runCatching {
            c.transferActivityToWindowArea(info.token, activity, androidx.core.content.ContextCompat.getMainExecutor(activity),
                object : WindowAreaSessionCallback {
                    override fun onSessionStarted(session: WindowAreaSession) {
                        if (mine != transferGeneration) { DualFoldLog.event("transfer started late", "closed, the fold had ended"); runCatching { session.close() }; return }
                        transfer = session
                        DualFoldLog.event("transfer started", "after=${SystemClock.uptimeMillis() - transferAt}ms focused=${activity.hasWindowFocus()}")
                    }
                    override fun onSessionEnded(t: Throwable?) {
                        DualFoldLog.event(if (t == null) "transfer ended" else "transfer error", "${t ?: ""} mine=${mine == transferGeneration}")
                        if (mine == transferGeneration) { transferSpent = true; transferCleared() }
                    }
                })
        }.onFailure { DualFoldLog.event("transfer error", "request threw $it"); transferSpent = true; transferCleared() }
    }

    /** Gives Home back to the open screen, if it was asked across and the phone has not closed. */
    fun endTransfer(reason: String) {
        if (!transferActive) return
        DualFoldLog.event("transfer end", "$reason session=${transfer != null}")
        val s = transfer
        transferGeneration++
        transferSpent = true
        transferCleared()
        runCatching { s?.close() }
    }

    private fun transferCleared() {
        transfer = null; transferAt = -1L
        FoldBridgeActivity.coverFirst = false
        RearPresentation.release(RearPresentation.Holder.FOLD)
    }

    /** Follows what the phone says about its window areas, and logs every change. Runs while Home is started. */
    suspend fun watch() {
        val c = controller ?: run { DualFoldLog.status.value = RearAreaStatus.UNKNOWN; return }
        DualFoldLog.event("watch", "sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL} extensions=${runCatching { androidx.window.WindowSdkExtensions.getInstance().extensionVersion }.getOrDefault(-1)}")
        try {
            c.windowAreaInfos.collect { infos ->
                val info = infos.firstOrNull { it.type == WindowAreaInfo.Type.TYPE_REAR_FACING }
                rear = info
                val present = info?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)?.status?.toString()
                val transfer = info?.getCapability(WindowAreaCapability.Operation.OPERATION_TRANSFER_ACTIVITY_TO_AREA)?.status?.toString()
                val seen = "areas=${infos.size} rear=${info != null} present=$present transfer=$transfer"
                if (seen != lastSeen) { lastSeen = seen; DualFoldLog.event("capability", seen) }
                DualFoldLog.status.value = RearAreaStatus.of(info != null, present)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) { DualFoldLog.event("capability error", t.toString()) }
    }

    /**
     * Called once a frame by the fold's loop (and each time it wakes while idle). [wanted]: the cover should be lit now. [onCover]: Home
     * itself is on the cover, so the preview has done its job.
     */
    fun tick(wanted: Boolean, onCover: Boolean, hinge: Float?, idle: Boolean = false) {
        if (active) {
            val focus = activity.hasWindowFocus()
            if (focus != hadFocus) { hadFocus = focus; DualFoldLog.event("home window focus", "focused=$focus sessionStarted=${session != null} (Folio's own fold bridge takes focus when Stay awake is on; a loss with that off, before the session starts, suggests a system dialog)") }
        }
        when {
            onCover -> if (active && (idle || ++framesOnCover >= HANDOFF_FRAMES)) release("home took over on the cover")
            wanted && !active -> if (!spent) request(hinge)
            !wanted && active -> release("fold ended on the open screen")
        }
        if (!wanted) { refused = false; spent = false }
    }

    private fun request(hinge: Float?) {
        val c = controller ?: return
        val info = rear
        val status = info?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)?.status
        if (info == null || status != WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE) {
            // Logged once per fold, not once per frame, and asked again quietly in case the area becomes available: until then the fold plays as before.
            if (!refused) { refused = true; DualFoldLog.event("session not requested", "rear=${info != null} status=$status hinge=$hinge") }
            return
        }
        if (!RearPresentation.claim(RearPresentation.Holder.FOLD) { release("standby took the rear screen") }) {
            if (!refused) { refused = true; DualFoldLog.event("session not requested", "StandBy has the rear screen") }
            return
        }
        requestedAt = SystemClock.uptimeMillis()
        val mine = ++generation
        containerVisible = false; becameVisible = false; endedAt = -1L; drewThisFold = false; lastDrawnM = -1f; framesOnCover = 0; hadFocus = activity.hasWindowFocus()
        // The fold bridge (FoldBridgeActivity) may already be over Home when this is asked, which the phone may or may not accept: the state says which.
        DualFoldLog.event("session request", "hinge=$hinge focused=$hadFocus homeState=${(activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState}")
        runCatching {
            c.presentContentOnWindowArea(info.token, activity, androidx.core.content.ContextCompat.getMainExecutor(activity),
                object : WindowAreaPresentationSessionCallback {
                    override fun onSessionStarted(session: WindowAreaSessionPresenter) {
                        if (mine != generation) { DualFoldLog.event("session started late", "closed, the fold had ended"); runCatching { session.close() }; return }
                        DualFoldLog.event("session started", "after=${SystemClock.uptimeMillis() - requestedAt}ms focused=${activity.hasWindowFocus()}")
                        this@DualFoldPresenter.session = session
                        attach(session)
                    }
                    override fun onSessionEnded(t: Throwable?) {
                        DualFoldLog.event(if (t == null) "session ended" else "session error", "${t ?: ""} visible=$containerVisible drew=$drewThisFold lastM=$lastDrawnM")
                        // Ended by Android (the fold went too far, a refusal, another app): remembered, so Home can still carry on from the last frame.
                        if (mine == generation) { endedAt = SystemClock.uptimeMillis(); spent = true; cleared() }
                    }
                    override fun onContainerVisibilityChanged(isVisible: Boolean) {
                        if (mine != generation) return
                        containerVisible = isVisible
                        if (isVisible) becameVisible = true
                        DualFoldLog.event("container visible", "$isVisible after=${SystemClock.uptimeMillis() - requestedAt}ms")
                    }
                })
        }.onFailure { DualFoldLog.event("session error", "request threw $it"); spent = true; cleared() }
    }

    // A window on the rear display has no activity behind it, so it brings its own lifecycle, as StandBy's glow does. The parent
    // composition hands it Home's own settings (palette, wallpaper tone) while the view keeps the cover's size, density and display.
    private fun attach(session: WindowAreaSessionPresenter) {
        val o = OverlayOwner().also { it.start(); owner = it }
        runCatching {
            FoldLog.timed("preview content") {
                session.setContentView(ComposeView(session.context).apply {
                    setViewTreeLifecycleOwner(o)
                    setViewTreeSavedStateRegistryOwner(o)
                    parentComposition?.let { setParentCompositionContext(it) }
                    setContent { this@DualFoldPresenter.content() }
                })
            }
        }.onFailure { DualFoldLog.event("session error", "content failed $it"); release("content failed") }
    }

    /** The preview's draw pass reports each frame it really drew, and at what strength. */
    fun drew(m: Float) {
        if (!drewThisFold) { drewThisFold = true; DualFoldLog.event("first draw", "after=${SystemClock.uptimeMillis() - requestedAt}ms m=$m visible=$containerVisible") }
        lastDrawnM = m
    }

    /** At the moment Home moves to the cover: the strength to carry on from, or null for Folio's usual start. */
    fun takeSeed(): Float? {
        val sinceEnded = if (session != null) null else if (endedAt >= 0) SystemClock.uptimeMillis() - endedAt else Long.MAX_VALUE
        val seed = dualFoldSeed(becameVisible, drewThisFold, lastDrawnM, sinceEnded)
        if (active || drewThisFold) DualFoldLog.event("handoff", "seed=$seed sessionUp=${session != null} msSinceEnded=${sinceEnded.takeIf { it != Long.MAX_VALUE }} becameVisible=$becameVisible drew=$drewThisFold lastM=$lastDrawnM")
        // One fold's evidence seeds one handoff.
        drewThisFold = false; becameVisible = false; endedAt = -1L
        return seed
    }

    fun release(reason: String) {
        if (!active) return
        DualFoldLog.event("release", "$reason session=${session != null} visible=$containerVisible drew=$drewThisFold")
        val s = session
        generation++
        cleared()
        runCatching { s?.close() }
    }

    private fun cleared() {
        session = null; requestedAt = -1L; containerVisible = false; framesOnCover = 0
        owner?.stop(); owner = null
        RearPresentation.release(RearPresentation.Holder.FOLD)
    }
}

/**
 * What the cover shows while the open screen folds: the last real picture of the cover's Home (taken as it was left, never saved)
 * under the same Duet shader Home uses on the cover, with the cover's own size, rotation and corners. Nothing here can be touched
 * and nothing here runs: no launcher, no widget host and no clock of its own.
 */
@Composable
internal fun DualFoldCover(presenter: DualFoldPresenter, still: () -> ImageBitmap?, wallpaper: () -> ImageBitmap?, style: () -> DuetStyle,
    intensity: () -> Float, probe: () -> Boolean) {
    val view = LocalView.current
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) DuetShader() else null }
    Box(Modifier.fillMaxSize().background(Color.Black)
        .graphicsLayer {
            val m = presenter.coverM
            val rotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
            renderEffect = if (shader != null && m > 0f && Build.VERSION.SDK_INT >= 33) shader.effect(size.width, size.height, (m * intensity()).coerceIn(0f, 1.5f),
                cover = true, geometry = foldGeometry(rotation, null, size.width, size.height), style = style(), cornerPx = screenCornerPx(view)) else null
        }
        .drawWithContent {
            val m = presenter.coverM
            drawContent()
            // Below Android 13 there is no shader, so the cover only darkens, as Home's cover does.
            if (shader == null && m > 0f) drawRect(Color.Black.copy(alpha = (.5f * m * style().darkening).coerceIn(0f, 1f)))
            presenter.drew(m)
        }) {
        // The cover's real wallpaper is dimmed by the system in Dark mode; the copy is dimmed the same, so Home does not come up darker than its preview.
        val dim = wallpaperSystemDim(view.context)
        wallpaper()?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            colorFilter = if (dim > 0f) androidx.compose.ui.graphics.ColorFilter.tint(Color.Black.copy(alpha = dim), androidx.compose.ui.graphics.BlendMode.SrcAtop) else null) }
        still()?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
    if (probe()) DualFoldProbe(presenter)
}

/**
 * The probe's test pattern: a frame count, the uptime and the strength, and a thin bar that moves one step a frame, so a side-on
 * recording shows whether the cover is lit and still drawing while the hinge moves. It counts the cover's own frames, which is the
 * thing being measured; the fold's animation never reads it. A slow, steady bar: nothing flashes.
 */
@Composable
private fun DualFoldProbe(presenter: DualFoldPresenter) {
    var frames by remember { mutableIntStateOf(0) }
    var uptime by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frames++; uptime = SystemClock.uptimeMillis() } }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE } }
    Canvas(Modifier.fillMaxSize()) {
        paint.textSize = size.width * .06f
        val y = size.height * .5f
        drawRect(Color.Black.copy(alpha = .55f), topLeft = androidx.compose.ui.geometry.Offset(0f, y - paint.textSize * 1.6f),
            size = androidx.compose.ui.geometry.Size(size.width, paint.textSize * 4.6f))
        drawContext.canvas.nativeCanvas.drawText("frame $frames", size.width * .08f, y, paint)
        drawContext.canvas.nativeCanvas.drawText("t=$uptime", size.width * .08f, y + paint.textSize * 1.3f, paint)
        drawContext.canvas.nativeCanvas.drawText("m=${"%.3f".format(presenter.coverM)}", size.width * .08f, y + paint.textSize * 2.6f, paint)
        val bar = size.width * .12f
        drawRect(Color.White.copy(alpha = .8f), topLeft = androidx.compose.ui.geometry.Offset((frames * 6f) % (size.width - bar), y - paint.textSize * 1.5f),
            size = androidx.compose.ui.geometry.Size(bar, paint.textSize * .18f))
    }
}

/** The card on the Duet page: the switch (off until asked), what the phone says it can do, and the test pattern. */
@Composable
internal fun DualFoldCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val options by rememberDualFoldOptions(context)
    val prefs = remember { FoldMotionOptions.prefs(context) }
    val status by DualFoldLog.status
    SettingsCard(stringResource(R.string.duet_dual_title)) {
        SettingsSwitch(stringResource(R.string.duet_dual_switch), options.on, { DualFoldOptions.write(prefs, options.copy(on = it)) }, "duet-dual-switch")
        CardNote(stringResource(R.string.duet_dual_note))
        if (options.on) {
            SettingsSwitch(stringResource(R.string.duet_dual_cover_first), options.coverFirst, { DualFoldOptions.write(prefs, options.copy(coverFirst = it)) }, "duet-dual-cover-first")
            CardNote(stringResource(R.string.duet_dual_cover_first_note))
        }
        if (options.on || options.probe) CardNote(stringResource(R.string.duet_dual_status, stringResource(status.label)))
        SettingsSwitch(stringResource(R.string.duet_dual_probe), options.probe, { DualFoldOptions.write(prefs, options.copy(probe = it)) }, "duet-dual-probe")
        CardNote(stringResource(R.string.duet_dual_probe_note))
    }
}
