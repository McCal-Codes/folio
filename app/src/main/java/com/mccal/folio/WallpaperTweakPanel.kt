package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** How long the sliders rest before the full-screen copy is drawn, so a moving slider only ever pays for the quick one. */
internal const val TWEAK_SETTLE_MS = 180L

/**
 * Room the panel takes under Home in the preview at the normal text size: 4 dp of padding above and below, the 44 dp part row, three
 * 48 dp slider rows (the slider's own touch height) and the 44 dp swatch row. The preview measures the real panel and uses that; this
 * is only the first frame's guess, before it has been measured.
 */
internal const val WALLPAPER_TWEAK_PANEL_DP = 240

/** On a wide screen the panel is a column at the side of Home, this wide at most, so Home keeps the rest. */
internal const val WALLPAPER_TWEAK_SIDE_MAX_WIDTH_DP = 360

/** On a wide screen the panel stays a comfortable width instead of stretching its sliders across the whole display. */
internal const val WALLPAPER_TWEAK_PANEL_MAX_WIDTH_DP = 520

/**
 * Hue, saturation and lightness for a piece Folio drew, for everything at once or for the sky, the hills or the glow.
 *
 * Stateless apart from which part is selected: the colors live in the controller ([LauncherBackgroundController.pendingTweaks])
 * and every move goes up as a whole new [WallpaperTweaks], so the picture and the sliders cannot disagree. Set is what keeps
 * them (the same rule as every other wallpaper change), and Cancel leaves the piece as it was.
 */
@Composable
internal fun WallpaperTweakPanel(tweaks: () -> WallpaperTweaks, onTweaks: (WallpaperTweaks) -> Unit, modifier: Modifier = Modifier,
    maxWidth: Int = WALLPAPER_TWEAK_PANEL_MAX_WIDTH_DP) {
    var part by remember { mutableStateOf(TweakPart.ALL) }
    // Read here, not by the caller, so a moving slider redraws this panel and not the screen around it.
    val tweaks = tweaks()
    val tweak = tweaks[part]
    // Rows bring their own 44 to 48 dp touch height, so the panel needs only a little padding and no gaps between them.
    Column(
        modifier.widthIn(max = maxWidth.dp).fillMaxWidth().clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(Color.Black.copy(alpha = .6f))
            .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.TINY.dp).testTag("wallpaper-tweak-panel"),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            listOf(
                TweakPart.ALL to R.string.wallpaper_tweak_everything, TweakPart.SKY to R.string.wallpaper_tweak_sky,
                TweakPart.HILLS to R.string.wallpaper_tweak_hills, TweakPart.GLOW to R.string.wallpaper_tweak_glow,
            ).forEach { (p, label) ->
                val selected = p == part
                val text = stringResource(label)
                // A longer name gets a wider pill, so "Everything" is not cut off on the narrow cover screen. The pill is drawn 36 dp
                // tall inside a 44 dp touch area.
                Box(
                    Modifier.weight(text.length.coerceIn(4, 12).toFloat()).defaultMinSize(minHeight = FolioTouch.MIN.dp)
                        .selectable(selected, role = Role.Tab) { part = p }.testTag("wallpaper-tweak-part-${p.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp).clip(RoundedCornerShape(50))
                            .background(selectColor(selected, LocalAccent.current.fill, Color.White.copy(alpha = .16f)).value),
                        contentAlignment = Alignment.Center,
                    ) { Text(text, color = Color.White, fontSize = FolioType.FOOTNOTE.sp, maxLines = 1) }
                }
            }
        }
        TweakSlider(stringResource(R.string.wallpaper_tweak_hue), tweak.hue, -180f..180f, "°", "hue") { onTweaks(tweaks.with(part, tweak.copy(hue = it))) }
        TweakSlider(stringResource(R.string.wallpaper_tweak_saturation), tweak.saturation, -100f..100f, "", "saturation") { onTweaks(tweaks.with(part, tweak.copy(saturation = it))) }
        TweakSlider(stringResource(R.string.wallpaper_tweak_lightness), tweak.lightness, -100f..100f, "", "lightness") { onTweaks(tweaks.with(part, tweak.copy(lightness = it))) }
        // The five dots, then Reset colors: beside them when the row holds both (the bottom panel), otherwise on its own line under
        // them at the end side (the side panel, or a long translation). A dot is never squeezed to make room.
        androidx.compose.ui.layout.Layout(
            content = {
                PRESETS.forEach { preset ->
                    val name = stringResource(preset.name)
                    // A 32 dp dot in a 44 dp touch area.
                    Box(
                        Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).semantics { contentDescription = name; role = Role.Button }
                            .clickable { onTweaks(WallpaperTweaks(all = preset.tweak)) }.testTag("wallpaper-tweak-preset-${preset.tag}"),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(32.dp).clip(CircleShape).background(preset.dot)) }
                }
                // Centered in a 44 dp tall box, so the label sits on the dots' center line.
                Box(
                    Modifier.defaultMinSize(minHeight = FolioTouch.MIN.dp).clickable(role = Role.Button) { onTweaks(WallpaperTweaks.NONE) }
                        .padding(horizontal = FolioSpace.SMALL.dp).testTag("wallpaper-tweak-reset"),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.wallpaper_tweak_reset), color = LocalAccent.current.ink, fontSize = FolioType.FOOTNOTE.sp, maxLines = 1) }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val dots = measurables.dropLast(1).map { it.measure(loose) }
            val reset = measurables.last().measure(loose)
            val gap = FolioSpace.TINY.dp.roundToPx()
            val dotsWidth = dots.sumOf { it.width } + gap * (dots.size - 1).coerceAtLeast(0)
            val oneRow = presetRowFits(dotsWidth, reset.width, FolioSpace.SMALL.dp.roundToPx(), constraints.maxWidth)
            val dotsHeight = dots.maxOfOrNull { it.height } ?: 0
            val rowHeight = if (oneRow) maxOf(dotsHeight, reset.height) else dotsHeight
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(dotsWidth, reset.width)
            layout(width, if (oneRow) rowHeight else rowHeight + reset.height) {
                var x = 0
                dots.forEach { it.placeRelative(x, (rowHeight - it.height) / 2); x += it.width + gap }
                if (oneRow) reset.placeRelative(width - reset.width, (rowHeight - reset.height) / 2)
                else reset.placeRelative(width - reset.width, rowHeight)
            }
        }
    }
}

