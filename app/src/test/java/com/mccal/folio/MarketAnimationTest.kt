package com.mccal.folio

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A screenshot plays only when it is a moving picture that is not too big; everything else stays a still. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarketAnimationTest {
    private val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Test fun `a file that is not a picture is not an animation, and does not throw`() {
        assertTrue(!MarketMedia.playsAsAnimation("not a picture".toByteArray()))
        assertTrue(!MarketMedia.playsAsAnimation(pngHeader))
        assertNull(MarketImages.decodeMoving("not a picture".toByteArray()))
    }

    @Test fun `a file over the size cap is never decoded`() {
        val big = "GIF89a".toByteArray() + ByteArray(MarketImages.MAX_ANIMATION_BYTES)
        assertTrue(!MarketMedia.playsAsAnimation(big))
        assertTrue(MarketMedia.playsAsAnimation(big.copyOf(MarketImages.MAX_ANIMATION_BYTES)))
    }

    /** A PNG that is only a header: it declares [width] by [height] and carries no pixels, like a small file that lies. */
    private fun declaring(width: Int, height: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(out)
        data.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = java.io.ByteArrayOutputStream().also {
            java.io.DataOutputStream(it).apply { writeBytes("IHDR"); writeInt(width); writeInt(height); write(byteArrayOf(8, 2, 0, 0, 0)) }
        }.toByteArray()
        data.writeInt(13)
        data.write(header)
        data.writeInt(java.util.zip.CRC32().apply { update(header) }.value.toInt())
        return out.toByteArray()
    }

    @Test fun `a picture that declares more pixels than the budget is refused before it is decoded`() {
        assertNull(MarketImages.decodeStill(declaring(30_000, 30_000)))
        assertNull(MarketImages.decodeMoving(declaring(30_000, 30_000)))
        assertNull(MarketImages.decodeStill(declaring(65_536, 65_536)))
    }

    @Test fun `a normal picture still decodes through the same listener`() {
        val bitmap = android.graphics.Bitmap.createBitmap(40, 60, android.graphics.Bitmap.Config.ARGB_8888)
        val png = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val still = MarketImages.decodeStill(png)
        assertTrue(still != null && still.width == 40 && still.height == 60)
    }

    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    @Test fun `the header tells a clip from a still without decoding it`() {
        // An animated WebP's extended header: the animation flag is bit 2 of the byte after "VP8X" and its length.
        val clip = "RIFF".toByteArray() + ByteArray(4) + "WEBPVP8X".toByteArray() + ByteArray(4) + byteArrayOf(0x02) + ByteArray(9)
        assertTrue("an animated WebP is a clip", MarketImages.isAnimated(clip))
        // The bundled screenshots are stills since folio-tweaks made them from real captures.
        val shots = java.io.File(root, "docs/sdk/source/assets/screenshots").listFiles { f -> f.extension == "webp" }.orEmpty()
        assertTrue("the shipped screenshots are there", shots.size >= 3)
        shots.forEach { assertTrue("${it.name} is still", !MarketImages.isAnimated(it.readBytes())) }
        val still = java.io.File(root, "docs/sdk/source/assets/home-clear.webp").readBytes()
        assertTrue("a still WebP is not", !MarketImages.isAnimated(still))
        assertTrue("a GIF is worth decoding to find out", MarketImages.isAnimated("GIF89a".toByteArray() + ByteArray(20)))
        assertTrue(!MarketImages.isAnimated(pngHeader))
        assertTrue(!MarketImages.isAnimated(ByteArray(0)))
        assertTrue("a cut-off header is not", !MarketImages.isAnimated("RIFF".toByteArray()))
    }
}
