package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where every dock icon is while a finger slides along the dock: its [scale], how far it has moved along the dock ([shift]), and how much
 * longer the dock is at its start and end ([before], [after]). It is largest at [over], measured on the dock at rest. All in px.
 */
internal class DockSwell(val scale: FloatArray, val shift: FloatArray, val before: Float, val after: Float, val over: Float = 0f) {
    fun center(place: Int, pitch: Float) = (place + .5f) * pitch + shift[place]

    /** Where the spot that rests at [at] is now. */
    fun spot(at: Float, pitch: Float): Float {
        val place = (at / pitch).toInt().coerceIn(0, scale.size - 1)
        return center(place, pitch) + (at - (place + .5f) * pitch) * scale[place]
    }
}

/** How the growth is shared out: with a wider [reach], each icon takes less of it. */
private fun swellShare(reach: Float) = sin(PI.toFloat() / 4 / (reach + .5f))

/** How much the place that starts [from] px past the finger grows: most at the finger, none where the [reach] ends, with no step between. */
private fun swellOf(from: Float, pitch: Float, amount: Float, reach: Float): Float {
    val wide = pitch * (reach + .5f)
    fun along(d: Float) = sin(PI.toFloat() / 2 * d.coerceIn(-wide, wide) / wide)
    return amount * (along(from + pitch) - along(from)) / (2 * swellShare(reach))
}

/**
 * Harborline's swell with the finger at [at], the way a Mac's Dock does it: the icon under the finger grows by [amount], [reach] icons on
 * each side grow less and less, the rest move outward so none covers another, and the dock gets longer to hold them. The spot under the
 * finger stays under it.
 *
 * The dock may grow by [roomBefore] and [roomAfter] at most. Where that is not enough, the icons first close up to [minGap], and then the
 * whole swell is smaller; nothing is ever cut off.
 */
internal fun dockSwell(count: Int, at: Float, pitch: Float, icon: Float, amount: Float, reach: Float, roomBefore: Float, roomAfter: Float, minGap: Float): DockSwell {
    if (count <= 0 || amount <= 0f) return DockSwell(FloatArray(maxOf(count, 0)) { 1f }, FloatArray(maxOf(count, 0)), 0f, 0f, at)
    val before = roomBefore.coerceAtLeast(0f)
    val after = roomAfter.coerceAtLeast(0f)
    val restGap = (pitch - icon).coerceAtLeast(0f)
    val want = FloatArray(count) { swellOf(it * pitch - at, pitch, amount, reach) }
    val extra = icon * want.sum()
    val give = (count - 1) * (restGap - minOf(minGap, restGap))
    val fit = if (extra > before + after + give) (before + after + give) / extra else 1f
    val scale = FloatArray(count) { 1f + want[it] * fit }
    // What the icons close up by, shared between them. The half gap past each end icon stays as it was.
    val closer = if (count == 1) 0f else (extra * fit - before - after).coerceAtLeast(0f) / (count - 1)
    // Where each icon's middle would be if the row began at 0.
    var edge = restGap / 2
    val middle = FloatArray(count) { i -> (edge + icon * scale[i] / 2).also { edge += icon * scale[i] + restGap - closer } }
    val grown = extra * fit - closer * (count - 1)
    // The row slides so the spot the finger is on is still under it, as far as there is room.
    val place = (at / pitch).toInt().coerceIn(0, count - 1)
    val touched = middle[place] + (at - (place + .5f) * pitch) * scale[place]
    val start = (at - touched).coerceIn(-before, maxOf(-before, after - grown))
    return DockSwell(scale, FloatArray(count) { start + middle[it] - (it + .5f) * pitch }, (-start).coerceAtLeast(0f), (start + grown).coerceAtLeast(0f), at)
}

/**
 * [dockSwell] for a finger at [finger] on the screen. A dock with room on one side only pushes its icons along under the finger, so the
 * swell is then centered on the spot the finger is really on: the icon that grows most, and is named, is always the one touched.
 */
internal fun dockSwellUnder(count: Int, finger: Float, pitch: Float, icon: Float, amount: Float, reach: Float, roomBefore: Float, roomAfter: Float, minGap: Float): DockSwell {
    fun swell(at: Float) = dockSwell(count, at, pitch, icon, amount, reach, roomBefore, roomAfter, minGap)
    val first = swell(finger)
    if (count <= 0 || kotlin.math.abs(first.spot(finger, pitch) - finger) < .5f) return first
    var low = 0f
    var high = count * pitch
    repeat(12) { val middle = (low + high) / 2; if (swell(middle).spot(middle, pitch) < finger) low = middle else high = middle }
    return swell((low + high) / 2)
}

/** The closest two swollen icons may come, in dp, on a dock with no room to grow. */
internal const val DOCK_SWELL_GAP = 4

