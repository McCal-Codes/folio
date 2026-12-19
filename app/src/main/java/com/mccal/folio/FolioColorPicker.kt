package com.mccal.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---- Color math. Colors are opaque 0xFFRRGGBB ints; hue is 0 to 360, saturation and lightness 0 to 1. ----

/** Opaque black and white. Black is also the alpha bits every opaque color carries. */
internal val BLACK: Int = FolioColors.Value.Black.toInt()
internal val WHITE: Int = FolioColors.Value.White.toInt()
private val OPAQUE = BLACK

/** A color as Folio saves it: its 32 bits in a Long, never negative. */
internal fun colorLong(color: Int): Long = color.toLong() and FolioColors.Value.White

/** Hue, saturation and lightness to an opaque color. */
internal fun hslToRgb(hue: Float, saturation: Float, lightness: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f); val l = lightness.coerceIn(0f, 1f)
    val a = s * minOf(l, 1f - l)
    fun channel(n: Int): Int {
        val k = (n + h / 30f) % 12f
        return ((l - a * maxOf(-1f, minOf(k - 3f, 9f - k, 1f))) * 255f).roundToInt().coerceIn(0, 255)
    }
    return OPAQUE or (channel(0) shl 16) or (channel(8) shl 8) or channel(4)
}

/** An opaque color as hue (0 to 360), saturation and lightness (0 to 1). A gray has hue 0. */
internal fun rgbToHsl(color: Int): FloatArray {
    val r = (color shr 16 and 0xFF) / 255f; val g = (color shr 8 and 0xFF) / 255f; val b = (color and 0xFF) / 255f
    val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
    val l = (max + min) / 2f
    if (d == 0f) return floatArrayOf(0f, 0f, l)
    val s = d / (1f - abs(2f * l - 1f))
    val h = when (max) {
        r -> ((g - b) / d) % 6f
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
}

/** [a] with [t] of [b] laid over it, channel by channel; opaque. */
internal fun mixRgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun channel(shift: Int) = ((a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * k).roundToInt().coerceIn(0, 255)
    return OPAQUE or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** A Compose color's red, green and blue as an opaque int (its alpha is left out; callers carry it beside). */
internal fun argbOf(color: Color): Int =
    OPAQUE or ((color.red * 255f).roundToInt() shl 16) or ((color.green * 255f).roundToInt() shl 8) or (color.blue * 255f).roundToInt()

internal fun rgbDistance(a: Int, b: Int): Float {
    val dr = (a shr 16 and 0xFF) - (b shr 16 and 0xFF); val dg = (a shr 8 and 0xFF) - (b shr 8 and 0xFF); val db = (a and 0xFF) - (b and 0xFF)
    return sqrt((dr * dr + dg * dg + db * db).toFloat())
}

internal fun relativeLuminance(color: Int): Double {
    fun linear(v: Int): Double { val c = v / 255.0; return if (c <= .03928) c / 12.92 else ((c + .055) / 1.055).pow(2.4) }
    return .2126 * linear(color shr 16 and 0xFF) + .7152 * linear(color shr 8 and 0xFF) + .0722 * linear(color and 0xFF)
}

/** WCAG contrast between two opaque colors, 1 (the same) to 21 (black on white). */
internal fun contrastRatio(a: Int, b: Int): Float {
    val x = relativeLuminance(a); val y = relativeLuminance(b)
    return ((maxOf(x, y) + .05) / (minOf(x, y) + .05)).toFloat()
}

/** Two colors closer than this look the same as swatches, so only one of them is offered. */
internal const val SAME_SWATCH = 16f

/** Whether [color] is, to the eye, already in [colors]. */
internal fun isNear(color: Int, colors: List<Int>): Boolean = colors.any { rgbDistance(it, color) <= SAME_SWATCH }

/** "#RRGGBB", in capitals. */
internal fun hexOf(color: Int): String = "#%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF)

/** A six-digit hex color, with or without its "#", or null for anything else. */
internal fun parseHex(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6 || digits.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    return OPAQUE or digits.toInt(16)
}

// ---- The picker ----

/** A swatch's touch size and the dot drawn inside it. */
private const val DOT_DP = 36
private const val TRACK_DP = 12
private const val THUMB_DP = 26
/** A slider's name takes this much beside the slider's 1: room for "Saturation" and "Edge color" in a 360 dp panel without cutting them off. */
internal const val LABEL_SHARE = .55f
/** Above this text size a row's name and value take a line of their own, and things that sat side by side stack. */
internal const val LARGE_TEXT = 1.3f

/**
 * Folio's color picker: one strip, no tabs. Colors to start from (the background's own, then saved and recent ones), then Hue,
 * Saturation and Lightness, each named with its value and with a track redrawn to show where it leads, then the hex.
 *
 * Next to iOS's: its Customize sheet has two unnamed sliders, and its system picker splits Grid, Spectrum and Sliders across
 * tabs. The readable mark on a suggestion is the idea behind the jailbreak picker Alderis's Contrast Checker tab, done without
 * a tab to find (the idea only; none of Alderis's code is here).
 *
 * It holds no settings of its own: the caller owns the color and what is saved, so the same picker can serve anything in Folio
 * that takes a color. [onSettled] is called when a drag ends or a swatch or hex is chosen, which is the moment to remember the
 * color as recent. [readable] says whether a color would be easy to read where the caller will use it, or null when that
 * question does not apply.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolioColorPicker(
    color: Int, onColor: (Int) -> Unit, onSettled: (Int) -> Unit,
    suggestions: List<Int>, saved: List<Int>, recent: List<Int>, onSave: ((Int) -> Unit)?,
    onDropper: (() -> Unit)?, readable: ((Int) -> Boolean)?, modifier: Modifier = Modifier,
    /** False when the color shown is not the one in use (Liquid Glass on Clear or Tinted), so no swatch is ringed as chosen. */
    showsSelection: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    // Hue and saturation are kept beside the color: a gray, black or white has neither, and the sliders must not jump to 0
    // the moment lightness or saturation reaches an end.
    val held = remember { mutableStateOf(rgbToHsl(color)) }
    if (hslToRgb(held.value[0], held.value[1], held.value[2]) != color) held.value = rgbToHsl(color)
    val hsl = held.value
    fun set(h: Float = hsl[0], s: Float = hsl[1], l: Float = hsl[2]) {
        held.value = floatArrayOf(h, s, l)
        onColor(hslToRgb(h, s, l))
    }
    val settle = { onSettled(hslToRgb(held.value[0], held.value[1], held.value[2])) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
        // With nothing to offer, only the sliders.
        if (onSave != null || onDropper != null || suggestions.isNotEmpty() || saved.isNotEmpty() || recent.isNotEmpty()) {
            Text(stringResource(R.string.color_from_background), color = Color.White.copy(alpha = .6f), fontSize = FolioType.FOOTNOTE.sp)
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp),
                verticalArrangement = Arrangement.spacedBy(FolioSpace.HAIR.dp)) {
                if (onDropper != null) ToolDot(Icons.Rounded.Colorize, stringResource(R.string.color_pick_from_home), "color-dropper", onDropper)
                suggestions.forEach { c ->
                    val ok = readable?.invoke(c)
                    ColorDot(c, showsSelection && rgbDistance(c, color) <= SAME_SWATCH, stringResource(if (ok == true) R.string.color_suggestion_readable else R.string.color_suggestion, hexOf(c)), ok == true) {
                        onColor(c); onSettled(c)
                    }
                }
                // A saved or recent color that is already offered above is not shown a second time.
                val kept = saved.filter { !isNear(it, suggestions) }
                (kept.map { it to R.string.color_saved_named } + recent.filter { !isNear(it, suggestions) && !isNear(it, kept) }.map { it to R.string.color_recent_named }).forEach { (c, name) ->
                    ColorDot(c, showsSelection && c == color, stringResource(name, hexOf(c)), false) { onColor(c); onSettled(c) }
                }
                if (onSave != null) ToolDot(Icons.Rounded.Add, stringResource(R.string.color_save_this), "color-save") { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onSave(color) }
            }
        }
        val hues = remember { listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color(hslToRgb(it, 1f, .5f)) } }
        GradientSlider(stringResource(R.string.color_hue), "${hsl[0].roundToInt()}°", hsl[0] / 360f, hues,
            { set(h = it * 360f) }, settle, tag = "color-hue")
        GradientSlider(stringResource(R.string.color_saturation), "${(hsl[1] * 100).roundToInt()}%", hsl[1],
            listOf(Color(hslToRgb(hsl[0], 0f, hsl[2])), Color(hslToRgb(hsl[0], 1f, hsl[2]))), { set(s = it) }, settle, tag = "color-saturation")
        GradientSlider(stringResource(R.string.color_lightness), "${(hsl[2] * 100).roundToInt()}%", hsl[2],
            listOf(Color.Black, Color(hslToRgb(hsl[0], hsl[1], .5f)), Color.White), { set(l = it) }, settle, tag = "color-lightness")
        HexField(color) { onColor(it); onSettled(it) }
    }
}

