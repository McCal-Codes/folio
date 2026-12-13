package com.mccal.folio

import androidx.compose.ui.graphics.GraphicsLayerScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Icon effects (format 0.7.0): what each icon on a Home page does as the page goes by ([IconEffect], [applyIconEffect]),
 * and the two built-ins that use them, Spin and Wave.
 */
class IconEffectTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
    private fun source(name: String) = java.io.File(root, "app/src/main/java/com/mccal/folio/$name").readText()

    private val positions: List<Float> = (-128..128).map { it / 64f } + listOf(-1e-6f, 1e-6f, .37f, -.37f, 3f, -3f)

    private fun curve(vararg keys: Pair<Number, Number>, ease: String = "linear") = JSONObject().put("ease", ease)
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })

    private fun icons(vararg entries: Pair<String, Any>): IconEffect? =
        IconEffect.from(JSONObject().apply { entries.forEach { (key, value) -> put(key, value) } })

    /** One icon's layer, with the icon's own alpha set first as SharedHomeGrid sets it. */
    private fun layer(effect: IconEffect, position: Float, column: Int, own: Float = 1f, width: Float = 200f, height: Float = 300f) =
        GraphicsLayerScope().apply { alpha = own; applyIconEffect(effect, position, column, GRID_COLUMNS, width, height) }

    private val wild = icons(
        "rotationZ" to curve(0 to 90, 1 to 360), "scale" to curve(0 to .3, 1 to .5), "translateX" to curve(0 to 1, 1 to -2),
        "translateY" to curve(0 to 1, 1 to 2), "alpha" to curve(0 to 0, 1 to .1), "stagger" to .5,
    )!!

    @Test fun `a settled page leaves every icon as it sits, whatever the keys say at 0`() {
        for (effect in listOf(wild, wild.copy(staggerFrom = IconEffect.StaggerFrom.OUTER), IconEffect.SPIN, IconEffect.WAVE)) {
            for (column in 0 until GRID_COLUMNS) {
                val l = layer(effect, 0f, column, own = .5f)
                assertEquals(0f, l.rotationZ, 0f)
                assertEquals(1f, l.scaleX, 0f)
                assertEquals(1f, l.scaleY, 0f)
                assertEquals(0f, l.translationX, 0f)
                assertEquals(0f, l.translationY, 0f)
                assertEquals("the icon's own alpha is kept", .5f, l.alpha, 0f)
                assertEquals(0f, effect.progress(0f, column, GRID_COLUMNS), 0f)
            }
        }
        // And it leaves rest smoothly rather than jumping to the key's value on the first pixel of a swipe.
        assertTrue(layer(wild, .001f, 0).alpha > .95f)
    }

    @Test fun `every value is held to the range the engine draws well`() {
        val big = icons("rotationZ" to curve(.5 to -7200, 1 to 7200), "scale" to curve(.5 to .1, 1 to 5),
            "translateX" to curve(.5 to -9, 1 to 9), "translateY" to curve(.5 to -9, 1 to 9), "alpha" to curve(.5 to -1, 1 to 5),
            "stagger" to 3)!!
        assertEquals(IconEffect.MAX_STAGGER, big.stagger, 0f)
        fun at(x: Float) = layer(big.copy(stagger = 0f), x, 0)
        assertEquals(-360f, at(.5f).rotationZ, 0f)
        assertEquals(360f, at(1f).rotationZ, 0f)
        assertEquals(.3f, at(.5f).scaleX, 0f)
        assertEquals(1.2f, at(1f).scaleX, 0f)
        assertEquals(-2f * 200f, at(.5f).translationX, 1e-3f)
        assertEquals(2f * 200f, at(1f).translationX, 1e-3f)
        assertEquals(-2f * 300f, at(.5f).translationY, 1e-3f)
        assertEquals(2f * 300f, at(1f).translationY, 1e-3f)
        assertEquals(0f, at(.5f).alpha, 0f)
        assertEquals("a fade can't come back past nothing", 0f, at(1f).alpha, 0f)
        assertEquals(0f, icons("scale" to curve(1 to .5), "stagger" to -1)!!.stagger, 0f)
        assertEquals(0f, icons("scale" to curve(1 to .5), "stagger" to "wide")!!.stagger, 0f)
        for (channel in IconEffect.Channel.entries) assertTrue(channel.identity in channel.min..channel.max)
    }

    @Test fun `turns and sideways shifts mirror on the left, the drop, the scale and the fade do not`() {
        val e = icons("rotationZ" to curve(1 to 360, ease = "inOut"), "translateX" to curve(1 to 1), "translateY" to curve(1 to .6),
            "scale" to curve(1 to .7), "alpha" to curve(1 to .35))!!
        for (x in positions.filter { it > 0f }) {
            val right = layer(e, x, 1); val left = layer(e, -x, 1)
            assertEquals(-right.rotationZ, left.rotationZ, 0f)
            assertEquals(-right.translationX, left.translationX, 0f)
            assertEquals(right.translationY, left.translationY, 0f)
            assertEquals(right.scaleX, left.scaleX, 0f)
            assertEquals(right.alpha, left.alpha, 0f)
        }
        assertTrue("an icon on a page to the right turns clockwise for a positive key", layer(e, .5f, 0).rotationZ > 0f)
        assertTrue("a positive drop is down on both sides", layer(e, -.5f, 0).translationY > 0f)
        assertEquals("translateX is in cell widths", 100f, layer(e, .5f, 0).translationX, 1e-2f)
        assertEquals("translateY in cell heights", 90f, layer(e, .5f, 0).translationY, 1e-2f)
    }

    @Test fun `the stagger delays each column by its distance from the seam, on both sides`() {
        val seam = icons("scale" to curve(1 to .5), "stagger" to .4)!!
        val outer = seam.copy(staggerFrom = IconEffect.StaggerFrom.OUTER)
        // A page to the right has its seam on its left: column 0 moves first, column 3 waits 0.4 of a page.
        assertEquals(.2f / .6f, seam.progress(.2f, 0, 4), 1e-6f)
        assertEquals(0f, seam.progress(.2f, 3, 4), 0f)
        assertEquals((.5f - .4f / 3f) / .6f, seam.progress(.5f, 1, 4), 1e-6f)
        assertEquals((.5f - .4f) / .6f, seam.progress(.5f, 3, 4), 1e-6f)
        // A page to the left has its seam on its right, so the columns swap.
        assertEquals(.2f / .6f, seam.progress(-.2f, 3, 4), 1e-6f)
        assertEquals(0f, seam.progress(-.2f, 0, 4), 0f)
        assertEquals((.5f - .4f / 3f) / .6f, seam.progress(-.5f, 2, 4), 1e-6f)
        // Outer starts from the other edge.
        assertEquals(0f, outer.progress(.2f, 0, 4), 0f)
        assertEquals(.2f / .6f, outer.progress(.2f, 3, 4), 1e-6f)
        assertEquals(.2f / .6f, outer.progress(-.2f, 0, 4), 1e-6f)
        // Every column has arrived by a full page out, and none moves backwards along the way.
        for (effect in listOf(seam, outer)) for (column in 0 until 4) {
            assertEquals(1f, effect.progress(1f, column, 4), 1e-6f)
            assertEquals(1f, effect.progress(-2f, column, 4), 1e-6f)
            var last = 0f
            for (i in 0..64) {
                val now = effect.progress(i / 64f, column, 4)
                assertTrue(now >= last - 1e-6f); last = now
            }
        }
        // Without a stagger every column moves together, by how far out the page is.
        val together = seam.copy(stagger = 0f)
        for (column in 0 until 4) assertEquals(.3f, together.progress(-.3f, column, 4), 0f)
    }

    // WCAG 2.3.1: an icon that faded out and back in during one swipe would blink. The owner is epileptic.
    @Test fun `a fade never rises as an icon moves out, so nothing blinks`() {
        val rising = icons("alpha" to curve(.5 to .2, 1 to .9))!!
        val table = rising.alpha!!
        for (i in 1 until table.size) assertTrue("sample $i rises", table[i] <= table[i - 1])
        assertEquals("held at its lowest", .2f, layer(rising, 1f, 0).alpha, 1e-6f)
        assertEquals(.2f, layer(rising, .75f, 0).alpha, 1e-6f)
        assertEquals(.2f, layer(rising, -.6f, 0).alpha, 1e-6f)
        // Whatever the keys, with or without a stagger, each icon's fade only goes one way during a swipe.
        val zigzag = icons("alpha" to curve(.1 to .9, .2 to .1, .3 to 1, .4 to 0, .6 to 1, 1 to .5, ease = "inOut"), "stagger" to .6)!!
        for (column in 0 until GRID_COLUMNS) for (sign in listOf(1f, -1f)) {
            var last = 1f
            for (i in 0..256) {
                val now = layer(zigzag, sign * i / 256f, column).alpha
                // A float's last digit aside: blending two samples can land an ulp under the next one.
                assertTrue("column $column at ${sign * i / 256f}", now <= last + 1e-6f); last = now
            }
        }
        // The check itself: a running minimum.
        val raw = floatArrayOf(1f, .5f, .8f, .3f, .9f)
        IconEffect.neverRising(raw)
        assertArrayEquals(floatArrayOf(1f, .5f, .5f, .3f, .3f), raw, 0f)
    }

    @Test fun `the fade multiplies the icon's own alpha and never replaces it`() {
        assertEquals(.5f * .35f, layer(IconEffect.WAVE, 1f, 0, own = .5f).alpha, 1e-6f)
        assertEquals("no fade leaves it alone", .28f, layer(IconEffect.SPIN, .5f, 0, own = .28f).alpha, 0f)
        val grid = source("HomeWorkspace.kt")
        assertTrue("the icon's own alpha first", Regex("""alpha = opacity \* drag\.landing\.cellAlpha\(id\)\s+iconEffect\?\.let \{ applyIconEffect""")
            .containsMatchIn(grid))
        assertTrue("folders move too", ".iconEffect(iconEffect, localIndex % GRID_COLUMNS)" in grid)
        val apply = source("IconEffects.kt").substringAfter("internal fun GraphicsLayerScope.applyIconEffect(").substringBefore("\n}\n")
        assertTrue("alpha *= " in apply)
        assertFalse("alpha = " in apply)
        for (work in listOf("valueAt", "bake", "Curve", "JSONObject", "listOf", "FloatArray(", "clip", "shadowElevation", "renderEffect")) {
            assertFalse("the layer block does $work", work in apply)
        }
    }

    // Only around a normal Home page the page effect turns: not the App Library, the leading page or unfolded panning.
    @Test fun `icons move only on Home pages the page effect turns`() {
        val screen = source("LauncherScreen.kt")
        assertEquals(1, Regex("""ProvideIconEffect\(""").findAll(screen).count())
        assertTrue("inside the Home page's own layer",
            screen.substringAfter("Box(Modifier.pageEffect(pageEffect, nativePager, physicalPage)) {").trimStart()
                .let { it.substringAfter("\n").trimStart().startsWith("ProvideIconEffect(pageEffect?.icons, nativePager, physicalPage)") })
        assertTrue("nothing is provided by default", "compositionLocalOf<IconEffectHost?> { null }" in source("IconEffects.kt"))
    }

    @Test fun `icons survive a save and a load, baked tables and all`() {
        val json = JSONObject().put("rotationZ", curve(1 to 360, ease = "inOut")).put("alpha", curve(.5 to .2, 1 to .9))
            .put("stagger", .3).put("staggerFrom", "outer")
        val effect = PackagedPageEffect.of("dev.example.spin", "Spin", 0f, "center", .1f, 3f, icons = json)
        assertNotNull(effect.spec.icons)
        val back = PackagedPageEffect.from(effect.toJson())!!
        assertEquals(effect, back)
        assertEquals("and through the saved text", effect, PackagedPageEffect.from(JSONObject(effect.toJson().toString())))
        assertArrayEquals(effect.spec.icons!!.alpha, back.spec.icons!!.alpha, 0f)
        assertArrayEquals(effect.spec.icons!!.rotationZ, back.spec.icons!!.rotationZ, 0f)
        assertEquals(IconEffect.StaggerFrom.OUTER, back.spec.icons!!.staggerFrom)
        // An effect without icons saves no icons key, so the save reads back the same in an older Folio.
        val tilt = PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
        assertFalse(tilt.toJson().has("icons"))
        assertNull(PackagedPageEffect.from(tilt.toJson())!!.spec.icons)
    }

    @Test fun `what cannot be read is left out, and nothing usable is no icons at all`() {
        assertNull(IconEffect.from(null))
        assertNull(IconEffect.from(JSONObject()))
        assertNull("a stagger alone moves nothing", icons("stagger" to .4, "staggerFrom" to "outer"))
        assertNull(icons("alpha" to JSONObject().put("keys", JSONArray())))
        assertNull(icons("alpha" to JSONObject().put("keys", JSONArray().put(JSONObject().put("at", "a").put("value", 1)))))
        assertEquals(IconEffect.StaggerFrom.SEAM, icons("scale" to curve(1 to .5), "staggerFrom" to "middle")!!.staggerFrom)
        assertNull("a page channel name is not an icon one", icons("rotationY" to curve(1 to 30)))
    }

    @Test fun `Spin and Wave leave the page flat and move the icons`() {
        val spin = PageEffect.SPIN.spec!!
        assertEquals(0f, spin.maxRotation, 0f)
        assertEquals(PageEffectSpec.Pivot.CENTER, spin.pivot)
        assertEquals(PageEffect.SPIN_SHRINK, spin.shrink, 0f)
        assertNull(spin.channels)
        assertEquals(IconEffect.SPIN, spin.icons)
        assertEquals("a full turn at one page out", 360f, layer(IconEffect.SPIN, 1f, 2).rotationZ, 1e-3f)
        assertEquals("half way through, half a turn", 180f, layer(IconEffect.SPIN, .5f, 2).rotationZ, 1e-3f)
        assertEquals(-360f, layer(IconEffect.SPIN, -1f, 2).rotationZ, 1e-3f)

        val wave = PageEffect.WAVE.spec!!
        assertEquals(0f, wave.maxRotation, 0f)
        assertEquals(0f, wave.shrink, 0f)
        assertNull(wave.channels)
        assertEquals(IconEffect.WAVE, wave.icons)
        assertEquals(.4f, IconEffect.WAVE.stagger, 0f)
        assertEquals(IconEffect.StaggerFrom.SEAM, IconEffect.WAVE.staggerFrom)
        val out = layer(IconEffect.WAVE, 1f, 3)
        assertEquals(.6f * 300f, out.translationY, 1e-2f)
        assertEquals(.7f, out.scaleX, 1e-6f)
        assertEquals(.35f, out.alpha, 1e-6f)
        // The column at the seam is on its way while the far one still waits.
        assertTrue(layer(IconEffect.WAVE, .3f, 0).translationY > 0f)
        assertEquals(0f, layer(IconEffect.WAVE, .3f, 3).translationY, 0f)
        // Saved by name, so a save from before them still reads.
        assertEquals(PageEffect.WAVE, PageEffect.of("WAVE"))
        assertEquals(PageEffect.SPIN, PageEffect.of("SPIN"))
    }
}
