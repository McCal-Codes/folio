package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The sheet's three short pages: what the glass is, its color, and the rest. */
internal enum class LiquidPage(@androidx.annotation.StringRes val label: Int) { LOOK(R.string.look), COLOR(R.string.color), MORE(R.string.more) }

/**
 * What the sheet reads from Folio's background: one of its light parts and one of its dark parts (for the readable check, see
 * [backgroundTone]), colors to offer, and the small picture the dropper samples.
 */
internal class BackgroundColors(val light: Int, val dark: Int, val suggestions: List<Int>, val picture: Bitmap) {
    /** The part of the background the text is hardest to read over: its light parts under white text, its dark parts under dark text. */
    fun behind(inkDark: Boolean) = if (inkDark) dark else light
}

/** The editing panel's width beside Home on a wide window (dp); on a narrower one it is a sheet as wide as the window. */
private const val PANEL_WIDTH_DP = 360

@Composable
private fun rememberBackgroundColors(dark: Boolean): BackgroundColors? {
    val context = LocalContext.current
    val view = LocalView.current
    val revision = LauncherBackgroundCache.revision.intValue
    val colors by produceState<BackgroundColors?>(null, context, revision, view.width, view.height, dark) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                LiquidGlassWallpaper.sample(context, view.width, view.height, dark)?.let { picture ->
                    val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
                    BackgroundColors(backgroundTone(pixels, .85f), backgroundTone(pixels, .15f), backgroundSuggestions(pixels), picture)
                }
            }.getOrNull()
        }
    }
    return colors
}

