package com.mccal.folio

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** iPhone-style "jiggle mode" for editing Home: icons wiggle, show a remove button, and move with one drag. */
@Stable
internal class HomeEditMode {
    var active by mutableStateOf(false)
        private set
    /** Removes an item from Home (it stays in the App Library); set by LauncherScreen. */
    var onRemove: (DropTarget) -> Unit = {}
    /** Home cell that was long-pressed to start editing, for "Edit" and "+". */
    var lastEmptyIndex: Int? = null
    /**
     * How far the unfolded bar is really lifted: [JIGGLE_BAR_LIFT] where the window has that much empty strip above the page, less where it
     * has not (a short, wide window), so the pills are never pushed off the top edge. Home gives way for whatever the lift falls short by.
     */
    var barLift by mutableStateOf(JIGGLE_BAR_LIFT)
    /**
     * How much taller the bar is than one row of pills: nothing where they all fit, one more row where a narrow window (a flip's cover
     * screen) wraps Done under the rest. Measured, so Home gives way for exactly what the bar takes.
     */
    var barExtra by mutableStateOf(0.dp)
    /**
     * Set by LauncherScreen: runs a change of [active] around the page bookkeeping it needs. Editing shows the pages the person hid
     * ([FocusPages.revealHidden]) and ending it hides them again, so the pages Home draws change with it and the screen has to keep the
     * page Home was on.
     */
    var around: ((change: () -> Unit) -> Unit)? = null
    fun start() { if (!active) change(true) }
    fun stop() { if (active) { barExtra = 0.dp; change(false) } else barExtra = 0.dp }
    private fun change(on: Boolean) {
        val apply = { active = on; FocusPages.revealHidden = on }
        around?.invoke(apply) ?: apply()
    }
}

/**
 * Whether the edit bar shows, and Home makes room under it, given whether it did ([shown]): edit mode's state, except that it waits
 * while something is carried. Sliding the grid under a finger would change where it drops, so a carry that starts edit mode from
 * normal Home gets neither until the drop; the bar alone would draw over the page's top row (a widget, on the Fold's cover).
 */
internal fun editBarShown(shown: Boolean, editing: Boolean, carrying: Boolean): Boolean = if (carrying) shown else editing

internal val LocalHomeEdit = staticCompositionLocalOf { HomeEditMode() }

/** Shared wiggle phase (0..1) while jiggling, null otherwise. Read only in the draw phase. */
internal val LocalJiggle = compositionLocalOf<State<Float>?> { null }

/** One full wiggle, in milliseconds. */
internal const val JIGGLE_PERIOD_MS = 280

/**
 * Whether the edit wiggle should move this frame: only while editing, with motion allowed, and with Home on screen. Under a
 * full-screen page (Settings, the Market) nobody sees it, and a wiggle that kept going there drew about 64 frames a second
 * for nothing and kept the screen from ever going idle.
 */
internal fun homeEditAnimates(editing: Boolean, reduceMotion: Boolean, homeHidden: Boolean): Boolean =
    editing && !reduceMotion && !homeHidden

/** Home is out of sight: a full-screen page covers it, and is not fading away for a Home layout slider ([SettingsPeek]). */
internal fun homeHiddenByPage(pageCovers: Boolean, peeking: Boolean): Boolean = pageCovers && !peeking

/** Where the wiggle is after [elapsedNanos] more of it, starting from [phase] (0..1); [scale] is Android's animation speed. */
internal fun advanceJigglePhase(phase: Float, elapsedNanos: Long, scale: Float = 1f): Float {
    if (scale <= 0f || elapsedNanos <= 0L) return phase
    val next = phase + elapsedNanos / (JIGGLE_PERIOD_MS * 1_000_000f * scale)
    return next - kotlin.math.floor(next)
}

/**
 * Provides the shared wiggle phase while [edit] is active. [homeHidden] pauses it where it is, so the icons hold their pose
 * and carry on from it when Home shows again: no jump, and no one's phase starts over.
 */
