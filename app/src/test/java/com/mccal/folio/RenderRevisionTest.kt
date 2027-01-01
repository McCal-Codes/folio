package com.mccal.folio

import androidx.compose.ui.graphics.GraphicsLayerScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

/**
 * Guards [PageEffectSpec.RENDER_REVISION]: a yes to an effect that may pulse or flash is kept for the curves as Folio
 * draws them, so any change to how Folio draws packaged curves must bump the revision, and every yes is asked again.
 *
 * The digest covers what Folio draws from a fixed set of curves, well formed and not: each curve read and clamped to
 * every page and icon channel's range (first [PageEffectChannels.MAX_KEYS] keys, keys that aren't two numbers dropped,
 * numbers written as strings, a repeated or backwards at, an ease that isn't one), baked both one way and as written
 * ([PageEffectChannels.SAMPLES], the eases, the one-way hold), and whether it counts as oscillating. Then what a layer
 * gets at fixed positions either side of a settled page: every page channel with pivotX and pivotY through
 * applyPageEffect, and every icon channel through applyIconEffect (mirroring, the fade multiplying the layer's own
 * alpha, the stagger from either edge), held one way and as written. A change to any of those changes the digest, and
 * this fails until the revision is bumped and the new digest appended.
 */
class RenderRevisionTest {
    /**
     * One digest per render revision, oldest first, each as this test worked it out while its revision was current.
     * Append only: only the last is checked against how Folio draws today, and [chain] pins every one.
     */
    private val digests = listOf(
        "17334a5b4ebd28095f905eb33636fb37d19d4b23e991abadfe3e1fa3cd715fff",
        // 2: a page's own channels are held near a settled page only, no longer near a full page out. (Worked out again
        // when the digest grew to cover applyPageEffect, applyIconEffect and malformed keys; the drawing was the same.)
        "f89e93fd1394c4a1635136d12542511a2ad43281a3e1b8042ae8f537ecde6986",
    )

    /**
     * For each revision, the SHA-256 of [digests] up to and including it, one per line. Changing a digest in place,
     * the current one included, breaks its link: a new way of drawing is a new revision, appended with its own link.
     */
    private val chain = listOf(
        "bbcecf390c3321b399e5b4ac6d89246abdbb64f0228fefaf9e0b716272fe2113",
        "dffdff85d712fe664078ea90691f9d25f917cd5030df8b5ed301eb7fc555ea27",
    )

