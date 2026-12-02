package com.mccal.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** How far an anchored menu keeps from the window's edges. */
internal const val MENU_EDGE_MARGIN_DP = FolioSpace.SMALL

/** The most of the window's height an anchored menu takes; a longer one scrolls. */
internal const val MENU_MAX_HEIGHT_SHARE = .5f

/**
 * Where an anchored menu's top-left corner goes, in the window's pixels. Pure, so the placement can be tested without a screen.
 *
 * Across: the menu's start edge sits on the control's start edge (its left in a left-to-right layout, its right in a right-to-left one),
 * so the menu does not move when the control's label is longer or shorter. If that would carry it past a window edge it is shifted back
 * just far enough to keep [margin] from that edge (it does not flip to the control's other edge, which would depend on the label).
 *
 * Down: under the control. If the menu does not fit under it, over it. If it fits in neither (a menu taller than [menuRoom] allows, which
 * the caller prevents by capping its height), it is kept inside the window's top and bottom margins.
 */
internal fun menuPlacement(anchor: IntRect, window: IntSize, menu: IntSize, margin: Int, direction: LayoutDirection): IntOffset {
    val start = if (direction == LayoutDirection.Ltr) anchor.left else anchor.right - menu.width
    val x = start.coerceIn(margin, maxOf(margin, window.width - margin - menu.width))
    val fitsBelow = anchor.bottom + menu.height <= window.height - margin
    val fitsAbove = anchor.top - menu.height >= margin
    val y = when {
        fitsBelow -> anchor.bottom
        fitsAbove -> anchor.top - menu.height
        else -> (window.height - margin - menu.height).coerceAtLeast(margin)
    }
    return IntOffset(x, y)
}

/**
 * The tallest an anchored menu may be: the larger of the room under and over its control (inside [margin]), and no more than
 * [maxShare] of the window, so it neither covers half the screen nor leaves the window. A menu taller than this scrolls.
 */
internal fun menuRoom(anchor: IntRect?, window: IntSize, margin: Int, maxShare: Float = MENU_MAX_HEIGHT_SHARE): Int {
    val whole = (window.height - 2 * margin).coerceAtLeast(0)
    val share = (window.height * maxShare).toInt()
    if (anchor == null) return minOf(whole, share)
    val room = maxOf(window.height - margin - anchor.bottom, anchor.top - margin).coerceAtLeast(0)
    return minOf(room, share)
}

private class AnchoredMenuPositioner(private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        menuPlacement(anchorBounds, windowSize, popupContentSize, margin, layoutDirection)
}

/**
 * A pop-up menu hung from a control, placed by [menuPlacement] and capped by [menuRoom], in the same dark iOS surface as [FolioMenuPopup]
 * (use this one where the control's label can change width, as the Discover card's section menu does). Call it inside the control's box;
 * [anchorBounds] is that box's bounds in the window, or null before it is known. It closes on a tap outside it or on Back.
 */
@Composable
internal fun FolioAnchoredMenu(expanded: Boolean, onDismiss: () -> Unit, anchorBounds: IntRect?, tag: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (!expanded) return
    val density = LocalDensity.current
    val margin = with(density) { MENU_EDGE_MARGIN_DP.dp.roundToPx() }
    val window = LocalWindowInfo.current.containerSize
    val room = with(density) { menuRoom(anchorBounds, window, margin).toDp() }
    Popup(popupPositionProvider = remember(margin) { AnchoredMenuPositioner(margin) }, onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)) {
        Surface(
            modifier = Modifier.widthIn(min = 200.dp, max = 280.dp).heightIn(max = room).then(if (tag != null) Modifier.testTag("$tag-menu") else Modifier),
            shape = RoundedCornerShape(FolioRadius.CARD.dp), color = FolioColors.MenuSurface,
            tonalElevation = 0.dp, shadowElevation = 24.dp,
            border = BorderStroke(.5.dp, Color.White.copy(alpha = .12f)),
        ) {
            Column(Modifier.width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = FolioSpace.SMALL.dp), content = content)
        }
    }
}
