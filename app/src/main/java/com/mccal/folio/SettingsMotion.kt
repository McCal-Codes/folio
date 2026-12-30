package com.mccal.folio

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** How far a page slides as it arrives or leaves, beside the fade. */
private val PAGE_SLIDE = 24.dp

/**
 * Which way Settings moves between two pages: 1 going deeper (a page that is not above the one it leaves), -1 going
 * back (the page it returns to is the parent, or any page above it), 0 for the same page.
 */
internal fun settingsPageDirection(from: CustomizationPage, to: CustomizationPage): Int {
    if (from == to) return 0
    var up = from
    while (up != CustomizationPage.OVERVIEW) {
        up = up.parent
        if (up == to) return -1
    }
    return 1
}

/**
 * Settings pages arriving and leaving: a page slides in 24 dp from the edge it opens from with a fade, and Back
 * reverses it, on [FolioMotion.Sheet]. With [slide] false (the three-column layout, where the page sits beside the list
 * it came from) it only fades. Under Reduce Motion the page just swaps, as before. One-shot and started by the person.
 */
@Composable
internal fun SettingsPageTransition(page: CustomizationPage, slide: Boolean, scrollFor: (CustomizationPage) -> ScrollState,
    modifier: Modifier = Modifier, horizontalAlignment: Alignment.Horizontal = Alignment.Start, contentModifier: Modifier = Modifier,
    content: @Composable ColumnScope.(CustomizationPage) -> Unit) {
    val reduce = LocalReduceMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val distance = with(LocalDensity.current) { PAGE_SLIDE.roundToPx() }
    AnimatedContent(page, modifier, transitionSpec = {
        if (reduce) EnterTransition.None togetherWith ExitTransition.None using SizeTransform(clip = false) { _, _ -> snap() }
        else {
            val toward = settingsPageDirection(initialState, targetState) * (if (rtl) -1 else 1)
            val fadeIn = fadeIn(FolioMotion.spring<Float>(FolioMotion.Sheet))
            val fadeOut = fadeOut(FolioMotion.spring<Float>(FolioMotion.Sheet))
            val enter = if (slide) fadeIn + slideInHorizontally(FolioMotion.spring<IntOffset>(FolioMotion.Sheet)) { toward * distance } else fadeIn
            val exit = if (slide) fadeOut + slideOutHorizontally(FolioMotion.spring<IntOffset>(FolioMotion.Sheet)) { -toward * distance } else fadeOut
            enter togetherWith exit using SizeTransform(clip = false) { _, _ -> snap() }
        }
    }, label = "settings page") { shown ->
        // Each page scrolls inside its own child, so the page fading out keeps its offset while the new one opens at its own.
        val scroll = remember { scrollFor(shown) }
        Column(Modifier.fillMaxSize().edgeFade(scroll).verticalScroll(scroll).padding(bottom = FolioSpace.XL.dp), horizontalAlignment = horizontalAlignment) {
            Column(contentModifier, verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) { content(shown) }
        }
    }
}

/**
 * A row, or a note, that a switch above it reveals. It grows open and fades in on [FolioMotion.Appear] and shrinks
 * closed and fades out, instead of popping in and shoving the list; under Reduce Motion it just appears. Wrap each child
 * of a card on its own, so the card still draws its dividers between them; a footnote passes [note].
 */
@Composable
internal fun SettingsReveal(visible: Boolean, note: Boolean = false, content: @Composable () -> Unit) {
    val reduce = LocalReduceMotion.current
    AnimatedVisibility(visible, if (note) Modifier.layoutId(NOTE) else Modifier,
        enter = if (reduce) EnterTransition.None
            else expandVertically(FolioMotion.spring<IntSize>(FolioMotion.Appear)) + fadeIn(FolioMotion.spring<Float>(FolioMotion.Appear)),
        exit = if (reduce) ExitTransition.None
            else shrinkVertically(FolioMotion.spring<IntSize>(FolioMotion.Appear)) + fadeOut(FolioMotion.spring<Float>(FolioMotion.Appear)),
        label = "settings reveal") { content() }
}

/**
 * One part of a page shown two ways, such as a tweak before and after Get, or a message's Reply button and the field it opens: the new
 * one fades in on [FolioMotion.Appear] as the old one fades out on [FolioMotion.Firm], and the room between them grows or shrinks on
 * [FolioMotion.Sheet], so what is below glides instead of jumping. Under Reduce Motion it swaps at once, as before.
 */
@Composable
internal fun <T> ContentSwap(state: T, label: String, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val reduce = LocalReduceMotion.current
    val outer = LocalSwapTop.current
    var top by remember { mutableIntStateOf(0) }
    val below = remember(outer) { { outer() + top } }
    CompositionLocalProvider(LocalSwapTop provides below) {
        AnimatedContent(state, modifier.onPlaced { top = it.positionInParent().y.roundToInt() }, transitionSpec = {
            if (reduce) EnterTransition.None togetherWith ExitTransition.None using SizeTransform { _, _ -> snap() }
            else fadeIn(FolioMotion.spring<Float>(FolioMotion.Appear)) togetherWith fadeOut(FolioMotion.spring<Float>(FolioMotion.Firm)) using
                SizeTransform { _, _ -> FolioMotion.spring<IntSize>(FolioMotion.Sheet) }
        }, contentAlignment = Alignment.TopStart, label = label) { shown ->
            // The side fading out is only a picture of what was: it can't be tapped a second time, and TalkBack reads only the new side.
            val leaving = transition.targetState == androidx.compose.animation.EnterExitState.PostExit
            androidx.compose.foundation.layout.Box(if (leaving) Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } }
            } else Modifier) { content(shown) }
        }
    }
}

/** How far down the page a [ContentSwap] sits, for [KeptInView] inside one, which measures from its own parent. */
internal val LocalSwapTop = compositionLocalOf<() -> Int> { { 0 } }

/** How much a tweak's own settings show while it is off ([tweakDependentAlpha]): eased there on [FolioMotion.Firm] instead of in one frame. */
@Composable
internal fun rememberTweakDim(on: Boolean): State<Float> =
    animateFloatAsState(tweakDependentAlpha(on), if (LocalReduceMotion.current) snap() else FolioMotion.spring(FolioMotion.Firm), label = "tweak dim") // english-only

