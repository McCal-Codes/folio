package com.mccal.folio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Market page clips for the page effects are rendered from the same specs Home draws with, and loop without a jump.
 * With `-Pfolio.clipsDir=<folder>` the same run also writes each effect's numbered PNG frames and a GIF there.
 */
class PageEffectClipsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }

    // The clips draw the pages, not the icons on them, so Spin and Wave (which move only the icons) have none here.
    private val specs: Map<String, PageEffectSpec> = PageEffect.CHOICES.map { it.name.lowercase() to it.spec!! }
        .filter { (_, spec) -> spec.icons == null }.toMap() + ("tilt" to run {
        val json = JSONObject(File(root, "docs/sdk/examples/page-effect-tilt/effect.json").readText())
        PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", json.getDouble("maxRotation").toFloat(), json.getString("pivot"),
            json.getDouble("shrink").toFloat(), json.getDouble("cameraWidths").toFloat()).spec
    })

    private val width = 80
    private val height = 128

    @Test fun `the four built-in effects and Tilt are all covered`() {
        assertEquals(setOf("cube", "inside_cube", "carousel", "stack", "tilt"), specs.keys)
    }

    @Test fun `the clip closes its loop, and the effect really shows`() {
        for ((name, spec) in specs) {
            val first = PageEffectClips.frame(spec, 0, width, height)
            assertEquals("$name: the frame after the last is the first", 0.0, PageEffectClips.difference(first, PageEffectClips.frame(spec, PageEffectClips.FRAMES, width, height)), 0.0)
            assertTrue("$name: halfway through, the pages have turned", PageEffectClips.difference(first, PageEffectClips.frame(spec, PageEffectClips.FRAMES / 2, width, height)) > 4.0)
        }
    }

    /** A jump is one step much bigger than the steps around it; how big an ordinary step is depends on the speed and the tiles. The 5 covers a settling page snapping by half a pixel, which moves a whole frame by under 4. */
    @Test fun `no frame jumps from the one before it`() {
        for ((name, spec) in specs) {
            val frames = (0..PageEffectClips.FRAMES).map { PageEffectClips.frame(spec, it, width, height) }
            val steps = frames.zipWithNext(PageEffectClips::difference)
            for (i in steps.indices) {
                val around = (steps[(i + steps.size - 1) % steps.size] + steps[(i + 1) % steps.size]) / 2
                assertTrue("$name frame ${i + 1} changes by ${steps[i]}, the frames around it by $around", steps[i] < around * 1.5 + 5)
            }
        }
    }

    /** WCAG 2.3.1 allows three flashes in any second. At this size every spot has at most two, which leaves room for the sharper full-size clip. */
    @Test fun `no spot flashes more than twice in a second`() {
        for ((name, spec) in specs) {
            val frames = (0 until PageEffectClips.FRAMES).map { PageEffectClips.frame(spec, it, width, height) }
            val worst = (0 until height step 4).maxOf { y -> (0 until width step 4).maxOf { x -> flashes(frames.map { it.luminance(x, y) }) } }
            assertTrue("$name: $worst flashes in a second", worst <= 2.0)
        }
    }

    /** Relative luminance, 0 to 1, averaged over the 4 by 4 pixels at [x], [y], so one antialiased edge isn't a flash. */
    private fun java.awt.image.BufferedImage.luminance(x: Int, y: Int): Double = (0 until 16).sumOf { i ->
        val color = getRGB(x + i % 4, y + i / 4)
        fun linear(shift: Int) = ((color shr shift and 255) / 255.0).let { if (it <= .04045) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) }
        .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
    } / 16

    /** The most flashes in any one second of the looping clip: a flash is a pair of opposing changes of a tenth or more. */
    private fun flashes(luminance: List<Double>): Double {
        val changes = mutableListOf<Int>()
        var extreme = luminance.first()
        var rising: Boolean? = null
        (luminance + luminance).forEachIndexed { i, now ->
            val up = now > extreme
            if (up == rising) extreme = now
            else if (kotlin.math.abs(now - extreme) >= .1) { changes += i; rising = up; extreme = now }
        }
        val second = 1000.0 * PageEffectClips.FRAMES / PagePreview.PERIOD_MS
        return (changes.maxOfOrNull { start -> changes.count { it >= start && it - start < second } } ?: 0) / 2.0
    }

    @Test fun `the first frame is the settled front page, as Home shows it at rest`() {
        for ((name, spec) in specs) {
            val settled = PageEffectClips.frame(spec, 0, width, height)
            // Page 0 fills the frame: no background colour left at the edges where the page's own background is.
            assertTrue(name, settled.getRGB(1, 1) and 0xFFFFFF != 0x14181B)
            assertTrue(name, settled.getRGB(width - 2, height - 2) and 0xFFFFFF != 0x14181B)
        }
    }

    @Test fun `with a folder given, it writes the frames and a GIF for each effect`() {
        val dir = System.getProperty("folio.clipsDir") ?: return
        for ((name, spec) in specs) PageEffectClips.write(spec, File(dir, name), 240, 384)
        for (name in specs.keys) {
            assertTrue(File(dir, "$name/frame-0001.png").isFile)
            assertTrue(File(dir, "$name/clip.gif").length() > 0)
        }
    }
}
