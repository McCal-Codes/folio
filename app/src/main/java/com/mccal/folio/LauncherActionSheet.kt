package com.mccal.folio

import androidx.compose.ui.res.stringResource
import androidx.activity.OnBackPressedCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

/**
 * Handles Back on the ComponentDialog which owns a Material modal sheet. A regular Compose
 * BackHandler sees the activity owner inherited by the sheet composition, while platform Back is
 * dispatched to the dialog first.
 *
 * The one added last answers first, so something inside a sheet (Settings going up a page) is asked before the
 * sheet itself (closing). [enabled] turns it off without taking it out, which would lose that place.
 */
@Composable
internal fun ModalDialogBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val localView = androidx.compose.ui.platform.LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBack by rememberUpdatedState(onBack)
    val dispatcherOwner = remember(localView) {
        val dialogWindow = (localView.parent as? DialogWindowProvider)?.window
        dialogWindow?.decorView?.findViewTreeOnBackPressedDispatcherOwner()
    }
    val callback = remember {
        object : OnBackPressedCallback(enabled) {
            // Predictive back: full-screen sheets follow the swipe (SheetBackProgress) before it commits or cancels.
            override fun handleOnBackProgressed(backEvent: androidx.activity.BackEventCompat) { SheetBackProgress.floatValue = backEvent.progress }
            override fun handleOnBackCancelled() { SheetBackProgress.floatValue = 0f }
            override fun handleOnBackPressed() { SheetBackProgress.floatValue = 0f; currentOnBack() }
        }
    }
    SideEffect { callback.isEnabled = enabled }
    DisposableEffect(dispatcherOwner, lifecycleOwner) {
        dispatcherOwner?.onBackPressedDispatcher?.addCallback(lifecycleOwner, callback)
        onDispose { callback.remove() }
    }
}

/**
 * iOS 18's Home "Edit" menu: tapping Edit while icons wiggle opens a short menu right under the button, the same
 * on the cover, unfolded and turned sideways (it's a popover, not a sheet, so it never covers the page you're editing).
 */
