package com.mccal.folio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

/**
 * Guards [PageEffectSpec.RENDER_REVISION]: a yes to an effect that may pulse or flash is kept for the curves as Folio
 * draws them, so any change to how Folio draws packaged curves must bump the revision, and every yes is asked again.
 *
 * The digest covers what Folio draws from a fixed set of curves: each curve read and clamped to every page and icon
 * channel's range, baked both one way and as written ([PageEffectChannels.SAMPLES], the eases, the one-way hold),
 * whether it counts as oscillating, and the values drawn at fixed positions either side of a settled page (the rest
 * zone, mirroring, the icons' stagger). A change to any of those changes the digest, and this fails until the revision
 * is bumped and the new digest appended.
 */
class RenderRevisionTest {
    /** One digest per render revision, oldest first. Append only: the last is the current revision's. */
    private val digests = listOf(
        "17334a5b4ebd28095f905eb33636fb37d19d4b23e991abadfe3e1fa3cd715fff",
        // 2: a page's own channels are held near a settled page only, no longer near a full page out.
        "d9da07ac48a002362a53949bf8e0dc7c61e4d07336018ab81177e8137128840d",
    )

    private fun curve(ease: Any?, vararg keys: Pair<Double, Double>) = JSONObject()
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })
        .apply { if (ease != null) put("ease", ease) }

    /** Plain, eased, steep near rest, turning back, past the range, keyed at 0, held short of a full page. */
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
    )

    private val positions = (-80..80).map { it / 64f }

    private fun digest(): String {
        val out = StringBuilder()
        fun put(value: Float) { out.append(Integer.toHexString(java.lang.Float.floatToIntBits(value))).append(',') }
        put(PageEffectChannels.SAMPLES.toFloat()); put(PageEffectChannels.REST_ZONE); put(PageEffectChannels.OSCILLATION_TOLERANCE)
        val ranges: List<PageEffectChannels.Range> = PageEffectChannels.Channel.entries + IconEffect.Channel.entries
        for (json in curves) for (range in ranges) {
            val curve = PageEffectChannels.Curve.from(json, range) ?: continue
            curve.bake(range).forEach(::put)
            curve.bake(range, oneWay = false).forEach(::put)
            out.append(curve.oscillates(range)).append(';')
        }
        // Drawn: each curve on every page channel at once, then on every icon channel, at each position.
        for ((i, json) in curves.withIndex()) {
            for (asWritten in listOf(false, true)) {
                fun page(channel: PageEffectChannels.Channel) = PageEffectChannels.Curve.from(json, channel)
                val channels = PageEffectChannels(
                    rotationYCurve = page(PageEffectChannels.Channel.ROTATION_Y),
                    rotationZCurve = page(PageEffectChannels.Channel.ROTATION_Z),
                    translateXCurve = page(PageEffectChannels.Channel.TRANSLATE_X),
                    translateYCurve = page(PageEffectChannels.Channel.TRANSLATE_Y),
                    scaleCurve = page(PageEffectChannels.Channel.SCALE),
                    pivotX = (i % 3) / 2f,
                    asWritten = asWritten,
                )
                val spec = PageEffectSpec.of(45f, PageEffectSpec.Pivot.SEAM, .1f, 3f, channels)
                for (x in positions) {
                    put(spec.rotationY(x)); put(spec.rotationZ(x)); put(spec.translateX(x)); put(spec.translateY(x))
                    put(spec.scale(x)); put(spec.pivotX(x))
                }
                fun icon(channel: IconEffect.Channel) = PageEffectChannels.Curve.from(json, channel)
                val staggers = listOf(0f to IconEffect.StaggerFrom.SEAM, .4f to IconEffect.StaggerFrom.SEAM, .6f to IconEffect.StaggerFrom.OUTER)
                for ((stagger, from) in staggers) {
                    val icons = IconEffect(
                        rotationZCurve = icon(IconEffect.Channel.ROTATION_Z),
                        scaleCurve = icon(IconEffect.Channel.SCALE),
                        translateXCurve = icon(IconEffect.Channel.TRANSLATE_X),
                        translateYCurve = icon(IconEffect.Channel.TRANSLATE_Y),
                        alphaCurve = icon(IconEffect.Channel.ALPHA),
                        stagger = stagger,
                        staggerFrom = from,
                        asWritten = asWritten,
                    )
                    for (x in positions) for (column in 0 until GRID_COLUMNS) {
                        val p = icons.progress(x, column, GRID_COLUMNS)
                        put(p)
                        listOfNotNull(icons.rotationZ, icons.scale, icons.translateX, icons.translateY, icons.alpha)
                            .forEach { put(PageEffectChannels.sample(it, p)) }
                    }
                }
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(out.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }

    @Test fun `how Folio draws packaged curves changes only with a new render revision`() {
        val actual = digest()
        val advice = "How Folio draws packaged curves changed (digest $actual). Bump PageEffectSpec.RENDER_REVISION, so " +
            "every yes to an effect that may pulse or flash is asked again, and append the digest to this test."
        assertEquals("one digest per render revision. $advice", digests.size, PageEffectSpec.RENDER_REVISION)
        assertEquals(advice, digests.last(), actual)
        assertEquals("each revision draws differently", digests.size, digests.toSet().size)
    }
}