/**
 * Liquid Glass, edited on Home: a short sheet with Home left sharp behind it, so each change shows as it is made, the way iOS's
 * Customize does and Folio's own ([CustomizeHomeSheet]). Nothing waits for a Save: Done closes it.
 *
 * One layout rule for every screen, decided by the window's width and never by the device ([liquidPanelBeside]): a narrow window
 * gets the sheet along the bottom; a wide one gets the same pages as a panel in a bottom corner, only as tall as the page it
 * shows, which can be dragged by its top to the left, the middle or the right, or sent there from More, as Control Center's
 * side choice does.
 *
 * [dark], [inkDark] and [dim] are how Home looks right now (Dark Appearance, dark text, the wallpaper dim); the readable check
 * needs them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiquidGlassSheet(glass: LiquidGlass, onChange: (LiquidGlass) -> Unit, dark: Boolean, inkDark: Boolean, dim: Float, onDone: () -> Unit) {
    // Saved, so Before still compares with how Home was when the sheet opened after the app is restarted under it (the
    // sheet itself comes back: a change of the system's dark mode is enough).
    val original = rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<LiquidGlass, String>(
        { it.toJson().toString() }, { runCatching { LiquidGlass.fromJson(org.json.JSONObject(it)) }.getOrNull() })) { glass }
    DisposableEffect(Unit) { onDispose { LiquidGlassPeek.value = null } }
    // Any change ends Before: left on (one tap turns it on with TalkBack), Home would keep the old look and every change
    // after it would seem to do nothing.
    val change: (LiquidGlass) -> Unit = { LiquidGlassPeek.value = null; onChange(it) }
    var page by rememberSaveable { mutableStateOf(LiquidPage.LOOK) }
    var dropper by remember { mutableStateOf(false) }
    val colors = rememberBackgroundColors(dark)
    val background = LocalWallpaperTone.current.primary
    val beside = liquidPanelBeside(LocalConfiguration.current.screenWidthDp)
    val latest by rememberUpdatedState(glass)
    val header: @Composable () -> Unit = { LiquidGlassHeader(original, glass, onDone) }
    val pages: @Composable ColumnScope.() -> Unit = {
        LiquidGlassPages(glass, change, page, { page = it }, colors, background, dark, inkDark, dim, beside) { dropper = true }
    }
    if (beside) LiquidGlassPanel(glass.side, { change(latest.copy(side = it)) }, onDone, header, pages)
    else ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), keepHomeSharp = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.LARGE.dp).padding(bottom = FolioSpace.XL.dp)
            .verticalScroll(rememberScrollState()).testTag("liquid-glass-sheet")) {
            header()
            pages()
        }
    }
    colors?.takeIf { dropper }?.let { c ->
        ColorDropper(c.picture, onPick = { color ->
            dropper = false
            val picked = colorLong(color)
            change(latest.copy(look = LiquidLook.COLOR, tint = picked).remembering(picked))
        }, onCancel = { dropper = false })
    }
}

/** The title, Before (hold it to see Home as it was when the sheet opened) and Done. */
@Composable
internal fun LiquidGlassHeader(original: LiquidGlass, glass: LiquidGlass, onDone: () -> Unit) {
    val exit = LocalOverlayExit.current
    // At large text the title takes a line of its own, so it is not squeezed into a sliver beside the two buttons.
    val large = LocalDensity.current.fontScale > LARGE_TEXT
    val title = @Composable { m: Modifier -> Text(stringResource(R.string.liquid_glass), m.semantics { heading() }, color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.Bold) }
    if (large) title(Modifier.fillMaxWidth().padding(top = FolioSpace.SMALL.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.End)) {
        if (!large) title(Modifier.weight(1f))
        // Nothing to compare until something has changed, so it is dimmed until then rather than shown doing nothing.
        val changed = !glass.sameLookAs(original)
        val hint = stringResource(R.string.liquid_before_hint)
        val showingBefore = stringResource(R.string.on)
        val showingNow = stringResource(R.string.off)
        Text(stringResource(R.string.liquid_before), color = Color.White, fontSize = FolioType.COMPACT.sp,
            // Before gives way when the row is tight (large text, a longer language): its words wrap, and Done is never squeezed.
            modifier = Modifier.weight(1f, fill = false).alpha(if (changed) 1f else .4f).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                .background(Color.White.copy(alpha = if (LiquidGlassPeek.value != null) .3f else .12f)).heightIn(min = FolioTouch.MIN.dp)
                .pointerInput(original, changed) {
                    if (changed) detectTapGestures(onPress = {
                        LiquidGlassPeek.value = original
                        try { tryAwaitRelease() } finally { LiquidGlassPeek.value = null }
                    })
                }
                // A hold cannot be done with TalkBack or a switch: there, one tap shows before and the next goes back.
                .semantics {
                    role = Role.Button; contentDescription = hint
                    // Nothing to compare yet: said as dimmed, not as a button that does nothing.
                    if (!changed) disabled()
                    if (changed) stateDescription = if (LiquidGlassPeek.value != null) showingBefore else showingNow
                    onClick { if (changed) LiquidGlassPeek.value = if (LiquidGlassPeek.value == null) original else null; changed }
                }
                .padding(horizontal = FolioSpace.MEDIUM.dp).wrapContentHeight(Alignment.CenterVertically).testTag("liquid-glass-before"))
        Text(stringResource(R.string.done), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).heightIn(min = FolioTouch.MIN.dp)
                .clickable(role = Role.Button) { exit?.close(onDone) ?: onDone() }.padding(horizontal = FolioSpace.SMALL.dp)
                .wrapContentHeight(Alignment.CenterVertically).testTag("liquid-glass-done"))
    }
}

