package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/** The live Calendar and Clock icons are drawn as big as the app's own icon looks (#811). */
class LiveIconInsetTest {
    private val size = 100

    /** A size x size icon whose visible part is the square from [from] to [to] (exclusive), opaque white inside. */
    private fun icon(from: Int, to: Int = size - from) = IntArray(size * size) { i ->
        val x = i % size; val y = i / size
        if (x in from until to && y in from until to) 0xFFFFFFFF.toInt() else 0
    }

    @Test fun anIconDrawnEdgeToEdgeGetsNoInset() = assertEquals(0f, visibleInsetOf(icon(0), size, size), 1e-6f)

    @Test fun samsungsMarginIsMatched() = assertEquals(.04f, visibleInsetOf(icon(4), size, size), 1e-6f)

    @Test fun theSideWithTheLeastMarginCounts() {
        // A wide icon: 2 px at the sides, 10 at top and bottom. The live icon fills the same width.
        val pixels = IntArray(size * size) { i -> val x = i % size; val y = i / size
            if (x in 2 until 98 && y in 10 until 90) 0xFF000000.toInt() else 0 }
        assertEquals(.02f, visibleInsetOf(pixels, size, size), 1e-6f)
    }

    @Test fun aFaintEdgeDoesNotCount() {
        // Antialiasing and soft shadows at 10% alpha sit outside what a person sees as the icon.
        val pixels = icon(5).also { p -> for (x in 0 until size) p[x] = 0x18000000 }
        assertEquals(.05f, visibleInsetOf(pixels, size, size), 1e-6f)
    }

    @Test fun aSmallIconCannotShrinkTheLiveOne() = assertEquals(LIVE_ICON_MAX_INSET, visibleInsetOf(icon(30), size, size), 1e-6f)

    @Test fun anEmptyOrBrokenIconKeepsTheOldInset() {
        assertEquals(LIVE_ICON_INSET, visibleInsetOf(IntArray(size * size), size, size), 1e-6f)
        assertEquals(LIVE_ICON_INSET, visibleInsetOf(IntArray(3), size, size), 1e-6f)
        assertEquals(LIVE_ICON_INSET, visibleInsetOf(IntArray(0), 0, 0), 1e-6f)
    }
}