@Composable
internal fun ProvideJiggle(edit: HomeEditMode, homeHidden: () -> Boolean = { false }, content: @Composable () -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val phase = remember { mutableFloatStateOf(0f) }
    val running = homeEditAnimates(edit.active, reduceMotion, homeHidden())
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val scale = coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f) return@LaunchedEffect // Android's animations are off: the icons hold still, as an infinite transition does
        // The infinite-animation frame call, as an infinite transition uses: UI tests and idling checks know it never ends.
        var last = androidx.compose.animation.core.withInfiniteAnimationFrameNanos { it }
        while (true) androidx.compose.animation.core.withInfiniteAnimationFrameNanos { now ->
            phase.floatValue = advanceJigglePhase(phase.floatValue, now - last, scale)
            last = now
        }
    }
    val clock = if (edit.active && !reduceMotion) phase else null
    // When this edit session began, so a page swiped to later shows its badges at once instead of fading them in again.
    val since = remember(edit.active) { android.os.SystemClock.uptimeMillis() }
    CompositionLocalProvider(LocalHomeEdit provides edit, LocalJiggle provides clock, LocalEditMarksSince provides since, content = content)
}

/** When Home's edit session began (uptime ms), for [editMarkIn]; null outside Home, where every mark fades in as it appears. */
internal val LocalEditMarksSince = compositionLocalOf<Long?> { null }

/** Wiggle this element while jiggling; [key] staggers the phase so neighbors don't move in sync. */
@Composable
internal fun Modifier.jiggle(key: Any, amount: Float = 1f): Modifier {
    val clock = LocalJiggle.current ?: return this
    val hash = key.hashCode()
    val seed = (hash and 0xFF) / 255f
    val direction = if (hash and 0x100 == 0) 1f else -1f
    return graphicsLayer {
        val angle = 2f * PI.toFloat() * (clock.value + seed)
        rotationZ = sin(angle) * 1.5f * amount * direction
        translationY = cos(angle) * .5f * density * amount
    }
}

/**
 * The gray "–" centered on an item's top-start corner while jiggling, or [inset] in from it (as iPhone keeps it inside the dock; a
 * negative inset pushes it out). Its touch target ([removeSpan]) holds the badge and reaches out past the item's corner only into [room], the free
 * space beside the item (width) and above it (height) that no neighbor takes: up to 48 dp (the accessibility size) where there is room,
 * never past it. Where the room leaves it short of 24 dp (WCAG 2.5.8) the rest comes inward over the badge's own corner, never to the
 * item's middle. Beta 9: a 44 dp target centered on the badge reached to a folder's middle, and a fixed 48 dp one reached over the app
 * above in a packed side dock; either way a tap took the wrong thing off. Laid out over the item, so the target knows the item's size.
 * The badge stays centered on the corner as it was before beta 9: drawn 11 dp further in, it sat over a small dock icon's middle, so a
 * tap there removed the app, and the target reached up past the badge into the row gap, under the label of the row above.
 */
@Composable
internal fun BoxScope.JiggleRemoveButton(label: String, room: androidx.compose.ui.unit.DpSize, inset: Dp = 0.dp, insetX: Dp = inset,
    onRemove: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    androidx.compose.ui.layout.Layout(content = {
        Box(Modifier.clickable(role = Role.Button, onClickLabel = label, interactionSource = null, indication = null) {
            haptic.perform(FolioHaptic.Refuse); onRemove()
        }.semantics { contentDescription = label })
        Box(Modifier.testTag(REMOVE_BADGE_TAG).editMarkIn().shadow(2.dp, CircleShape).background(Color(0xFFD1D1D6), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Remove, null, tint = FolioColors.SecondaryBackground, modifier = Modifier.size(15.dp))
        }
    }, modifier = Modifier.matchParentSize()) { measurables, constraints ->
        val x = removeSpan(insetX, room.width, constraints.maxWidth.toDp())
        val y = removeSpan(inset, room.height, constraints.maxHeight.toDp())
        val target = measurables[0].measure(androidx.compose.ui.unit.Constraints.fixed(x.size.roundToPx(), y.size.roundToPx()))
        val badgePx = REMOVE_BADGE_DP.dp.roundToPx()
        val badge = measurables[1].measure(androidx.compose.ui.unit.Constraints.fixed(badgePx, badgePx))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Relative, so in a right-to-left layout the badge and its target are in the top-right corner, reaching out to the right.
            target.placeRelative(x.start.roundToPx(), y.start.roundToPx())
            badge.placeRelative((insetX - REMOVE_BADGE_DP.dp / 2).roundToPx(), (inset - REMOVE_BADGE_DP.dp / 2).roundToPx())
        }
    }
}