/** Whether Reset colors fits beside the preset dots ([dotsWidth] wide with their gaps) and [gap] in a row [maxWidth] wide. */
internal fun presetRowFits(dotsWidth: Int, resetWidth: Int, gap: Int, maxWidth: Int) = dotsWidth + gap + resetWidth <= maxWidth

@Composable
private fun TweakSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, tag: String, onValue: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, maxLines = 1, modifier = Modifier.width(88.dp))
        IosSlider(value, { onValue(it.roundToInt().toFloat()) }, range, label, Modifier.weight(1f).testTag("wallpaper-tweak-$tag"))
        // A fixed width and even-width digits, so the slider does not move as the number grows or loses its minus sign.
        Text("${value.roundToInt()}$unit", color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp, maxLines = 1, softWrap = false,
            textAlign = TextAlign.End, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(48.dp))
    }
}

/** A starting point: a change to everything, with the color it tends toward as the dot. Teal is no change at all. */
private class TweakPreset(val tag: String, val name: Int, val tweak: ColorTweak) {
    /** The pieces' own mid-sky teal moved by this change, so the dot is the color the change really gives, not a second guess at it. */
    val dot: Color = tweakedRgb(PRESET_BASE_RGB, tweak).let { Color(it[0], it[1], it[2]) }
}

/** Mid-sky teal of Moon Hills, the color each preset dot starts from. Six digits, so it is a shade and not a stored ARGB. */
private const val PRESET_BASE_RGB = 0x2A6A70

private val PRESETS = listOf(
    TweakPreset("teal", R.string.wallpaper_tweak_preset_teal, ColorTweak()),
    TweakPreset("violet", R.string.wallpaper_tweak_preset_violet, ColorTweak(hue = 95f)),
    TweakPreset("rose", R.string.wallpaper_tweak_preset_rose, ColorTweak(hue = 150f, saturation = 10f)),
    TweakPreset("amber", R.string.wallpaper_tweak_preset_amber, ColorTweak(hue = -140f, lightness = 5f)),
    TweakPreset("slate", R.string.wallpaper_tweak_preset_slate, ColorTweak(saturation = -80f)),
)