@Composable
internal fun ColumnScope.LiquidGlassPages(glass: LiquidGlass, onChange: (LiquidGlass) -> Unit, page: LiquidPage, onPage: (LiquidPage) -> Unit,
    colors: BackgroundColors?, background: Int?, dark: Boolean, inkDark: Boolean, dim: Float, beside: Boolean, onDropper: () -> Unit) {
    IosSegmented(LiquidPage.entries.map { it to stringResource(it.label) }, page, onPage, Modifier.padding(vertical = FolioSpace.SMALL.dp), tag = "liquid-glass-pages")
    fun contrast(g: LiquidGlass) = colors?.let { liquidContrast(g, it.behind(inkDark), dark, dim, inkDark, background) }
    when (page) {
        LiquidPage.LOOK -> {
            // Three side by side; at large text one under another with the name beside the sample, where a name has room.
            if (LocalDensity.current.fontScale > LARGE_TEXT) Column(Modifier.fillMaxWidth().selectableGroup()) {
                LiquidLook.entries.forEach { look ->
                    LookTile(look, look == glass.look, glass, colors?.picture, background, dark, inkDark, dim, Modifier.fillMaxWidth(), beside = true) { onChange(glass.copy(look = look)) }
                }
            } else Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                LiquidLook.entries.forEach { look ->
                    LookTile(look, look == glass.look, glass, colors?.picture, background, dark, inkDark, dim, Modifier.weight(1f)) { onChange(glass.copy(look = look)) }
                }
            }
            ShareSlider(R.string.intensity, glass.intensity, 1f, "liquid-glass-intensity") { onChange(glass.copy(intensity = it)) }
            // Clear has no tint to be strong or weak, so the row is left out rather than shown doing nothing.
            if (glass.look != LiquidLook.CLEAR) ShareSlider(R.string.liquid_strength, glass.strength, 1f, "liquid-glass-strength") { onChange(glass.copy(strength = it)) }
        }
        LiquidPage.COLOR -> {
            fun with(color: Int) = glass.copy(look = LiquidLook.COLOR, tint = colorLong(color))
            // Touching anything here makes the look Color, so no control on this page is ever dead.
            FolioColorPicker(glass.tint.toInt(), onColor = { onChange(with(it)) }, onSettled = { color -> onChange(if (isNear(color, colors?.suggestions.orEmpty())) with(color) else with(color).remembering(colorLong(color))) },
                suggestions = colors?.suggestions.orEmpty(), saved = glass.saved.map { it.toInt() }, recent = glass.recent.map { it.toInt() },
                onSave = { onChange(glass.saving(colorLong(it))) }, onDropper = onDropper.takeIf { colors != null },
                readable = colors?.let { { color: Int -> (contrast(with(color)) ?: 0f) >= LIQUID_READABLE } }, showsSelection = glass.look == LiquidLook.COLOR)
        }
        LiquidPage.MORE -> {
            SheetLabel(R.string.use_on)
            LiquidSurface.entries.chunked(2).forEach { pair ->
                // Both chips of a row are as tall as the taller one, so a name that wraps does not leave its neighbor short.
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(bottom = FolioSpace.SMALL.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                    pair.forEach { surface ->
                        UseChip(stringResource(surface.label), glass.uses(surface), Modifier.weight(1f).fillMaxHeight(), "liquid-glass-use-${surface.name.lowercase()}") { used ->
                            onChange(glass.copy(unused = if (used) glass.unused - surface else glass.unused + surface))
                        }
                    }
                }
            }
            ShareSlider(R.string.liquid_shine, glass.shine, 1f, "liquid-glass-shine") { onChange(glass.copy(shine = it)) }
            ShareSlider(R.string.liquid_edge_color, glass.edgeColor, 1f, "liquid-glass-edge") { onChange(glass.copy(edgeColor = it)) }
            // Only Dark Appearance darkens the glass; in light appearance the slider would change nothing.
            if (dark) ShareSlider(R.string.liquid_darken, glass.darken, LiquidGlass.MAX_DARKEN, "liquid-glass-darken") { onChange(glass.copy(darken = it)) }
            // A sheet along the bottom spans the window, so there is no side to choose.
            if (beside) PanelSidePicker(glass.side) { onChange(glass.copy(side = it)) }
            Text(stringResource(R.string.liquid_reset), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp,
                modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).heightIn(min = FolioTouch.MIN.dp)
                    .clickable(role = Role.Button) { onChange(glass.reset()) }.padding(horizontal = FolioSpace.SMALL.dp)
                    .wrapContentHeight(Alignment.CenterVertically).testTag("liquid-glass-reset"))
        }
    }
    contrast(glass)?.let { ratio ->
        val reads = ratio >= LIQUID_READABLE
        Row(Modifier.fillMaxWidth().padding(top = FolioSpace.SMALL.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .08f))
            .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.TINY.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("liquid-glass-readable"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            Box(Modifier.size(10.dp).background(if (reads) FolioColors.Green else FolioColors.Orange, CircleShape))
            Text(stringResource(if (reads) R.string.liquid_readable_easy else R.string.liquid_readable_hard), Modifier.weight(1f).padding(vertical = FolioSpace.SMALL.dp),
                color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp)
            if (!reads) colors?.let { c ->
                Text(stringResource(R.string.liquid_fix), color = Color.Black, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .9f)).heightIn(min = FolioTouch.MIN.dp)
                        .clickable(role = Role.Button) { onChange(liquidMadeReadable(glass, c.behind(inkDark), dark, dim, inkDark, background)) }
                        .padding(horizontal = FolioSpace.MEDIUM.dp).wrapContentHeight(Alignment.CenterVertically).testTag("liquid-glass-fix"))
            }
        }
    }
}

