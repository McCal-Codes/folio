package com.mccal.folio

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * How StandBy moves. Everything here plays once, when something happened: a minute went by, a notification came, the light went on.
 * Nothing repeats (loops belong to [standByPulse]), and under Reduce Motion things are simply in their new place.
 */

/** Whether the digits may move as the minute changes: by day on StandBy 2's face, the way the Flip clock turns its cards. Not on the dim clock. */
@Composable
internal fun standByDigitsMove(night: Boolean): Boolean = !night && !LocalReduceMotion.current && !LocalStandByDim.current && LocalStandByNews.current != null

/**
 * A clock's digits. When the text changes, the characters that are different give way to the new ones and the rest stay where they are:
 * the new one [rolls] in from below, or takes its place where it stands. The text is laid out as one, so nothing about its looks or its
 * size depends on this, and a screen reader hears the time and not single digits.
 */
@Composable
internal fun StandByDigits(text: String, color: Color, fontSize: TextUnit, fontWeight: FontWeight, moves: Boolean, modifier: Modifier = Modifier, rolls: Boolean = true,
    lineHeight: TextUnit = TextUnit.Unspecified, letterSpacing: TextUnit = TextUnit.Unspecified, textAlign: TextAlign? = null, style: TextStyle = LocalTextStyle.current) {
    val drawn = remember { DrawnDigits() }
    val turn = remember(text) { Animatable(if (moves && drawn.now != null) 0f else 1f) }
    LaunchedEffect(turn) {
        if (turn.value < 1f) turn.animateTo(1f, FolioMotion.spring(FolioMotion.Glide))
        drawn.before = null
    }
    Text(text, modifier.drawWithContent {
        val old = drawn.before
        val new = drawn.now
        if (old == null || new == null || turn.value >= 1f) drawContent() else turnDigits(old, new, turn.value, color, rolls)
    }, color = color, fontSize = fontSize, fontWeight = fontWeight, lineHeight = lineHeight, letterSpacing = letterSpacing, textAlign = textAlign, style = style,
        onTextLayout = { drawn.laidOut(it) })
}

/** The digits as they were last laid out, and the ones they are taking the place of. */
@Stable
private class DrawnDigits {
    var now: TextLayoutResult? = null
        private set
    var before by mutableStateOf<TextLayoutResult?>(null)

    fun laidOut(next: TextLayoutResult) {
        now?.let { if (it.layoutInput.text.text != next.layoutInput.text.text) before = it }
        now = next
    }
}

/** How far through the old digit is gone, and where the new one starts to show: they overlap, so the place never looks empty. */
private const val OLD_GONE = .6f
private const val NEW_FROM = .15f
/** How far a digit travels, as a share of its size. */
private const val DIGIT_TRAVEL = .4f

private fun DrawScope.turnDigits(old: TextLayoutResult, new: TextLayoutResult, progress: Float, color: Color, rolls: Boolean) {
    val travel = if (rolls) new.layoutInput.style.fontSize.toPx() * DIGIT_TRAVEL else 0f
    // The glow around a digit comes and goes with it, or the two of them would light the place up.
    fun DrawScope.digits(of: TextLayoutResult, there: Float, at: Offset) = drawText(of, color.copy(alpha = color.alpha * there), at,
        shadow = of.layoutInput.style.shadow?.let { it.copy(color = it.color.copy(alpha = it.color.alpha * there)) })
    val text = new.layoutInput.text.text
    // 9:59 to 10:00 has nothing to compare one by one, so it changes as a whole.
    val changed = old.layoutInput.text.text.takeIf { it.length == text.length }?.let { changedDigits(it, text) }
    // A digit that stays in its place gives all of it to the next one; what moves, or is another length, is gone sooner.
    val swaps = !rolls && changed != null
    val leaves = (1f - progress / if (swaps) 1f else OLD_GONE).coerceIn(0f, 1f)
    val comes = (if (swaps) progress else (progress - NEW_FROM) / (1f - NEW_FROM)).coerceIn(0f, 1f)
    if (changed == null) {
        digits(old, leaves, Offset((size.width - old.size.width) / 2f, -travel * progress))
        digits(new, comes, Offset(0f, travel * (1f - progress)))
        return
    }
    // A glow reaches past the first and the last of them.
    var from = -size.width
    text.indices.forEach { i ->
        val place = new.getBoundingBox(i)
        val until = if (i == text.lastIndex) size.width * 2f else place.right
        // Up and down there is no edge to be cut at: what leaves has faded before it gets anywhere.
        clipRect(from, -size.height, until, size.height * 2f) {
            if (!changed[i]) drawText(new, color)
            else {
                digits(old, leaves, Offset(place.center.x - old.getBoundingBox(i).center.x, -travel * progress))
                digits(new, comes, Offset(0f, travel * (1f - progress)))
            }
        }
        from = until
    }
}