/**
 * An edit-mode mark (a remove badge, a free place, a resize handle) fading in as editing starts, instead of being drawn in full in
 * one frame. Only a fade: the jiggle is the one thing that moves then. With Reduce Motion it is there at once, and so is one that appears
 * later in the same edit session.
 */
@Composable
internal fun Modifier.editMarkIn(): Modifier {
    val reduce = LocalReduceMotion.current
    // Only as editing starts: a mark that appears later in the same session (another page, an app dropped in) is there at once.
    val since = LocalEditMarksSince.current
    val late = since != null && android.os.SystemClock.uptimeMillis() - since > FolioMotion.fadeMs(FolioMotion.FADE_IN_MS)
    val shown = remember { androidx.compose.animation.core.Animatable(if (reduce || late) 1f else 0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, FolioMotion.fade(reduce)) }
    return graphicsLayer { alpha = shown.value }
}

/** The remove badge's size in dp; it is centered on the item's top-left corner (or its inset), [JiggleRemoveButton]'s target reaching out from there. */
internal const val REMOVE_BADGE_DP = 22

/** The drawn badge's test tag, so a test can find where it really sits. */
internal const val REMOVE_BADGE_TAG = "remove-badge"

/** The smallest the remove target gets, badge included, where neighbors leave little room: WCAG 2.5.8's 24 dp. */
internal const val REMOVE_TARGET_MIN_DP = 24

/** Where the remove target runs along one axis, from the item's start or top edge (negative is outside the item), and how far. */
internal data class RemoveSpan(val start: Dp, val size: Dp) { val end: Dp get() = start + size }

/**
 * The remove target along one axis, for a badge centered [inset] from the item's edge, [room] free beyond that edge and an item [item]
 * long: the whole badge, and out from it up to 48 dp in all, never past the room; short of 24 dp, the rest comes inward over the badge's
 * inner side, never past the item's middle (Home's items are at least 48 dp, so that always reaches 24 dp).
 */
internal fun removeSpan(inset: Dp, room: Dp, item: Dp): RemoveSpan {
    val badgeStart = inset - REMOVE_BADGE_DP.dp / 2
    val badgeEnd = inset + REMOVE_BADGE_DP.dp / 2
    val start = minOf(badgeStart, maxOf(badgeEnd - FolioTouch.MIN.dp, 0.dp - room.coerceAtLeast(0.dp)))
    val end = maxOf(badgeEnd, minOf(start + REMOVE_TARGET_MIN_DP.dp, item / 2))
    return RemoveSpan(start, end - start)
}

/**
 * How far in a dock icon's badge sits (width: from the start edge, height: from the top), given the free [room] in the icon's own place:
 * on the corner, like Home's, wherever that fits. Toward the next app it may stand into the gap between the two icons but never over the
 * other icon (the Side Bar packs them a few dp apart, so there it comes down); toward the dock's edge, which clips, it and its shadow
 * stay inside. Never on both axes so far in that the badge reaches the icon's middle, so a tap there always opens the app.
 */
