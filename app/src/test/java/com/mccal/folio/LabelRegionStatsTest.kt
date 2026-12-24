package com.mccal.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LabelRegionStatsTest {
    /** A 400 by 800 picture, white over the top half and black under it. */
    private fun twoTone(): Bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(Color.BLACK)
        c.drawRect(0f, 0f, 400f, 400f, Paint().apply { color = Color.WHITE })
    }

    /** What the stats were before the copy-free sampling: a full-size crop, then a scaled copy. */
    private fun reference(bitmap: Bitmap, boxes: List<Rect>, aspect: Float): List<RegionStats> {
        val crop = centerCropRect(bitmap.width, bitmap.height, aspect)
        val visible = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
        val small = Bitmap.createScaledBitmap(visible, 144, 256, true)
        val pixels = IntArray(144 * 256).also { small.getPixels(it, 0, 144, 0, 0, 144, 256) }
        return boxes.map { b ->
            val x0 = (b.left * 144).toInt().coerceIn(0, 143); val x1 = (b.right * 144).toInt().coerceIn(x0 + 1, 144)
            val y0 = (b.top * 256).toInt().coerceIn(0, 255); val y1 = (b.bottom * 256).toInt().coerceIn(y0 + 1, 256)
            pixelRegionStats(pixels, 144, x0, y0, x1, y1)
        }
    }

    @Test fun aTwoToneBitmapKeepsItsStats() {
        val photo = twoTone()
        val boxes = listOf(Rect(.1f, .1f, .5f, .2f), Rect(.1f, .8f, .5f, .9f))
        val stats = labelRegionStats(photo, boxes, 9f / 16f)
        assertEquals(1f, stats[0].mean, .01f)
        assertEquals(1f, stats[0].p15, .01f)
        assertEquals(0f, stats[1].mean, .01f)
        assertEquals(0f, stats[1].p85, .01f)
        val expected = reference(photo, boxes, 9f / 16f)
        stats.zip(expected).forEach { (a, e) ->
            assertEquals(e.mean, a.mean, .005f); assertEquals(e.p15, a.p15, .005f); assertEquals(e.p85, a.p85, .005f)
            assertEquals(e.r, a.r, 1f); assertEquals(e.g, a.g, 1f); assertEquals(e.b, a.b, 1f)
        }
    }

    @Test fun theSharedBufferGivesTheSameAnswerTwice() {
        val photo = twoTone()
        val boxes = listOf(Rect(.2f, .3f, .6f, .4f))
        assertEquals(labelRegionStats(photo, boxes, .5f), labelRegionStats(photo, boxes, .5f))
    }
}