/** One color to tap: a dot in a full-size touch target, ringed when it is the color in use, ticked when it reads well. */
@Composable
private fun ColorDot(color: Int, selected: Boolean, description: String, ticked: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClick = onClick)
        .clearAndSetSemantics { contentDescription = description; this.selected = selected }, contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size((DOT_DP + 8).dp).border(2.dp, Color.White, CircleShape))
        Box(Modifier.size(DOT_DP.dp).background(Color(color), CircleShape).border(1.dp, Color.White.copy(alpha = .4f), CircleShape))
        // A tick as well as the green, so the mark does not depend on telling colors apart.
        if (ticked) Box(Modifier.align(Alignment.BottomEnd).padding(FolioSpace.TINY.dp).size(16.dp).background(FolioColors.Green, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = Color.Black)
        }
    }
}

/** The dropper and Save: round buttons that sit in the row of colors. */
@Composable
private fun ToolDot(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics { contentDescription = description }.testTag(tag), contentAlignment = Alignment.Center) {
        Box(Modifier.size(DOT_DP.dp).background(Color.White.copy(alpha = .14f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = Color.White)
        }
    }
}

/**
 * A slider whose track is a gradient of what it will give, with its name before it and its value after. Drag or tap anywhere
 * along it; TalkBack and a keyboard step it through the usual slider actions. At large text sizes the name and value move to
 * a line of their own above the track, so neither is cut off.
 */
