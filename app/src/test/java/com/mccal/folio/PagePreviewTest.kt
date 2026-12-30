package com.mccal.folio

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs

/**
 * Flipbook's previews: slow and smooth, drawn from the same spec Home draws by, and still until asked when Reduce Motion
 * is on. The numbers are pure, so they are held here rather than looked at on a phone ([DYN-20]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w475dp-h751dp")
class PagePreviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    private val specs: Map<String, PageEffectSpec> = PageEffect.CHOICES.associate { it.name to it.spec!! } + ("TILT" to run {
        val json = JSONObject(java.io.File(root, "docs/sdk/examples/page-effect-tilt/effect.json").readText())
        PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", json.getDouble("maxRotation").toFloat(), json.getString("pivot"),
            json.getDouble("shrink").toFloat(), json.getDouble("cameraWidths").toFloat()).spec
    })

    @Test fun `a trip starts and ends settled and reaches the next page in between`() {
        assertEquals(0f, PagePreview.offset(0), 1e-6f)
        assertEquals(0f, PagePreview.offset(PagePreview.PERIOD_MS), 1e-6f)
        assertEquals(1f, PagePreview.offset(PagePreview.PERIOD_MS / 2), 1e-6f)
        assertEquals(.5f, PagePreview.offset(PagePreview.STILL_CLOCK_MS), 1e-6f)
        assertEquals("the clock wraps, so the loop has no seam", PagePreview.offset(1234), PagePreview.offset(1234 + 3 * PagePreview.PERIOD_MS), 1e-5f)
    }

    @Test fun `it moves slowly and smoothly, with no jump anywhere in the loop`() {
        // A raised cosine's fastest moment is pi / period pages a second; nothing in a swipe-length second may exceed it.
        val fastest = (PI / (PagePreview.PERIOD_MS / 1000.0)).toFloat()
        assertTrue("under a page a second ($fastest)", fastest < 1f)
        var worstFrame = 0f
        var previous = PagePreview.offset(0)
        for (ms in 1L..PagePreview.PERIOD_MS * 2) {
            val now = PagePreview.offset(ms)
            worstFrame = maxOf(worstFrame, abs(now - previous))
            previous = now
        }
        // A 16 ms frame at that speed moves a hundredth of a page; the biggest step per millisecond proves no hard cut.
        assertTrue("worst step per ms $worstFrame", worstFrame <= fastest / 1000f + 1e-5f)
        // Easing at both ends: the first and last 100 ms barely move.
        assertTrue(abs(PagePreview.offset(100) - PagePreview.offset(0)) < .005f)
        assertTrue(abs(PagePreview.offset(PagePreview.PERIOD_MS) - PagePreview.offset(PagePreview.PERIOD_MS - 100)) < .005f)
    }

    @Test fun `a stalled frame cannot jump the pages`() {
        assertTrue(PagePreview.MAX_STEP_MS * 1f / PagePreview.PERIOD_MS * PI < .05)
    }

    @Test fun `with Reduce Motion on nothing starts by itself`() {
        assertFalse(PagePreview.startsPlaying(reduceMotion = true))
        assertTrue(PagePreview.startsPlaying(reduceMotion = false))
    }

    @Test fun `a settled page is untouched, and a page in motion is exactly what Home would draw`() {
        for ((name, spec) in specs) {
            fun layer(position: Float) = GraphicsLayerScope().apply { applyPageEffect(spec, position, 1000f, 1600f, 1000f) }
            // At rest the front page is the identity, as it is on Home.
            for (settled in listOf(layer(PagePreview.position(0, 0f)), layer(PagePreview.position(1, 1f)))) {
                assertEquals(name, 0f, settled.rotationY, 0f)
                assertEquals(name, 1f, settled.scaleX, 0f)
            }
            for (clock in 0L until PagePreview.PERIOD_MS step 300) {
                val offset = PagePreview.offset(clock)
                for (page in 0..1) {
                    val position = PagePreview.position(page, offset)
                    val drawn = layer(position)
                    assertEquals("$name rotation", spec.rotationY(position), drawn.rotationY, 0f)
                    assertEquals("$name scale", spec.scale(position), drawn.scaleX, 0f)
                    assertEquals("$name camera", spec.cameraDistance(1000f), drawn.cameraDistance, 0f)
                    assertEquals("$name never fades", 1f, drawn.alpha, 0f)
                    assertEquals("$name no shadow", 0f, drawn.shadowElevation, 0f)
                }
            }
        }
    }

    @Test fun `every row in Flipbook offers a preview, and each is paused on a still frame under Reduce Motion`() {
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) { FlipbookEffects(LauncherState(), {}, {}) }
        }
        compose.onAllNodesWithContentDescription("Play preview").fetchSemanticsNodes().let { assertEquals(PageEffect.CHOICES.size, it.size) }
        compose.onAllNodesWithContentDescription("Pause preview").fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test fun `with motion allowed the previews play, and every one can be paused`() {
        // Playing previews run a frame loop for good, so the clock is held and Compose is never waited on to go idle.
        compose.mainClock.autoAdvance = false
        compose.setContent { FlipbookEffects(LauncherState(), {}, {}) }
        compose.onAllNodesWithContentDescription("Pause preview").fetchSemanticsNodes().let { assertEquals(PageEffect.CHOICES.size, it.size) }
    }
}