/** A finger on the dock: how far along it is ([at], px). [held] while it is there; [slid] once it has moved along rather than only pressed. */
@Stable
internal class DockSlide(private val swell: (at: Float) -> DockSwell) {
    var at by mutableFloatStateOf(0f)
    var held by mutableStateOf(false)
    var slid by mutableStateOf(false)
    /** An icon is being carried, or Home edited: no swell and no name. */
    var busy by mutableStateOf(false)
    var pitchPx by mutableFloatStateOf(1f)
    private val now: State<DockSwell> = derivedStateOf { swell(at) }
    val swollen: DockSwell get() = now.value
    /** The app under the finger, as the icons are drawn now. */
    val place: Int get() = (swollen.over / pitchPx).toInt()
}

/**
 * The swell of a dock of [count] places, [pitch] dp apart. One spring takes all of it up as the finger lands and down as it leaves, so the
 * icons keep clear of each other on the way too. Nothing recomposes as the finger moves: the swell is read while drawing.
 */
@Composable
internal fun rememberDockSlide(count: Int, pitch: Float, icon: Float, amount: Float, reach: Float, roomBefore: Float, roomAfter: Float, busy: Boolean): DockSlide {
    val density = LocalDensity.current.density
    var strength by remember { mutableStateOf<State<Float>?>(null) }
    val latest = rememberUpdatedState { at: Float ->
        dockSwellUnder(count, at, pitch * density, icon * density, amount * (strength?.value ?: 0f).coerceAtLeast(0f), reach,
            roomBefore * density, roomAfter * density, DOCK_SWELL_GAP * density)
    }
    val slide = remember { DockSlide { latest.value(it) } }
    val spring = animateFloatAsState(if (slide.held && !busy) 1f else 0f, FolioMotion.spring(FolioMotion.Control), label = "dock swell") // english-only
    SideEffect { strength = spring; slide.pitchPx = pitch * density; slide.busy = busy }
    return slide
}

/** Draws what it is on longer by as much as the dock has grown, without moving anything around it: the dock's glass. */
internal fun Modifier.dockGrown(horizontal: Boolean, swell: () -> DockSwell?): Modifier = layout { measurable, constraints ->
    val grown = swell()
    val before = (grown?.before ?: 0f).roundToInt()
    val more = before + (grown?.after ?: 0f).roundToInt()
    val (width, height) = constraints.maxWidth to constraints.maxHeight
    val glass = measurable.measure(Constraints.fixed(width + if (horizontal) more else 0, height + if (horizontal) 0 else more))
    layout(width, height) { if (horizontal) glass.place(-before, 0) else glass.place(0, -before) }
}

/**
 * The name of the app under a sliding finger, beside its icon on the side the icons grow to, as on a Mac. It is drawn by the dock's own
 * box, so the list of icons can't cut it off. [thickness] is how deep the dock is, in dp. It says nothing: TalkBack reads the icons.
 */
@Composable
internal fun DockNameBubble(slide: DockSlide, names: List<String?>, icon: Float, thickness: Float, horizontal: Boolean, leftHanded: Boolean) {
    val place by remember(slide) { derivedStateOf { if (slide.held && slide.slid && !slide.busy) slide.place else null } }
    DockName(place?.let { at -> names.getOrNull(at)?.let { at to it } }, { slide.swollen }, { slide.pitchPx }, icon, thickness, horizontal, leftHanded)
}