@Composable
internal fun GradientSlider(label: String, valueText: String, fraction: Float, track: List<Color>, onFraction: (Float) -> Unit,
    onSettled: () -> Unit, modifier: Modifier = Modifier, tag: String? = null) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val change by rememberUpdatedState(onFraction)
    val settled by rememberUpdatedState(onSettled)
    val at = fraction.coerceIn(0f, 1f)
    val bar = @Composable { barModifier: Modifier ->
        Canvas(barModifier.height(FolioTouch.MIN.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .semantics {
                contentDescription = label; stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress { change(it.coerceIn(0f, 1f)); settled(); true }
            }
            .pointerInput(rtl) {
                val inset = THUMB_DP.dp.toPx() / 2f
                fun valueAt(x: Float) = ((x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f).let { if (rtl) 1f - it else it }
                detectTapGestures { change(valueAt(it.x)); settled() }
            }
            .pointerInput(rtl) {
                val inset = THUMB_DP.dp.toPx() / 2f
                fun valueAt(x: Float) = ((x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f).let { if (rtl) 1f - it else it }
                detectHorizontalDragGestures(onDragStart = { change(valueAt(it.x)) }, onDragEnd = { settled() }, onDragCancel = { settled() }) { input, _ ->
                    input.consume(); change(valueAt(input.position.x))
                }
            }) {
            val inset = THUMB_DP.dp.toPx() / 2f
            val height = TRACK_DP.dp.toPx()
            val colors = if (rtl) track.reversed() else track
            drawRoundRect(Brush.horizontalGradient(colors, inset, size.width - inset), Offset(0f, (size.height - height) / 2f),
                Size(size.width, height), CornerRadius(height / 2f))
            // A hairline around it, so a track of very dark colors still shows on the dark sheet.
            drawRoundRect(Color.White.copy(alpha = .22f), Offset(0f, (size.height - height) / 2f), Size(size.width, height), CornerRadius(height / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            val x = inset + (if (rtl) 1f - at else at) * (size.width - 2 * inset)
            drawCircle(Color.Black.copy(alpha = .35f), inset + 1.dp.toPx(), Offset(x, size.height / 2f))
            drawCircle(Color.White, inset, Offset(x, size.height / 2f))
        }
    }
    // The name wraps when it is long (a longer language, larger text); it is never cut off.
    val name = @Composable { nameModifier: Modifier -> Text(label, nameModifier, color = Color.White, fontSize = FolioType.SUBHEAD.sp) }
    val value = @Composable { Text(valueText, color = Color.White.copy(alpha = .6f), fontSize = FolioType.SUBHEAD.sp, maxLines = 1) }
    if (LocalDensity.current.fontScale > LARGE_TEXT) Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) { name(Modifier.weight(1f)); value() }
        bar(Modifier.fillMaxWidth())
    } else Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
        Box(Modifier.weight(LABEL_SHARE).clearAndSetSemantics {}) { name(Modifier) }
        bar(Modifier.weight(1f))
        Box(Modifier.widthIn(min = 44.dp).clearAndSetSemantics {}, contentAlignment = Alignment.CenterEnd) { value() }
    }
}

/** The color as "#RRGGBB", to read, type or paste. A value that is not a six-digit hex is put back as it was. */
@Composable
private fun HexField(color: Int, onColor: (Int) -> Unit) {
    val shown = hexOf(color)
    var text by remember(shown) { mutableStateOf(shown) }
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.color_hex)
    fun commit() { parseHex(text)?.let { if (it != color) onColor(it) }; text = hexOf(parseHex(text) ?: color) }
    // The padding is inside the field (decorationBox), so the whole 48 dp box is the field's touch target, not only its line of text.
    BasicTextField(text, { new -> text = new.filter { it == '#' || it.isLetterOrDigit() }.take(7) },
        Modifier.widthIn(min = 132.dp).heightIn(min = FolioTouch.MIN.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .12f))
            .testTag("color-hex").semantics { contentDescription = label }
            .onFocusChanged { if (!it.isFocused && text != shown) commit() },
        decorationBox = { field -> Box(Modifier.heightIn(min = FolioTouch.MIN.dp).padding(horizontal = FolioSpace.MEDIUM.dp), contentAlignment = Alignment.CenterStart) { field() } },
        textStyle = TextStyle(color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace),
        singleLine = true, cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }))
}
