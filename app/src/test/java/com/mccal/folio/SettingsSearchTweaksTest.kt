package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings search finds tweaks by name, by what they're based on, and by what they do.
 *
 * Until 0.6.7.2 the index held only pages, so searching "flipbook" found nothing even with Flipbook installed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsSearchTweaksTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun found(query: String) = searchableTweaks(context)
        .filter { (tweak, keywords) -> settingsMatches(query, tweak.name, keywords) }.map { it.first.name }

    @Test fun `a tweak is found by its name`() {
        assertEquals(listOf("Cabinet"), found("cabinet"))
        assertEquals(listOf("Roll Call"), found("roll call"))
    }

    @Test fun `a tweak is found by the tweak it's based on, and by what it does`() {
        assertEquals(listOf("Cabinet"), found("velox"))
        assertTrue(found("shortcuts").contains("Cabinet"))
    }

    @Test fun `every tweak on offer can be searched for`() {
        val offered = visibleTweaks(context)
        assertTrue(offered.isNotEmpty())
        offered.forEach { assertTrue("${it.name} isn't searchable", found(it.name).contains(it.name)) }
    }

    // Page Effects moved from Settings › Gestures onto Flipbook's page in 0.6.8, so searching the old name finds it.
    @Test fun `Flipbook is found by Page Effects, the name of the row it replaced`() {
        assertTrue(found("page effects").contains("Flipbook"))
    }

    @Test fun `the Tweak Library row counts what is left to get, and says nothing when all are added`() {
        assertEquals(8, tweaksLeftToGet(offered = 8, added = 0))
        assertEquals(1, tweaksLeftToGet(offered = 8, added = 7))
        // "0 available" beside a library that lists eight read as an empty library.
        assertEquals(null, tweaksLeftToGet(offered = 8, added = 8))
        assertEquals("a tweak added before it was gated still counts as added", null, tweaksLeftToGet(offered = 7, added = 8))
    }

    private fun settings(query: String, options: Map<String, Map<String, String>> = emptyMap()) =
        searchableTweakOptions(context, options).filter { it.matches(query) }.map { it.tweak.name to it.label }

    @Test fun `a tweak's own settings are found, with the tweak they belong to`() {
        assertTrue("StandBy 2" to context.getString(R.string.standby2_night_brightness) in settings("night brightness"))
        assertTrue("by one of its choices", settings("dim clock").any { it.first == "StandBy 2" })
        assertTrue(settings("screen time").any { it.first == "Cabinet" })
        val named = settings("palette cards")
        assertTrue("a tweak's name narrows it: $named", named.isNotEmpty() && named.all { it.first == "Palette" })
        assertTrue("the name alone finds the tweak, not all it has", settings("standby").none { it.first == "StandBy 2" })
    }

    @Test fun `a setting that isn't on the page now isn't offered`() {
        val label = context.getString(R.string.standby2_idle_after)
        assertTrue(settings(label).none { it.second == label })
        assertTrue(settings(label, mapOf(STANDBY2_ID to mapOf("idle" to "dim"))).any { it.second == label })
        // This test phone has no hinge, so the light on the table could never shine.
        assertEquals(emptyList<Any>(), settings(context.getString(R.string.standby2_tent_on)))
        assertTrue(settings(context.getString(R.string.standby2_ambient_lamp)).none { it.second == context.getString(R.string.standby2_ambient_lamp) })
    }

    @Test fun `a fold without a hinge sensor is offered the ambient light, not the tent's`() {
        noteFoldSeen(context)
        val lamp = context.getString(R.string.standby2_ambient_lamp)
        assertTrue(settings(lamp).any { it.second == lamp })
        assertEquals(emptyList<Any>(), settings(context.getString(R.string.standby2_tent_on)))
    }
}