    private fun curve(ease: Any?, vararg keys: Pair<Double, Double>) = JSONObject()
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })
        .apply { if (ease != null) put("ease", ease) }

    /**
     * Plain, eased, steep near rest, turning back, past the range, keyed at 0, held short of a full page, more keys than
     * Folio reads, and keys Folio has to tidy or drop.
     */
    private val curves = listOf(
        curve(null, 1.0 to 1.0),
        curve("linear", .5 to -30.0, 1.0 to 90.0),
        curve("in", 1.0 to .6),
        curve("out", .25 to 1.5, 1.0 to -1.5),
        curve("inOut", .1 to .2, .9 to 360.0),
        curve("linear", .04 to 0.0),
        curve("linear", .2 to .3, .4 to 1.2, .6 to .3, .8 to 1.2),
        curve("inOut", .3 to 1000.0, .6 to -1000.0),
        curve("out", 0.0 to .5, .5 to .7),
        curve("in", .0625 to .1, .15625 to .9, .7 to .4),
        curve("inOut", *(1..12).map { it / 12.0 to it * 7.5 }.toTypedArray()),
        JSONObject("""{"keys": [{"at": "0.5", "value": "30"}, {"at": 1}, {"value": 4}, "key", {"at": 0.7, "value": "abc"},
            {"at": 0.25, "value": 10}, {"at": 0.25, "value": 99}, {"at": 1.5, "value": 0.45}, {"at": -1, "value": 2}],
            "ease": ["in"]}"""),
        JSONObject("""{"keys": [{"at": 0.8, "value": 0.2}, {"at": 0.3, "value": 0.9}], "ease": "bounce"}"""),
    )

    private val pivotsX = listOf<Any>("seam", "center", "outer", .3, 7)
    private val pivotsY = listOf<Any>(-1, .3, 1.3, 5, "low")
    private val staggers = listOf<Pair<Any, Any?>>(0 to null, .4 to "seam", .6 to "outer", 3 to "middle")

    private val positions = (-80..80).map { it / 64f }

    private fun digest(): String {
        val out = StringBuilder()
        fun put(value: Float) { out.append(Integer.toHexString(java.lang.Float.floatToIntBits(value))).append(',') }
        put(PageEffectChannels.SAMPLES.toFloat()); put(PageEffectChannels.REST_ZONE); put(PageEffectChannels.OSCILLATION_TOLERANCE)
        put(PageEffectChannels.MAX_KEYS.toFloat())
        val ranges: List<PageEffectChannels.Range> = PageEffectChannels.Channel.entries + IconEffect.Channel.entries
        for (json in curves) for (range in ranges) {
            val curve = PageEffectChannels.Curve.from(json, range) ?: continue
            curve.bake(range).forEach(::put)
            curve.bake(range, oneWay = false).forEach(::put)
            out.append(curve.oscillates(range)).append(';')
        }
        // Drawn: each curve on every page channel at once, then on every icon channel, at each position, as a layer gets it.
        for ((i, json) in curves.withIndex()) {
            val channelsJson = JSONObject().put("pivotX", pivotsX[i % pivotsX.size]).put("pivotY", pivotsY[i % pivotsY.size])
            PageEffectChannels.Channel.entries.forEach { channelsJson.put(it.json, json) }
            val channels = PageEffectChannels.from(channelsJson)
            val (stagger, from) = staggers[i % staggers.size]
            val iconsJson = JSONObject().put("stagger", stagger).apply { if (from != null) put("staggerFrom", from) }
            IconEffect.Channel.entries.forEach { iconsJson.put(it.json, json) }
            val icons = IconEffect.from(iconsJson)
            for (asWritten in listOf(false, true)) {
                val spec = PageEffectSpec.of(45f, PageEffectSpec.Pivot.SEAM, .1f, 3f, channels?.copy(asWritten = asWritten))
                val effect = icons?.copy(asWritten = asWritten)
                for (x in positions) {
                    with(GraphicsLayerScope().apply { applyPageEffect(spec, x, 1000f, 2000f, 1040f) }) {
                        put(rotationY); put(rotationZ); put(translationX); put(translationY); put(scaleX); put(scaleY)
                        put(transformOrigin.pivotFractionX); put(transformOrigin.pivotFractionY); put(cameraDistance)
                    }
                    if (effect == null) continue
                    for (column in 0 until GRID_COLUMNS) {
                        with(GraphicsLayerScope().apply { alpha = .8f; applyIconEffect(effect, x, column, GRID_COLUMNS, 100f, 120f) }) {
                            put(rotationZ); put(scaleX); put(scaleY); put(translationX); put(translationY); put(alpha)
                        }
                    }
                }
            }
        }
        return sha256(out.toString())
    }

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test fun `how Folio draws packaged curves changes only with a new render revision`() {
        val actual = digest()
        val advice = "How Folio draws packaged curves changed (digest $actual). Bump PageEffectSpec.RENDER_REVISION, so " +
            "every yes to an effect that may pulse or flash is asked again, and append the digest to this test."
        assertEquals("one digest per render revision. $advice", digests.size, PageEffectSpec.RENDER_REVISION)
        assertEquals(advice, digests.last(), actual)
        assertEquals("each revision draws differently", digests.size, digests.toSet().size)
    }

    @Test fun `the digests are only ever appended`() {
        assertEquals("one link per digest", digests.size, chain.size)
        for (i in digests.indices) {
            val link = sha256(digests.take(i + 1).joinToString("\n"))
            assertEquals("revision ${i + 1}'s digest changed in place (link $link): a new way of drawing is a new revision",
                chain[i], link)
        }
    }
}
