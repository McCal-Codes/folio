package com.mccal.folio

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * The motion of a Flipbook preview, as pure functions so it can be held to numbers ([DYN-20]).
 *
 * Two stand-in pages turn through one page of travel and come back, the way a swipe forward and a swipe back would, but
 * slowly: a raised cosine, which has no speed at either end, so the loop eases back instead of jumping. It never
 * changes brightness or colour, only where a page is, and its fastest moment is a page in under two seconds.
 */
internal object PagePreview {
    /**
     * One trip there and back. A real swipe takes a third of a second; this is slow enough to read what the effect does, and
     * for the icons sliding past any one spot to stay under the three light-dark flashes a second WCAG 2.3.1 allows.
     */
    const val PERIOD_MS = 10_000L

    /** The preview's clock when it is still: a quarter of the way round, so the pages are halfway through the turn. */
    const val STILL_CLOCK_MS = PERIOD_MS / 4

    /** How far the pages have travelled at [clockMs], 0 to 1 pages: 0 and 1 are settled, and the speed is 0 at both. */
    fun offset(clockMs: Long): Float {
        val turn = (clockMs.mod(PERIOD_MS)).toDouble() / PERIOD_MS
        return ((1.0 - cos(2.0 * PI * turn)) / 2.0).toFloat()
    }

    /** Where each of the two pages sits relative to the viewport, in page widths: what Home's pager would report. */
    fun position(page: Int, offset: Float): Float = page - offset

    /** Whether a preview starts moving by itself. With Reduce Motion on it does not: it shows [STILL_CLOCK_MS] and a play control. */
    fun startsPlaying(reduceMotion: Boolean): Boolean = !reduceMotion

    /** The longest a frame may advance the clock, so a stalled frame never jumps the pages. */
    const val MAX_STEP_MS = 50L
}

/**
 * What an effect does to a Home page, drawn live: two stand-in pages (not the person's Home) moved through
 * [applyPageEffect] with [spec], the same function Home's pager draws with. A built-in effect passes its own
 * [PageEffect.spec] and a packaged one its [PackagedPageEffect.spec], so a row can't show something Home won't do.
 *
 * Nothing runs unless [playing] is true and the preview is on screen: the clock is a frame loop that only exists then.
 * Cheap on purpose: no clip but the preview's own, no alpha, no shadow, nothing offscreen, like the effects themselves.
 */
@Composable
internal fun PageEffectPreview(spec: PageEffectSpec, playing: Boolean, modifier: Modifier = Modifier) {
    val clock = remember { mutableLongStateOf(PagePreview.STILL_CLOCK_MS) }
    var onScreen by remember { mutableStateOf(true) }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val running = playing && onScreen
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withInfiniteAnimationFrameMillis { it }
        while (true) {
            val now = withInfiniteAnimationFrameMillis { it }
            clock.longValue += (now - last).coerceIn(0L, PagePreview.MAX_STEP_MS)
            last = now
        }
    }
    val accent = LocalAccent.current.ink
    BoxWithConstraints(
        modifier.size(PREVIEW_WIDTH.dp, PREVIEW_HEIGHT.dp).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
            .background(Color.Black.copy(alpha = .35f))
            .onGloballyPositioned { c -> onScreen = c.isAttached && c.boundsInWindow().let { it.bottom > 0f && it.top < windowHeight } }
            // The row's name says what it is; the picture repeats it.
            .clearAndSetSemantics { },
    ) {
        val widthPx = constraints.maxWidth
        for (page in 0..1) {
            Canvas(
                Modifier.fillMaxSize()
                    .offset { IntOffset((PagePreview.position(page, PagePreview.offset(clock.longValue)) * widthPx).roundToInt(), 0) }
                    .graphicsLayer {
                        applyPageEffect(spec, PagePreview.position(page, PagePreview.offset(clock.longValue)), size.width, size.height, size.width)
                    },
            ) { drawStandInPage(if (page == 0) accent else Color.White.copy(alpha = .4f)) }
        }
    }
}

/** A page of app icons, drawn as plain tiles: enough to see a page turn, and nothing of the person's own Home. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStandInPage(tile: Color) {
    drawRect(Color.White.copy(alpha = .1f))
    val columns = 3
    val rows = 5
    val gap = size.width * .08f
    val side = (size.width - gap * (columns + 1)) / columns
    val top = (size.height - (side * rows + gap * (rows - 1))) / 2f
    for (row in 0 until rows) for (column in 0 until columns) {
        drawRoundRect(
            tile.copy(alpha = if (row == rows - 1) .6f else 1f),
            Offset(gap + column * (side + gap), top + row * (side + gap)), Size(side, side), CornerRadius(side * .28f),
        )
    }
}

/** A phone's shape, about the cover window's 475 by 751 dp: tall enough to see a page turn, narrow enough to sit beside a name. */
private const val PREVIEW_WIDTH = 64
private const val PREVIEW_HEIGHT = 100
