package com.mccal.folio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * docs/sdk/parity/effect-curves.json: problem curves (an ease that isn't a string, numbers written as strings, values
 * out of range, missing fields, keys backwards, curves steep near rest) that Folio, the Market (PageEffectFileTest) and
 * folio-pkg (tools/test_folio_pkg.py) all read. Here, Folio: the keys and ease it draws from each curve, a few baked
 * samples, and whether it warns that the effect may pulse or flash. The cases are ones Android's org.json and the
 * org.json these tests run on read alike.
 */
class PageEffectCurveParityTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val cases = JSONObject(File(root, "docs/sdk/parity/effect-curves.json").readText()).getJSONArray("cases")
        .let { array -> (0 until array.length()).map { array.getJSONObject(it) } }

    private fun range(case: JSONObject): PageEffectChannels.Range = when (case.getString("kind")) {
        "icons" -> IconEffect.Channel.entries.first { it.json == case.getString("channel") }
        else -> PageEffectChannels.Channel.entries.first { it.json == case.getString("channel") }
    }

    @Test fun `Folio reads each problem curve as the shared cases say, and warns exactly when they say`() {
        for (case in cases) {
            val name = case.getString("name")
            val range = range(case)
            val curve = PageEffectChannels.Curve.from(case.getJSONObject("curve"), range)
            val keys = case.optJSONArray("keys")
            if (keys == null) {
                assertNull(name, curve)
                assertFalse(name, case.getBoolean("oscillates"))
                continue
            }
            assertNotNull(name, curve)
            assertEquals(name, case.getString("ease"), curve!!.ease.json)
            assertEquals(name, keys.length(), curve.keys.size)
            for (k in 0 until keys.length()) {
                assertEquals("$name key $k at", keys.getJSONArray(k).getDouble(0).toFloat(), curve.keys[k].at, 1e-6f)
                assertEquals("$name key $k value", keys.getJSONArray(k).getDouble(1).toFloat(), curve.keys[k].value, 1e-5f)
            }
            val table = curve.bake(range, oneWay = false)
            case.optJSONObject("samples")?.let { samples ->
                for (index in samples.keys()) {
                    assertEquals("$name sample $index", samples.getDouble(index).toFloat(), table[index.toInt()], 1e-5f)
                }
            }
            assertEquals(name, case.getBoolean("oscillates"), curve.oscillates(range))
            // Only a page's channels are steep at the edge: an icon is held at its last value there.
            val steep = range is PageEffectChannels.Channel && curve.steepAtEdge(range)
            assertEquals("$name, steep at the edge", case.getBoolean("steepAtEdge"), steep)
        }
    }

    @Test fun `the same decision reaches the effect Home draws`() {
        for (case in cases) {
            val curves = JSONObject().put(case.getString("channel"), case.getJSONObject("curve"))
            val icons = case.getString("kind") == "icons"
            val effect = PackagedPageEffect.of("dev.example.parity", "Parity", 0f, "center", 0f, 3f,
                channels = curves.takeUnless { icons }, icons = curves.takeIf { icons })
            assertEquals(case.getString("name"), case.getBoolean("oscillates"), effect.spec.canOscillate)
            assertEquals("${case.getString("name")}, steep at the edge", case.getBoolean("steepAtEdge"), effect.spec.steepAtEdge)
        }
    }
}
