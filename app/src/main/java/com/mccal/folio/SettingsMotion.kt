package com.mccal.folio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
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
import androidx.compose.runtime.remember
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