@Composable
private fun SheetLabel(@androidx.annotation.StringRes text: Int) {
    Text(stringResource(text), color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp,
        modifier = Modifier.padding(top = FolioSpace.TINY.dp, bottom = FolioSpace.SNUG.dp).semantics { heading() })
}

/** One look, drawn as a piece of glass over the person's own background, with its name under it. */
@Composable
private fun LookTile(look: LiquidLook, selected: Boolean, glass: LiquidGlass, picture: Bitmap?, background: Int?, dark: Boolean, inkDark: Boolean, dim: Float,
    modifier: Modifier, beside: Boolean = false, onClick: () -> Unit) {
    val frame = RoundedCornerShape(FolioRadius.CARD.dp)
    val tile = modifier.clip(frame).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = FolioSpace.TINY.dp)
        .testTag("liquid-glass-look-${look.name.lowercase()}")
    val sample = @Composable { size: Modifier ->
        Box(size.height(64.dp).clip(frame).background(Color.White.copy(alpha = .08f))
            .then(if (selected) Modifier.border(3.dp, LocalAccent.current.ink, frame) else Modifier), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            val glassShape = RoundedCornerShape(FolioRadius.CONTROL.dp)
            Box(Modifier.fillMaxWidth(.66f).height(36.dp).clip(glassShape).background(liquidFill(glass.copy(look = look), .04f, background, inkDark))
                .background(Color.Black.copy(alpha = liquidDarken(glass, dark))).border(1.dp, Color.White.copy(alpha = .3f + .4f * glass.shine), glassShape))
        }
    }
    val name = @Composable { m: Modifier ->
        Text(stringResource(look.label), m, color = Color.White.copy(alpha = if (selected) 1f else .6f), fontSize = FolioType.FOOTNOTE.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
    if (beside) Row(tile.heightIn(min = FolioTouch.MIN.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)) {
        sample(Modifier.width(96.dp)); name(Modifier.weight(1f))
    } else Column(tile, horizontalAlignment = Alignment.CenterHorizontally) {
        sample(Modifier.fillMaxWidth()); name(Modifier.padding(top = FolioSpace.TINY.dp))
    }
}

/**
 * A 0 to [max] slider shown as a percentage, with its name before it and its value after. At large text sizes the name and
 * value take a line of their own above it.
 */
@Composable
private fun ShareSlider(@androidx.annotation.StringRes label: Int, value: Float, max: Float, tag: String, onChange: (Float) -> Unit) {
    val name = stringResource(label)
    val text = "${(value * 100).roundToInt()}%"
    val slider = @Composable { modifier: Modifier ->
        IosSlider(value.coerceIn(0f, max), onChange, 0f..max, modifier.heightIn(min = FolioTouch.MIN.dp).semantics { contentDescription = name }.testTag(tag))
    }
    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            Text(name, Modifier.weight(1f), color = Color.White, fontSize = FolioType.SUBHEAD.sp)
            Text(text, color = Color.White.copy(alpha = .6f), fontSize = FolioType.SUBHEAD.sp)
        }
        slider(Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
        Text(name, Modifier.weight(LABEL_SHARE).clearAndSetSemantics {}, color = Color.White, fontSize = FolioType.SUBHEAD.sp)
        slider(Modifier.weight(1f))
        Box(Modifier.widthIn(min = 44.dp).clearAndSetSemantics {}, contentAlignment = Alignment.CenterEnd) {
            Text(text, color = Color.White.copy(alpha = .6f), fontSize = FolioType.SUBHEAD.sp, maxLines = 1)
        }
    }
}

/** One of the Use On switches, as a chip: TalkBack reads it as a switch, and the tick shows it without relying on color. */
@Composable
private fun UseChip(label: String, used: Boolean, modifier: Modifier, tag: String, onChange: (Boolean) -> Unit) {
    Row(modifier.heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .12f))
        .toggleable(used, role = Role.Switch, onValueChange = onChange).padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        Box(Modifier.size(18.dp).background(if (used) FolioColors.Green else Color.Transparent, CircleShape)
            .border(1.5.dp, if (used) FolioColors.Green else Color.White.copy(alpha = .5f), CircleShape), contentAlignment = Alignment.Center) {
            if (used) Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = Color.Black)
        }
        Text(label, color = Color.White.copy(alpha = if (used) 1f else .6f), fontSize = FolioType.FOOTNOTE.sp)
    }
}