@Composable
internal fun HomeEditMenu(anchor: androidx.compose.ui.unit.IntRect?, onDismiss: () -> Unit, onWidgets: () -> Unit, onWallpaper: () -> Unit, onPhoto: () -> Unit,
    onLook: () -> Unit, onCustomize: () -> Unit, onPageOverview: () -> Unit, onAddPage: (() -> Unit)?, onRemovePage: (() -> Unit)?,
    /** Rises each time Edit is tapped; a tap while the menu is closing opens it again from where it is. */
    openRequests: Int = 0) {
    val density = LocalDensity.current
    val margin = with(density) { 12.dp.roundToPx() }
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val exit = remember { SurfaceExit() }
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    // Opens out of the Edit button; with Reduce Motion it only fades in, and it closes the same way back in (a fade).
    val openSpec = if (reduceMotion) androidx.compose.animation.core.tween(FolioMotion.FADE_MS) else FolioMotion.spring<Float>(FolioMotion.Quick)
    LaunchedEffect(Unit) { appear.animateTo(1f, openSpec) }
    /** Back, a tap outside and a chosen row all close the menu back into the button; [onDismiss] runs once it is gone. */
    val close: () -> Unit = { if (exit.leave()) scope.launch { appear.exit(exitSpec(reduceMotion), onDismiss) } }
    val opensAtStart = remember { openRequests }
    LaunchedEffect(openRequests) { if (openRequests != opensAtStart && exit.reopen()) appear.animateTo(1f, openSpec) }
    // The display's top rate while it opens or closes (Home's window here, the popup's own below).
    RequestFastFrames(appear.isRunning)
    // Leaving edit mode as a row is chosen takes the anchor away; the closing menu stays where it opened instead of jumping.
    val held = remember { arrayOfNulls<androidx.compose.ui.unit.IntRect>(1) }
    if (!exit.leaving || held[0] == null) held[0] = anchor
    val shownAnchor = held[0]
    var alignEnd by remember { mutableStateOf(false) }
    val position = remember(shownAnchor, margin) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): IntOffset {
                val a = shownAnchor ?: androidx.compose.ui.unit.IntRect(windowSize.width / 2, margin * 4, windowSize.width / 2, margin * 4)
                // Line the menu up with the Edit button's leading edge, or its trailing edge when that keeps it on screen.
                val fromStart = a.left
                val fromEnd = a.right - popupContentSize.width
                val x = (if (fromStart + popupContentSize.width + margin <= windowSize.width) fromStart else fromEnd)
                    .coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin))
                alignEnd = x != fromStart
                // Below the button, or above it when the button is near the bottom (the unfolded Edit bar).
                val below = a.bottom + margin / 2
                val y = if (below + popupContentSize.height + margin <= windowSize.height) below
                    else (a.top - margin / 2 - popupContentSize.height).coerceAtLeast(margin)
                return IntOffset(x, y)
            }
        }
    }
    // While it closes the popup gives up focus, so a tap beside it (Edit again, an icon) reaches Home at once.
    androidx.compose.ui.window.Popup(popupPositionProvider = position, onDismissRequest = close,
        properties = androidx.compose.ui.window.PopupProperties(focusable = !exit.leaving)) {
        RequestFastFrames(appear.isRunning)
        // As wide as its longest label needs (Wallpaper & Appearance on the Fold), between 250 dp and the window less its margins.
        val windowW = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
        Column(Modifier.menuWidth(250.dp, windowW, 12.dp)
            .graphicsLayer {
                val g = appear.value; alpha = g.coerceIn(0f, 1f)
                if (!reduceMotion) { scaleX = .7f + .3f * g; scaleY = scaleX }
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (alignEnd) 1f else 0f, 0f)
            }
            .shadow(18.dp, RoundedCornerShape(FolioRadius.FLOATING.dp)).clip(RoundedCornerShape(FolioRadius.FLOATING.dp)).background(FolioColors.PopoverSurface.copy(alpha = .97f))
            .border(FolioGlass.edge, RoundedCornerShape(18.dp)).testTag("home-edit-menu")) {
            // The action runs at once and the menu closes behind it; a row tapped while it is already leaving does nothing.
            fun act(action: () -> Unit) = { if (!exit.leaving) { action(); close() } }
            Box(Modifier.testTag("empty-space-widgets")) { MenuRow(stringResource(R.string.add_widget_2), Icons.Rounded.Widgets, onClick = act(onWidgets)) }
            MenuDivider()
            Box(Modifier.testTag("empty-space-look")) { MenuRow(stringResource(R.string.customize), Icons.Rounded.Palette, onClick = act(onLook)) }
            MenuDivider()
            Box(Modifier.testTag("empty-space-photo")) { MenuRow(stringResource(R.string.wallpaper_photo_menu), Icons.Rounded.AddPhotoAlternate, onClick = act(onPhoto)) }
            MenuDivider()
            Box(Modifier.testTag("empty-space-wallpaper")) { MenuRow(stringResource(R.string.wallpaper_appearance_2), Icons.Rounded.Wallpaper, onClick = act(onWallpaper)) }
            // A thicker gap between groups, like iOS menus.
            Box(Modifier.fillMaxWidth().height(8.dp).background(Color.Black.copy(alpha = .25f)))
            Box(Modifier.testTag("empty-space-page-overview")) { MenuRow(stringResource(R.string.page_overview), Icons.Rounded.ViewModule, onClick = act(onPageOverview)) }
            MenuDivider()
            onAddPage?.let { Box(Modifier.testTag("empty-space-add-page")) { MenuRow(stringResource(R.string.add_page), Icons.Rounded.AddToPhotos, onClick = act(it)) }; MenuDivider() }
            onRemovePage?.let { Box(Modifier.testTag("empty-space-remove-page")) { MenuRow(stringResource(R.string.remove_this_empty_page), Icons.Rounded.DeleteOutline, destructive = true, onClick = act(it)) }; MenuDivider() }
            Box(Modifier.testTag("empty-space-customize")) { MenuRow(stringResource(R.string.folio_settings), Icons.Rounded.Tune, onClick = act(onCustomize)) }
        }
    }
}