internal fun dockRemoveInset(room: androidx.compose.ui.unit.DpSize, horizontal: Boolean, iconSize: Float): androidx.compose.ui.unit.DpSize {
    val half = REMOVE_BADGE_DP / 2f
    fun towardApp(free: Float) = (half - 2f * free).coerceAtLeast(0f)
    fun towardEdge(free: Float) = (half + REMOVE_BADGE_SHADOW_DP - free).coerceAtLeast(0f)
    var x = if (horizontal) towardApp(room.width.value) else towardEdge(room.width.value)
    var y = if (horizontal) towardEdge(room.height.value) else towardApp(room.height.value)
    val short = (iconSize / 2f - half - 1f).coerceAtLeast(0f)
    if (x > short && y > short) { if (x <= y) x = short else y = short }
    return androidx.compose.ui.unit.DpSize(x.dp, y.dp)
}

private const val REMOVE_BADGE_SHADOW_DP = 2f

/** A widget's or Today card's badge sits just inside its rounded corner (its middle 5 dp in), clear of the neighbor beside it. */
internal const val WIDGET_REMOVE_INSET_DP = 5

/**
 * What a Home icon's remove target may take outside it: the icon sits centered at the top of its cell, so beside it the half of the
 * cell it leaves, and above it the lower half of the row gap (see [homeRowRoom]).
 */
internal fun homeIconRemoveRoom(cellWidth: Float, iconSize: Float, rowGap: Float) =
    androidx.compose.ui.unit.DpSize(((cellWidth - iconSize) / 2f).coerceAtLeast(0f).dp, homeRowRoom(rowGap).dp)

/**
 * And a Home widget's, from its [frame] on its cells ([cellX], [rowTop]): its own side margin and the room above its row, less whatever
 * a free offset moved it into (it never takes more, since a neighbor may sit right past its margin).
 */
internal fun widgetRemoveRoom(frame: WidgetFrame, cellX: Float, rowTop: Float, rowGap: Float) = androidx.compose.ui.unit.DpSize(
    (WIDGET_SIDE_MARGIN + minOf(0f, frame.x - cellX - WIDGET_SIDE_MARGIN)).coerceAtLeast(0f).dp,
    (homeRowRoom(rowGap) + minOf(0f, frame.y - rowTop)).coerceAtLeast(0f).dp)

/**
 * The room above a Home item: the lower half of the row gap. The row above (an app's label, or a widget's bottom margin) leaves the gap
 * free, but a tap in its upper half reads as on that row: beta 9's recheck at row gap 0, which Duo spacing still opens to about 8 dp
 * on the emulator, removed the icon below with a tap just under the label above. The badge itself is always in the target.
 */
private fun homeRowRoom(rowGap: Float) = minOf(rowGap / 2f, WIDGET_BOTTOM_MARGIN).coerceAtLeast(0f)

/** Glass capsule button for the jiggle-mode bar ("+", "Edit", "Done"). */
@Composable
internal fun JigglePill(label: String, icon: ImageVector? = null, description: String = label, emphasized: Boolean = false,
    modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    // The bar sits on the wallpaper, so it follows Home's ink like the Search pill does: white text on a light surface vanished (27 Oct sweep, F03 follow-up).
    val homeInk = LocalHomeInk.current
    Box(modifier.minimumInteractiveComponentSize().alpha(if (enabled) 1f else .4f), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 34.dp).clip(CircleShape)
            .background(if (emphasized) (if (homeInk.dark) homeInk.primary.copy(alpha = .92f) else Color.White.copy(alpha = .92f))
                else if (homeInk.dark) Color.White.copy(alpha = .45f) else Color.White.copy(alpha = .22f))
            // The rim takes the pill's own white, so the two match (an emphasized pill on dark ink is dark, so no white).
            .liquidGlassRim(LiquidSurface.BUTTONS, LIQUID_CAPSULE, ownWhite = if (emphasized) (if (homeInk.dark) 0f else .92f) else if (homeInk.dark) .45f else .22f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description }
            .padding(horizontal = if (label.isEmpty()) 7.dp else FolioSpace.LARGE.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = if (emphasized) (if (homeInk.dark) Color.White else Color.Black) else homeInk.primary
            icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(20.dp)) }
            if (label.isNotEmpty()) Text(label, color = ink, fontSize = cappedSp(FolioType.SUBHEAD), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** iOS 16+ Home "Search" capsule that sits where the page dots are. */
@Composable
internal fun HomeSearchPill(onClick: () -> Unit) {
    val ink = LocalHomeInk.current
    Row(Modifier.heightIn(min = 30.dp).clip(CircleShape).background(if (ink.dark) Color.White.copy(alpha = .45f) else Color.White.copy(alpha = .2f))
        .liquidGlassRim(LiquidSurface.BUTTONS, LIQUID_CAPSULE, ownWhite = if (ink.dark) .45f else .2f)
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.search), onClick = onClick)
        .padding(horizontal = FolioSpace.COMFY.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = ink.primary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(stringResource(R.string.search), color = ink.primary, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.Medium)
    }
}

