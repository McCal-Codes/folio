package com.mccal.folio

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A packaged effect that may pulse or flash: Flipbook says so, asks before turning it on, draws it held one way until
 * the person says yes, and asks again when the package's curves change. WCAG 2.3.1; the owner is epileptic.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class OscillatingEffectTest {
    @get:Rule val compose = createComposeRule()

    private fun curve(vararg keys: Pair<Number, Number>) = JSONObject().put("ease", "linear")
        .put("keys", JSONArray().apply { keys.forEach { (at, value) -> put(JSONObject().put("at", at).put("value", value)) } })

    private fun effect(id: String, icons: JSONObject? = null, channels: JSONObject? = null) =
        PackagedPageEffect.of(id, id.substringAfterLast('.').replaceFirstChar { it.uppercase() }, 0f, "center", 0f, 3f, channels, icons)

    private val pulse = effect("dev.example.pulse", icons = JSONObject().put("scale", curve(.25 to .3, .5 to 1.2, .75 to .3, 1 to 1.2)))
    private val tilt = PackagedPageEffect.of("com.mccal.folio.effect.tilt", "Tilt", 18f, "center", .08f, 3.5f)
    private val chosen = LauncherState(pageEffect = PageEffect.CUBE, packagedEffects = listOf(pulse, tilt), packagedEffectId = pulse.id)

    @Test fun `until the person says yes, an effect that may pulse is drawn held one way`() {
        val spec = chosen.pageEffectSpec()!!
        assertTrue(spec.canOscillate)
        assertFalse(spec.icons!!.asWritten)
        assertEquals("the scale only grows", 1.2f, spec.icons!!.scale!![24], 1e-6f)
        assertFalse("a saved effect never confirmed", chosen.oscillationConfirmed(pulse))
        // A confirmation for other curves, or for another id, is no confirmation.
        assertFalse(chosen.copy(oscillationOk = mapOf(pulse.id to "something else")).pageEffectSpec()!!.icons!!.asWritten)
        assertFalse(chosen.copy(oscillationOk = mapOf(tilt.id to pulse.spec.curvesFingerprint())).pageEffectSpec()!!.icons!!.asWritten)
    }

    @Test fun `after the person says yes, the curves are drawn as written`() {
        val allowed = chosen.withOscillationOk(pulse.id)
        assertEquals(mapOf(pulse.id to pulse.spec.curvesFingerprint()), allowed.oscillationOk)
        val spec = allowed.pageEffectSpec()!!
        assertTrue(spec.icons!!.asWritten)
        assertEquals(".3 at three quarters, as written", .3f, spec.icons!!.scale!![24], 1e-6f)
        // An effect that never oscillates is drawn as it always was, confirmation or not.
        val calm = chosen.copy(packagedEffectId = tilt.id, oscillationOk = mapOf(tilt.id to tilt.spec.curvesFingerprint()))
        assertEquals(tilt.spec, calm.pageEffectSpec())
        // Unknown ids change nothing.
        assertEquals(chosen, chosen.withOscillationOk("dev.example.gone"))
    }

    @Test fun `a package update that changes the curves asks again`() {
        val allowed = chosen.withOscillationOk(pulse.id)
        val updated = effect(pulse.id, icons = JSONObject().put("scale", curve(.25 to .3, .5 to 1.2, .75 to .4, 1 to 1.2)))
        val after = allowed.copy(packagedEffects = listOf(updated, tilt))
        assertNotEquals(pulse.spec.curvesFingerprint(), updated.spec.curvesFingerprint())
        assertFalse(after.oscillationConfirmed(updated))
        assertFalse("held one way again", after.pageEffectSpec()!!.icons!!.asWritten)
        // An update that leaves the curves alone (a new name) keeps the yes.
        val renamed = allowed.copy(packagedEffects = listOf(pulse.copy(name = "Pulse 2"), tilt))
        assertTrue(renamed.pageEffectSpec()!!.icons!!.asWritten)
        // Removing the package forgets the yes, so installing it again asks again.
        assertNull(allowed.withoutPackagedEffect(pulse.id).oscillationOk[pulse.id])
    }

    @Test fun `a yes is for the curves as Folio draws them, so a Folio that draws them differently asks again`() {
        val allowed = chosen.withOscillationOk(pulse.id)
        // The same curves read back from Folio's saved copy, as after a restart or a Folio update that draws curves the
        // same way: the same fingerprint, so the yes holds. Nothing about the app's version goes into it.
        val reread = PackagedPageEffect.from(pulse.toJson())!!
        assertEquals(pulse.spec.curvesFingerprint(), reread.spec.curvesFingerprint())
        val updatedApp = allowed.copy(packagedEffects = listOf(reread, tilt))
        assertTrue(updatedApp.oscillationConfirmed(reread))
        assertTrue(updatedApp.pageEffectSpec()!!.icons!!.asWritten)
        // The fingerprint is the curves' under this way of drawing them.
        assertEquals(pulse.spec.fingerprint(PageEffectSpec.RENDER_REVISION), pulse.spec.curvesFingerprint())
        // A yes given under another way of drawing them (an older or newer revision) is no yes: Folio asks again.
        for (revision in listOf(PageEffectSpec.RENDER_REVISION - 1, PageEffectSpec.RENDER_REVISION + 1)) {
            val other = pulse.spec.fingerprint(revision)
            assertNotEquals(pulse.spec.curvesFingerprint(), other)
            val then = chosen.copy(oscillationOk = mapOf(pulse.id to other))
            assertFalse("revision $revision", then.oscillationConfirmed(pulse))
            assertFalse("held one way again, revision $revision", then.pageEffectSpec()!!.icons!!.asWritten)
        }
    }

    @Test fun `Reduce Motion and Safe Mode still turn every effect off, allowed or not`() {
        val allowed = chosen.withOscillationOk(pulse.id)
        assertNull("effects off", allowed.copy(pageEffect = PageEffect.NONE).pageEffectSpec())
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        fun source(name: String) = java.io.File(root, "app/src/main/java/com/mccal/folio/$name").readText()
        assertTrue("Safe Mode sets effects to None", "pageEffect = PageEffect.NONE)" in source("CrashLog.kt").substringAfter("fun effective("))
        // Home works the spec out once per state (chosenEffect) and draws it only past the Reduce Motion check.
        assertTrue("Reduce Motion is checked before the spec is used",
            Regex("""!LocalReduceMotion\.current[^\n]*\n\s+chosenEffect else""").containsMatchIn(source("LauncherScreen.kt")))
        assertTrue("remember(state) { state.pageEffectSpec() }" in source("LauncherScreen.kt"))
    }

    // Compatibility: no effect Folio ships, built in or as an example package, changes because of the check.
    @Test fun `no shipped effect may pulse, so none draws any differently`() {
        for (effect in PageEffect.entries) {
            val spec = effect.spec ?: continue
            assertFalse(effect.name, spec.canOscillate)
            assertEquals(effect.name, spec.icons?.scale?.toList(), spec.withCurvesAsWritten().icons?.scale?.toList())
            assertEquals(effect.name, spec.icons?.rotationZ?.toList(), spec.withCurvesAsWritten().icons?.rotationZ?.toList())
            assertEquals(effect.name, spec.icons?.alpha?.toList(), spec.withCurvesAsWritten().icons?.alpha?.toList())
            assertEquals(effect.name, spec.icons?.translateY?.toList(), spec.withCurvesAsWritten().icons?.translateY?.toList())
        }
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val files = java.io.File(root, "docs").walk().filter { it.name == "effect.json" }.toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val j = JSONObject(file.readText())
            val shipped = PackagedPageEffect.of(file.parentFile.name, file.parentFile.name, j.optDouble("maxRotation").toFloat(),
                j.optString("pivot"), j.optDouble("shrink").toFloat(), j.optDouble("cameraWidths").toFloat(),
                j.optJSONObject("channels"), j.optJSONObject("icons"))
            assertFalse(file.path, shipped.spec.canOscillate)
            assertEquals(file.path, shipped.spec, chosen.copy(packagedEffects = listOf(shipped), packagedEffectId = shipped.id).pageEffectSpec())
        }
    }

    @Test fun `the yes survives a restart but never goes in a backup`() {
        val allowed = chosen.withOscillationOk(pulse.id)
        val back = decodeLauncherState(encodeLauncherState(allowed).toString(), legacyRaw = null)
        assertEquals(allowed.oscillationOk, back.oscillationOk)
        assertTrue(back.pageEffectSpec()!!.icons!!.asWritten)
        assertTrue("oscillationOk" in SETUP_NEVER_KEYS)
        assertTrue(decodeLauncherState(encodeLauncherState(chosen).toString(), legacyRaw = null).oscillationOk.isEmpty())
    }

    private val picked = mutableListOf<String>()
    private val confirmed = mutableListOf<String>()

    private fun show(state: LauncherState) = compose.setContent {
        Column { FlipbookEffects(state, { picked += it.name }, { picked += it }, { confirmed += it }) }
    }

    @Test fun `Flipbook marks an effect that may pulse or flash, and only that one`() {
        show(chosen.copy(packagedEffectId = null))
        compose.onNodeWithText("May pulse or flash").assertExists()
        compose.onNodeWithText("photosensitive epilepsy", substring = true).assertExists()
        // Tilt and the built-ins are one way, so they carry no warning.
        compose.onAllNodesWithTextCount("May pulse or flash", 1)
    }

    @Test fun `choosing it asks first, and cancelling changes nothing`() {
        show(chosen.copy(packagedEffectId = null))
        compose.onNodeWithTag("page-effect-package-${pulse.id}").performClick()
        compose.onNodeWithText("This Effect May Flash").assertExists()
        compose.onNodeWithText("may cause seizures", substring = true).assertExists()
        compose.onNodeWithTag("page-effect-flash-cancel").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), picked)
        assertEquals(emptyList<String>(), confirmed)
        compose.onNodeWithText("This Effect May Flash").assertDoesNotExist()
    }

    @Test fun `saying yes reports the effect to turn on as written`() {
        show(chosen.copy(packagedEffectId = null))
        compose.onNodeWithTag("page-effect-package-${pulse.id}").performClick()
        compose.onNodeWithTag("page-effect-flash-confirm").performClick()
        compose.waitForIdle()
        assertEquals(listOf(pulse.id), confirmed)
        assertEquals(emptyList<String>(), picked)
    }

    @Test fun `a chosen effect not yet allowed can still be allowed, and an allowed one never asks`() {
        show(chosen)
        compose.onNodeWithTag("page-effect-package-${pulse.id}").assertIsSelected()
        compose.onNodeWithText("tap to allow it", substring = true).assertExists()
        compose.onNodeWithTag("page-effect-package-${pulse.id}").performClick()
        compose.onNodeWithText("This Effect May Flash").assertExists()
    }

    @Test fun `an allowed effect is chosen with no question`() {
        show(chosen.copy(packagedEffectId = tilt.id).withOscillationOk(pulse.id))
        compose.onNodeWithText("You allowed it", substring = true).assertExists()
        compose.onNodeWithTag("page-effect-package-${pulse.id}").performClick()
        compose.onNodeWithText("This Effect May Flash").assertDoesNotExist()
        assertEquals(listOf(pulse.id), picked)
    }

    @Test fun `the model saves the yes and chooses the effect in one step`() {
        val model = source("LauncherModel.kt")
        assertTrue("fun confirmOscillatingEffect(id: String) = updateSettings(soon = false) { it.withOscillationOk(id).withPackagedEffect(id) }" in model)
        assertTrue("FlipbookEffects(state, model::setPageEffect, model::setPackagedEffect, model::confirmOscillatingEffect)" in source("CustomizationSheet.kt"))
    }

    private fun source(name: String): String {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        return java.io.File(root, "app/src/main/java/com/mccal/folio/$name").readText()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String, count: Int) =
        assertEquals(count, onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size)
}
