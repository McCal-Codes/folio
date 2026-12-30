package com.mccal.folio

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.toArgb
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import javax.imageio.stream.FileImageOutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders a page effect's frames for the Market page clips, from the same [PageEffectSpec] and the same
 * [applyPageEffect] Home draws with, on the same stand-in pages and the same slow motion the Flipbook previews use
 * ([PagePreview]). It needs no device and no dependency: the layer numbers `applyPageEffect` sets are projected on the JVM
 * with the camera model Android's 3D layer uses (a point at depth z is scaled by distance / (distance + z)), and
 * textured with plain Java 2D.
 *
 * It is a picture of the effect for a store page, not a measurement: Android draws Home itself. What it guarantees is
 * that it can't show a number Home would not use.
 *
 * The clip loops by construction: [PagePreview.offset] is zero at both ends with no speed, so the last frame is
 * followed by the first without a jump. See `docs/dev-tooling.md` (Page effect clips) for how to make the files.
 */
internal object PageEffectClips {
    const val FRAMES = 125

    /** The clock for frame [index] of [count]: one full trip, so the loop closes. */
    fun clockMs(index: Int, count: Int = FRAMES): Long = PagePreview.PERIOD_MS * index / count

    fun frame(spec: PageEffectSpec, index: Int, width: Int, height: Int, count: Int = FRAMES): BufferedImage {
        val offset = PagePreview.offset(clockMs(index, count))
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val background = 0x14181B
        for (y in 0 until height) for (x in 0 until width) out.setRGB(x, y, background)
        for (page in 0..1) draw(out, spec, standIn(page, width, height), PagePreview.position(page, offset))
        return out
    }