/**
 * Where the panel sits, as three small windows with the panel drawn in its corner, like Control Center's side choice
 * ([CcSidePicker]). The same thing as dragging the panel by its top, for anyone who would rather tap.
 */
@Composable
private fun PanelSidePicker(selected: PanelSide, onSelect: (PanelSide) -> Unit) {
    SheetLabel(R.string.liquid_panel_side)
    Row(Modifier.fillMaxWidth().selectableGroup().testTag("liquid-glass-side"), horizontalArrangement = Arrangement.SpaceEvenly) {
        PanelSide.entries.forEach { side ->
            val on = side == selected
            Column(Modifier.heightIn(min = FolioTouch.MIN.dp).selectable(on, role = Role.RadioButton) { onSelect(side) }.semantics(mergeDescendants = true) {}
                .padding(FolioSpace.TINY.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                Box(Modifier.size(72.dp, 48.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .08f))
                    .border(if (on) 2.dp else 1.dp, if (on) LocalAccent.current.ink else Color.White.copy(alpha = .2f), RoundedCornerShape(FolioRadius.CONTROL.dp)).padding(FolioSpace.SNUG.dp),
                    contentAlignment = when (side) { PanelSide.LEFT -> AbsoluteAlignment.BottomLeft; PanelSide.MIDDLE -> Alignment.BottomCenter; PanelSide.RIGHT -> AbsoluteAlignment.BottomRight }) {
                    Box(Modifier.size(24.dp, 22.dp).clip(RoundedCornerShape(FolioSpace.TINY.dp)).background(if (on) LocalAccent.current.ink else Color.White.copy(alpha = .45f)))
                }
                Text(stringResource(side.label), color = Color.White, fontSize = FolioType.FOOTNOTE.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/**
 * The sheet on a wide window: a panel in a bottom corner, over a Home left sharp. It is only as tall as the page it shows, and
 * scrolls inside itself if the window is shorter than that. Dragging its top moves it, and it settles on the third of the
 * window it is let go over ([panelSideAt]); with Reduce Motion it is simply there.
 */
@Composable
private fun LiquidGlassPanel(side: PanelSide, onSide: (PanelSide) -> Unit, onDone: () -> Unit, header: @Composable () -> Unit, pages: @Composable ColumnScope.() -> Unit) {
    val exit = rememberOverlayExit()
    val dismiss = { exit.close(onDone) }
    FolioDialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FolioDialogWindow(dim = 0f)
        val appear = rememberEntrance(FolioMotion.pick(old = 1f to 520f, new = FolioMotion.Sheet), scenario = PerfScenario.SHEET)
        val fade = rememberReducedFade()
        val reduce = LocalReduceMotion.current
        CompositionLocalProvider(LocalOverlayExit provides exit) {
            MaterialTheme(colorScheme = FolioSheetColors, typography = MaterialTheme.typography) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value * fade.value * OverlayExits.alpha(exit.progress.value, fades = true, reduce = exit.reduce) }
                    .background(Color.Black.copy(alpha = .08f)).then(dismissScrim(dismiss)))
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(FolioSpace.MEDIUM.dp)) {
                    val density = LocalDensity.current
                    val width = minOf(PANEL_WIDTH_DP.dp, maxWidth)
                    val room = with(density) { (maxWidth - width).toPx() }
                    val window = with(density) { maxWidth.toPx() }
                    val panel = with(density) { width.toPx() }
                    val x = remember { Animatable(panelX(side, room)) }
                    var dragging by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    val settle: suspend (Float) -> Unit = { to -> if (reduce) x.snapTo(to) else x.animateTo(to, MotionSpeed.spring(FolioMotion.Sheet.first, FolioMotion.Sheet.second)) }
                    LaunchedEffect(side, room) { if (!dragging) settle(panelX(side, room)) }
                    // The drag below outlives a change of side, so it reads the side and its callback as they are now.
                    val sideNow by rememberUpdatedState(side)
                    val moveTo by rememberUpdatedState(onSide)
                    Surface(Modifier.align(AbsoluteAlignment.BottomLeft).absoluteOffset { IntOffset(x.value.roundToInt(), 0) }.width(width).heightIn(max = maxHeight)
                        .graphicsLayer {
                            val leave = exit.progress.value
                            alpha = appear.value * fade.value * OverlayExits.alpha(leave, fades = true, reduce = exit.reduce)
                            translationY = (1f - appear.value) * size.height * .12f + OverlayExits.formDrop(leave, exit.reduce) * size.height
                        }.testTag("liquid-glass-panel"),
                        // Solid, like Folio's other sheets on a wide window: Home's text behind a see-through panel reads as noise under its rows.
                        shape = RoundedCornerShape(FolioRadius.PANEL.dp), color = FolioColors.SecondaryBackground, contentColor = Color.White) {
                        Column(Modifier.padding(horizontal = FolioSpace.LARGE.dp).padding(bottom = FolioSpace.LARGE.dp).verticalScroll(rememberScrollState())) {
                            Column(Modifier.fillMaxWidth().pointerInput(room, window, panel) {
                                detectHorizontalDragGestures(onDragStart = { dragging = true },
                                    onDragEnd = {
                                        dragging = false
                                        val to = panelSideAt(x.value + panel / 2f, window)
                                        scope.launch { settle(panelX(to, room)) }
                                        if (to != sideNow) moveTo(to)
                                    },
                                    onDragCancel = { dragging = false; scope.launch { settle(panelX(sideNow, room)) } }) { input, amount ->
                                    input.consume()
                                    scope.launch { x.snapTo((x.value + amount).coerceIn(0f, room.coerceAtLeast(0f))) }
                                }
                            }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.SNUG.dp).size(width = 36.dp, height = 5.dp)
                                    .background(Color.White.copy(alpha = .3f), CircleShape))
                                header()
                            }
                            pages()
                        }
                    }
                }
            }
        }
    }
}