/** What has happened since StandBy came up, so that only what is new moves. One for each face. */
@Stable
internal class StandByNews {
    /** The hands have gone to the time once. */
    var handsSet = false
    private var settled = false
    private val marks = mutableSetOf<Any>()

    fun isNew(mark: Any) = settled && mark !in marks

    /** [shown] is what is waiting now. What was there when StandBy came up was never new. */
    fun settle(shown: Collection<Any>) {
        marks.retainAll(shown.toSet())
        if (!settled) { marks.addAll(shown); settled = true }
    }

    fun seen(mark: Any) { marks.add(mark) }
}

/** Null where nothing is news and nothing moves: in the first StandBy, the settings' preview and the editor's samples. */
internal val LocalStandByNews = staticCompositionLocalOf<StandByNews?> { null }

/** One mark in a row of them, with half of [gap] on either side. A [mark] that wasn't there before grows into place and the others make room. */
@Composable
internal fun NewMark(mark: Any, gap: Dp, content: @Composable () -> Unit) {
    val news = LocalStandByNews.current
    val reduceMotion = LocalReduceMotion.current
    val there = remember { Animatable(if (news?.isNew(mark) == true && !reduceMotion) 0f else 1f) }
    LaunchedEffect(Unit) {
        news?.seen(mark)
        if (there.value < 1f) there.animateTo(1f, FolioMotion.spring(FolioMotion.Appear))
    }
    Box(Modifier.layout { measurable, constraints ->
        val mine = measurable.measure(constraints)
        val room = ((mine.width + gap.toPx()) * there.value.coerceIn(0f, 1f)).roundToInt()
        layout(room, mine.height) {
            mine.placeWithLayer((room - mine.width) / 2, 0) { scaleX = there.value; scaleY = there.value; alpha = there.value.coerceIn(0f, 1f) }
        }
    }) { content() }
}

/** How much of the way from twelve o'clock to the time the hands have gone: they swing there once, when StandBy comes up. */
@Composable
internal fun rememberHandsSwing(night: Boolean): () -> Float {
    val news = LocalStandByNews.current
    val moves = standByDigitsMove(night)
    val swing = remember { Animatable(if (news != null && !news.handsSet && moves) 0f else 1f) }
    LaunchedEffect(Unit) {
        news?.handsSet = true
        if (swing.value < 1f) swing.animateTo(1f, FolioMotion.spring(FolioMotion.Glide))
    }
    return { swing.value }
}

/** Where a hand that belongs at [angle] is after [share] of its way from twelve, going the shorter way round. */
internal fun handOnItsWay(angle: Float, share: Float): Float {
    if (share == 1f) return angle
    val turn = angle % 360f
    return (if (turn > 180f) turn - 360f else turn) * share
}

/**
 * The clock on its way between the face and the dim clock, while [share] goes from 0 (the face) to 1 (dim). First the dim clock takes the
 * face's place, at the same size and as bold, so nothing seems to happen. Then that one clock moves to its own place and gets thinner,
 * the cards fade before it passes them, and what stands under it comes last. Waking up is the same the other way round.
 */
@Stable
internal class ClockMorph(private val share: () -> Float) {
    private var face by mutableStateOf<Rect?>(null)
    private var dim by mutableStateOf<Rect?>(null)

    private fun part(from: Float, to: Float) = ((share() - from) / (to - from)).coerceIn(0f, 1f)
    /** How far the clock has come from the face's place to the dim one's, and from as bold as it is there to thin. */
    val moved: Float get() = part(SWAPPED, 1f)
    /** How much there is to see of the face, of its clock on top of that, of the dim clock, and of what stands under it. The dim clock is there
     * before the other goes, or both would be darker for a moment. */
    val faceShown: Float get() = 1f - part(0f, CARDS_GONE)
    val faceClockShown: Float get() = 1f - part(OVER_IT, SWAPPED)
    val dimShown: Float get() = part(0f, OVER_IT)
    val factsShown: Float get() = part(CARDS_GONE, 1f)