    /** The stand-in page: the same tiles as [PageEffectPreview], at [width] by [height]. */
    private fun standIn(page: Int, width: Int, height: Int): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = java.awt.Color(0x1E2226)
        g.fillRect(0, 0, width, height)
        val accent = FolioAccents.Teal.ink.toArgb()
        val columns = 3
        val rows = 5
        val gap = width * .08f
        val side = (width - gap * (columns + 1)) / columns
        val top = (height - (side * rows + gap * (rows - 1))) / 2f
        for (row in 0 until rows) for (column in 0 until columns) {
            val base = if (page == 0) accent else 0xFFB0B4B8.toInt()
            val share = if (row == rows - 1) .6f else 1f
            val mixed = java.awt.Color(
                ((base shr 16 and 255) * share + 30 * (1 - share)).toInt(),
                ((base shr 8 and 255) * share + 34 * (1 - share)).toInt(),
                ((base and 255) * share + 38 * (1 - share)).toInt(),
            )
            g.color = mixed
            g.fillRoundRect((gap + column * (side + gap)).toInt(), (top + row * (side + gap)).toInt(), side.toInt(), side.toInt(), (side * .56f).toInt(), (side * .56f).toInt())
        }
        g.dispose()
        return image
    }

    /** One page laid at [position] page widths and transformed by what [applyPageEffect] sets, inverse-mapped per pixel. */
    private fun draw(out: BufferedImage, spec: PageEffectSpec, texture: BufferedImage, position: Float) {
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val layer = GraphicsLayerScope().apply { applyPageEffect(spec, position, w, h, w) }
        val pivotX = layer.transformOrigin.pivotFractionX * w
        val pivotY = layer.transformOrigin.pivotFractionY * h
        val theta = Math.toRadians(layer.rotationY.toDouble())
        val phi = Math.toRadians(layer.rotationZ.toDouble())
        val scale = layer.scaleX
        // Compose hands cameraDistance to RenderNode as inches, and Skia's camera reads 72 pixels to the inch.
        val camera = layer.cameraDistance * PageEffectSpec.POINTS_PER_INCH
        val layoutX = position * w
        val cosT = cos(theta)
        val sinT = sin(theta)
        val cosP = cos(phi)
        val sinP = sin(phi)
        val samples = 2
        for (y in 0 until out.height) for (x in 0 until out.width) {
            var r = 0
            var g = 0
            var b = 0
            var hits = 0
            for (sy in 0 until samples) for (sx in 0 until samples) {
                val u = (x + (sx + .5) / samples) - (layoutX + pivotX + layer.translationX)
                val v = (y + (sy + .5) / samples) - (pivotY + layer.translationY)
                val denominator = camera * cosT - u * sinT
                if (denominator <= 0.0) continue
                val xs = u * camera / denominator
                val ys = v * (camera + xs * sinT) / camera
                // Undo the turn in the page's own plane, then the scale, to land on the page.
                val px = (xs * cosP + ys * sinP) / scale + pivotX
                val py = (-xs * sinP + ys * cosP) / scale + pivotY
                if (px < 0 || py < 0 || px >= w || py >= h) continue
                val rgb = texture.getRGB(px.toInt(), py.toInt())
                r += rgb shr 16 and 255; g += rgb shr 8 and 255; b += rgb and 255; hits++
            }
            if (hits == 0) continue
            val behind = out.getRGB(x, y)
            val keep = samples * samples - hits
            out.setRGB(
                x, y,
                ((r + (behind shr 16 and 255) * keep) / (samples * samples) shl 16) or
                    ((g + (behind shr 8 and 255) * keep) / (samples * samples) shl 8) or
                    ((b + (behind and 255) * keep) / (samples * samples)),
            )
        }
    }

    /** Writes the numbered PNG frames and one looping GIF into [dir]. Needs nothing but the JDK. */
    fun write(spec: PageEffectSpec, dir: File, width: Int, height: Int) {
        dir.mkdirs()
        val frames = (0 until FRAMES).map { frame(spec, it, width, height) }
        frames.forEachIndexed { i, image -> ImageIO.write(image, "png", File(dir, "frame-%04d.png".format(i + 1))) }
        writeGif(frames, File(dir, "clip.gif"), PagePreview.PERIOD_MS / FRAMES)
    }

    private fun writeGif(frames: List<BufferedImage>, file: File, delayMs: Long) {
        file.delete()
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        FileImageOutputStream(file).use { stream ->
            writer.output = stream
            writer.prepareWriteSequence(null)
            frames.forEachIndexed { i, image ->
                val metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), null)
                val format = metadata.nativeMetadataFormatName
                val root = metadata.getAsTree(format) as IIOMetadataNode
                fun node(name: String) = (0 until root.length).map { root.item(it) as IIOMetadataNode }.firstOrNull { it.nodeName == name }
                    ?: IIOMetadataNode(name).also(root::appendChild)
                node("GraphicControlExtension").apply {
                    setAttribute("disposalMethod", "none")
                    setAttribute("userInputFlag", "FALSE")
                    setAttribute("transparentColorFlag", "FALSE")
                    setAttribute("delayTime", (delayMs / 10).toString())
                    setAttribute("transparentColorIndex", "0")
                }
                if (i == 0) {
                    val extensions = node("ApplicationExtensions")
                    extensions.appendChild(IIOMetadataNode("ApplicationExtension").apply {
                        setAttribute("applicationID", "NETSCAPE")
                        setAttribute("authenticationCode", "2.0")
                        userObject = byteArrayOf(1, 0, 0) // loop forever
                    })
                }
                metadata.setFromTree(format, root)
                writer.writeToSequence(IIOImage(image, null, metadata), null)
            }
            writer.endWriteSequence()
        }
        writer.dispose()
    }

    /** Mean absolute difference per channel between two frames, 0 to 255. */
    fun difference(a: BufferedImage, b: BufferedImage): Double {
        var total = 0L
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getRGB(x, y)
            val q = b.getRGB(x, y)
            total += kotlin.math.abs((p shr 16 and 255) - (q shr 16 and 255)) + kotlin.math.abs((p shr 8 and 255) - (q shr 8 and 255)) +
                kotlin.math.abs((p and 255) - (q and 255))
        }
        return total / (a.width * a.height * 3.0)
    }
}