/**
 * Picks a color from Home: a clear layer over everything, a hint, and a ring that shows the color under the finger as it moves.
 * Lifting the finger takes the color; Cancel or Back leaves without one. The color comes from Folio's own background at that
 * point ([LiquidGlassWallpaper.sample]), not from the screen, so it needs no permission and never reads another app.
 */
@Composable
private fun ColorDropper(picture: Bitmap, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    FolioDialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FolioDialogWindow(dim = 0f)
        var at by remember { mutableStateOf<Offset?>(null) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        fun colorAt(p: Offset): Int {
            if (size.width <= 0 || size.height <= 0) return FolioColors.Value.Gray.toInt()
            val x = (p.x / size.width * picture.width).toInt().coerceIn(0, picture.width - 1)
            val y = (p.y / size.height * picture.height).toInt().coerceIn(0, picture.height - 1)
            return picture.getPixel(x, y) or BLACK
        }
        val hint = stringResource(R.string.color_pick_hint)
        val ring = with(LocalDensity.current) { LOUPE_DP.dp.toPx() }
        Box(Modifier.fillMaxSize().onSizeChanged { size = it }.testTag("color-dropper-layer")
            .pointerInput(picture) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = down.position
                    at = last
                    drag(down.id) { last = it.position; at = last; it.consume() }
                    onPick(colorAt(last))
                }
            }) {
            Row(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(FolioSpace.LARGE.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp))
                .background(FolioColors.SecondaryBackground.copy(alpha = .94f)).padding(start = FolioSpace.LARGE.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hint, Modifier.weight(1f, fill = false).padding(vertical = FolioSpace.SMALL.dp), color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                Text(stringResource(R.string.cancel), color = LocalAccent.current.ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = FolioSpace.LARGE.dp)
                        .wrapContentHeight(Alignment.CenterVertically).testTag("color-dropper-cancel"))
            }
            at?.let { p ->
                // Above the finger, so the finger does not cover the color it is choosing.
                Box(Modifier.offset { IntOffset((p.x - ring / 2f).roundToInt(), (p.y - ring * 1.6f).roundToInt()) }.size(LOUPE_DP.dp)
                    .background(Color(colorAt(p)), CircleShape).border(3.dp, Color.White, CircleShape).border(4.dp, Color.Black.copy(alpha = .25f), CircleShape))
            }
        }
    }
}

/** The dropper's ring (dp). */
private const val LOUPE_DP = 56