    /** The clock's own place on this side and where it has to be drawn now, or null to leave it alone. */
    fun place(onDim: Boolean): Pair<Rect, Rect>? {
        if (share() <= 0f || share() >= 1f) return null
        val from = face ?: return null
        val to = dim ?: return null
        return (if (onDim) to else from) to lerp(from, to, moved)
    }

    fun at(onDim: Boolean, bounds: Rect) { if (!bounds.isEmpty) { if (onDim) dim = bounds else face = bounds } }

    private companion object {
        const val OVER_IT = .1f
        const val SWAPPED = .2f
        const val CARDS_GONE = .6f
    }
}

/** Null when the clock stays where it is: there is no dim clock, or Reduce Motion is on. */
internal val LocalClockMorph = staticCompositionLocalOf<ClockMorph?> { null }

/** Holds the clock, on its face or on the dim one ([onDim]), and draws it where [LocalClockMorph] has it. */
@Composable
internal fun MorphingClock(onDim: Boolean, content: @Composable () -> Unit) {
    val morph = LocalClockMorph.current
    // Its place is read outside of what moves it, or moving it would change where it is said to belong.
    Box(if (morph == null) Modifier else Modifier.onGloballyPositioned { morph.at(onDim, Rect(it.positionInWindow(), it.size.toSize())) }) {
        Box(if (morph == null) Modifier else Modifier.graphicsLayer {
            if (!onDim) alpha = morph.faceClockShown
            val (own, now) = morph.place(onDim) ?: return@graphicsLayer
            translationX = now.center.x - own.center.x
            translationY = now.center.y - own.center.y
            // By height: the date under the clock can be wider on one side than on the other.
            val scale = now.height / own.height
            scaleX = scale
            scaleY = scale
        }) { content() }
    }
}

/** [usual], or on the dim clock thin strokes: on its way there it loses its weight a step at a time, as fonts have them. */
@Composable
internal fun clockWeight(usual: FontWeight): FontWeight {
    val thin = FontWeight.Light.weight
    if (!LocalStandByDim.current || usual.weight <= thin) return usual
    val morph = LocalClockMorph.current ?: return FontWeight.Light
    val weight by remember(morph, usual) { derivedStateOf { ((usual.weight + (thin - usual.weight) * morph.moved) / 100f).roundToInt() * 100 } }
    return FontWeight(weight)
}

/** How thick the lines of a dial are drawn, as a share of what they are on the face. Read it while drawing. */
@Composable
internal fun dialLine(): () -> Float {
    if (!LocalStandByDim.current) return { 1f }
    val morph = LocalClockMorph.current ?: return { DIM_LINE }
    return { 1f + (DIM_LINE - 1f) * morph.moved }
}
private const val DIM_LINE = .55f

/** How soft the edge of the opening light is, as a share of the screen. */
private const val LIGHT_EDGE = .25f

/**
 * [color] spreading from the fold at [fold] (0 to 1 across the screen, left to right when [vertical]) to the edges, [open] of the way.
 * Its edge is soft, and at 1 it is the whole screen in one even color.
 */
internal fun DrawScope.lightFromFold(color: Color, open: Float, fold: Float, vertical: Boolean) {
    if (open >= 1f) return drawRect(color)
    if (open <= 0f) return
    val length = if (vertical) size.width else size.height
    val middle = fold * length
    val reach = open * (max(fold, 1f - fold) + LIGHT_EDGE)
    val solid = ((reach - LIGHT_EDGE) / reach).coerceIn(0f, 1f)
    val stops = arrayOf(0f to color, solid to color, 1f to color.copy(alpha = 0f))
    for (side in listOf(-1f, 1f)) {
        val end = middle + side * reach * length
        val brush = if (vertical) Brush.horizontalGradient(*stops, startX = middle, endX = end) else Brush.verticalGradient(*stops, startY = middle, endY = end)
        val start = if (side < 0f) 0f else middle
        val long = abs((if (side < 0f) 0f else length) - middle)
        if (vertical) drawRect(brush, Offset(start, 0f), Size(long, size.height)) else drawRect(brush, Offset(0f, start), Size(size.width, long))
    }
}