@Composable
private fun DockName(now: Pair<Int, String>?, swell: () -> DockSwell, pitchPx: () -> Float, icon: Float, thickness: Float, horizontal: Boolean, leftHanded: Boolean) {
    // The last name stays where it was while the bubble fades out.
    var last by remember { mutableStateOf<Pair<Int, String>?>(null) }
    SideEffect { if (now != null) last = now }
    val visible = animateFloatAsState(if (now != null) 1f else 0f, FolioMotion.fade(LocalReduceMotion.current), label = "dock name") // english-only
    val gone by remember { derivedStateOf { visible.value <= 0f } }
    val (row, text) = now ?: last?.takeIf { !gone } ?: return
    Text(text, Modifier.layout { measurable, _ ->
        val bubble = measurable.measure(Constraints(maxWidth = NAME_MAX_DP.dp.roundToPx()))
        val grown = swell()
        val at = if (row !in grown.scale.indices) 0f else FolioSpace.SMALL.dp.toPx() + grown.center(row, pitchPx())
        val past = if (row !in grown.scale.indices) 0f else (icon * grown.scale[row] - (thickness + icon) / 2).coerceAtLeast(0f)
        val clear = (past + FolioSpace.SMALL + NAME_TAIL_DP).dp.roundToPx()
        layout(0, 0) {
            if (horizontal) bubble.place((at - bubble.width / 2f).roundToInt(), -bubble.height - clear)
            else bubble.place(if (leftHanded) thickness.dp.roundToPx() + clear else -bubble.width - clear, (at - bubble.height / 2f).roundToInt())
        }
    }.graphicsLayer { alpha = visible.value }.drawBehind {
        drawRoundRect(Color.White, cornerRadius = CornerRadius(minOf(size.height / 2, FolioRadius.CARD.dp.toPx())))
        // The tail points at the icon.
        val tail = NAME_TAIL_DP.dp.toPx()
        drawPath(Path().apply {
            if (horizontal) { moveTo(size.width / 2 - tail, size.height - 1); lineTo(size.width / 2 + tail, size.height - 1); lineTo(size.width / 2, size.height + tail) }
            else {
                val edge = if (leftHanded) 1f else size.width - 1
                moveTo(edge, size.height / 2 - tail); lineTo(edge, size.height / 2 + tail); lineTo(if (leftHanded) -tail else size.width + tail, size.height / 2)
            }
            close()
        }, Color.White)
    }.padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SNUG.dp).testTag("dock-name").clearAndSetSemantics { },
        color = Color.Black, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private const val NAME_TAIL_DP = 6
private const val NAME_MAX_DP = 200

/**
 * Harborline's page: this phone with the dock's own apps in it, swollen as set, and a dotted line of the swell. A finger slides along it
 * as it would on Home; it never moves by itself.
 */
@Composable
internal fun DockSwellPreview(apps: List<AppEntry>, amount: Float, reach: Float, names: Boolean, wallpaper: Bitmap? = null) {
    PhonePicture(Modifier.fillMaxSize().testTag("dock-swell-preview"), wallpaper) {
        if (apps.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = FolioSpace.MEDIUM.dp)) {
            val count = apps.size
            // The dock at its longest fits across the screen, and the icon, its name and the line fit above each other.
            val across = (maxWidth.value - 2 * FolioSpace.SMALL) / (count + amount / swellShare(reach))
            val tall = maxHeight.value - 2 * FolioSpace.MEDIUM
            val withLine = (tall - NAME_ROOM_DP - FolioSpace.SMALL) / (1 + 2 * amount) / PREVIEW_ICON
            // Kept small at the top of the page, there is only room for the icons.
            val roomy = withLine >= 18f
            val pitch = minOf(across, if (roomy) withLine else tall / (1 + amount) / PREVIEW_ICON, 52f).coerceAtLeast(10f)
            val icon = pitch * PREVIEW_ICON
            val bar = pitch * count + 2 * FolioSpace.SMALL
            val thick = icon + 2 * FolioSpace.SNUG
            val room = ((maxWidth.value - bar) / 2).coerceAtLeast(0f)
            // The finger, in places, so it stays over the same app when a slider changes the size of the drawing.
            var over by remember(count) { mutableFloatStateOf(count / 2 + .5f) }
            val density = LocalDensity.current.density
            val pitchPx = pitch * density
            fun swell() = dockSwell(count, over * pitchPx, pitchPx, icon * density, amount, reach, room * density, room * density, DOCK_SWELL_GAP * density)
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = FolioSpace.MEDIUM.dp).width(bar.dp).height(thick.dp)
                .pointerInput(count, pitchPx) {
                    fun follow(x: Float) { over = ((x - FolioSpace.SMALL.dp.toPx()) / pitchPx).coerceIn(0f, count - .01f) }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        follow(down.position.x)
                        horizontalDrag(down.id) { it.consume(); follow(it.position.x) }
                    }
                }) {
                Box(Modifier.matchParentSize().dockGrown(true) { swell() }.background(Color.White.copy(alpha = .22f), RoundedCornerShape((thick / 3).dp)))
                if (roomy) Canvas(Modifier.matchParentSize()) {
                    // The swell itself: a dot every few dp along the dock, higher where an icon there would be larger.
                    val grown = swell()
                    val from = FolioSpace.SMALL.dp.toPx()
                    val base = -(icon * amount + if (names) NAME_ROOM_DP else FolioSpace.SMALL).dp.toPx()
                    var x = from - grown.before
                    while (x <= from + count * pitchPx + grown.after) {
                        val up = swellOf(x - from - over * pitchPx - pitchPx / 2, pitchPx, amount, reach)
                        drawCircle(FolioColors.Blue, 1.2.dp.toPx(), Offset(x, base - up * icon.dp.toPx()))
                        x += 5.dp.toPx()
                    }
                }
                apps.forEachIndexed { i, app ->
                    AppIcon(app, null, Modifier.align(Alignment.CenterStart).offset(x = (FolioSpace.SMALL + i * pitch + (pitch - icon) / 2).dp).size(icon.dp)
                        .graphicsLayer {
                            val grown = swell()
                            scaleX = grown.scale[i]; scaleY = grown.scale[i]; translationX = grown.shift[i]
                            transformOrigin = TransformOrigin(.5f, 1f)
                        }, shape = RoundedCornerShape((icon * .25f).dp), badge = false)
                }
                if (names && roomy) DockName(over.toInt().let { at -> apps.getOrNull(at)?.let { at to it.label } }, { swell() }, { pitchPx }, icon, thick, horizontal = true, leftHanded = false)
            }
        }
    }
}

/** The drawn icons' share of their places, and the height the name and the space around it take. */
private const val PREVIEW_ICON = .84f
private const val NAME_ROOM_DP = 42