/** Extra top inset for the jiggle bar when the Dynamic Island is on, so its pills don't sit under the island. */
internal val JIGGLE_BAR_ISLAND_GAP = 8.dp
/** Where the jiggle bar's bottom edge falls (top inset + 48dp touch height + a little air), for Home's first-row clearance. */
internal val JIGGLE_BAR_ROW = 48.dp
internal val JIGGLE_BAR_BOTTOM = JIGGLE_BAR_ISLAND_GAP + JIGGLE_BAR_ROW + 4.dp
/** The air between the unfolded bar's pills and the first row (a 12 dp gap). */
internal val JIGGLE_BAR_GRID_GAP = 12.dp
/**
 * How far the unfolded bar is lifted into the empty strip at the very top of the window, so Home gives way by almost nothing for it:
 * the 26 dp that put the pills' bottom on the first row, and [JIGGLE_BAR_GRID_GAP] more so they clear it.
 */
internal val JIGGLE_BAR_LIFT = 26.dp + JIGGLE_BAR_GRID_GAP
/**
 * The same for the unfolded window, where the bar sits at the pager's far end with no island gap and only its pills' drawn bottom (the
 * 48 dp touch box is 16 dp taller than the pill) has to clear the first row: 2 dp top + 48 dp box - 8 dp of unused touch height + 2 dp air.
 */
internal val JIGGLE_BAR_BOTTOM_UNFOLDED = 44.dp - 26.dp

/**
 * How wide the unfolded edit bar's pills run from the pager's far end, in dp at the default text size (+, Edit, Undo, Redo, Done): the span
 * the island pill is tested against to see whether it sits over them (see [IslandFootprint]).
 */
internal val JIGGLE_BAR_SPAN = 300.dp
/** The air between the island pill and the bar's pills on either side of it. */
internal val JIGGLE_BAR_ISLAND_SIDE_GAP = 8.dp
/** The least room Done needs at the default text size: its label in a pill, never squeezed to a bare circle. */
internal val JIGGLE_DONE_PILL_MIN = 88.dp

/**
 * Whether Done fits to the right of the island on the unfolded edit bar, from the bar's right end, the island's right edge and the gap
 * beside it. An open card (a ringing call) reaches nearly to the window's edge and left Done a sliver (dev Fold, beta 10 RC), so Done
 * then stands with the other pills on the island's left.
 */
internal fun doneFitsRightOfIsland(barRightPx: Float, islandRightPx: Float, gapPx: Float, donePx: Float): Boolean =
    barRightPx - (islandRightPx + gapPx) >= donePx
/** How far Home's bottom controls drop in edit mode on the unfolded screen, so the last row's labels keep clear of them. */
internal val JIGGLE_BAR_CONTROLS_DROP = 22.dp
/**
 * The same on the folded screen, where a full last row also ended under the page controls (the cover screen, 14 Nov 2026: the library
 * button sat over the last row's labels by about 11 dp). A little less than unfolded, so the controls stay clear of the gesture bar.
 */
internal val JIGGLE_BAR_CONTROLS_DROP_FOLDED = 18.dp
