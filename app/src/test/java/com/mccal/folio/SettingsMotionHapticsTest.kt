package com.mccal.folio

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SettingsMotionHapticsTest {
    @get:Rule val compose = createComposeRule()

    private object Real : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    }

    @Test fun `deeper pages move forward and Back moves backward`() {
        assertEquals(1, settingsPageDirection(CustomizationPage.OVERVIEW, CustomizationPage.GENERAL))
        assertEquals(1, settingsPageDirection(CustomizationPage.GENERAL, CustomizationPage.BACKUP))
        assertEquals(-1, settingsPageDirection(CustomizationPage.BACKUP, CustomizationPage.GENERAL))
        assertEquals(-1, settingsPageDirection(CustomizationPage.BACKUP, CustomizationPage.OVERVIEW))
        assertEquals(1, settingsPageDirection(CustomizationPage.GESTURES, CustomizationPage.FOLD))
        assertEquals(0, settingsPageDirection(CustomizationPage.FOLD, CustomizationPage.FOLD))
    }

    @Test fun `every page opens deeper from its parent and goes back to it`() {
        for (page in CustomizationPage.entries) if (page != CustomizationPage.OVERVIEW) {
            assertEquals("$page opens deeper", 1, settingsPageDirection(page.parent, page))
            assertEquals("$page goes back", -1, settingsPageDirection(page, page.parent))
        }
    }

    @Test fun `hapticOff is empty by default and survives a backup round trip`() {
        assertTrue(LauncherState(loading = false).hapticOff.isEmpty())
        val state = LauncherState(loading = false, hapticOff = setOf(HapticSurface.DOCK, HapticSurface.SPOTLIGHT))
        val restored = decodeSetup(JSONObject(encodeSetup(state, emptyMap(), null, null, emptyList()).toString())).state
        assertEquals(setOf(HapticSurface.DOCK, HapticSurface.SPOTLIGHT),
            withRestoredSettings(LauncherState(loading = false), restored, emptyMap()).hapticOff)
        val none = decodeSetup(JSONObject(encodeSetup(LauncherState(loading = false), emptyMap(), null, null, emptyList()).toString())).state
        assertTrue(withRestoredSettings(state, none, emptyMap()).hapticOff.isEmpty())
    }

    @Test fun `unknown haptic areas in a backup are ignored`() {
        assertEquals(setOf(HapticSurface.DOCK), hapticOffFromJson(JSONArray(listOf("DOCK", "FUTURE_AREA"))))
        assertTrue(hapticOffFromJson(null).isEmpty())
    }

    @Test fun `a switched off area gets no haptics and the others keep them`() {
        var home: HapticFeedback? = null
        var dock: HapticFeedback? = null
        compose.setContent {
            CompositionLocalProvider(LocalSurfaceHaptics provides Real, LocalHapticFeedback provides Real) {
                val off = setOf(HapticSurface.DOCK)
                HapticSurfaceHost(HapticSurface.HOME, off) {
                    home = LocalHapticFeedback.current
                    HapticSurfaceHost(HapticSurface.DOCK, off) { dock = LocalHapticFeedback.current }
                }
            }
        }
        compose.waitForIdle()
        assertSame(Real, home)
        assertSame(NoHaptics, dock)
    }

    @Test fun `with the master switch off an area that is on stays silent`() {
        var seen: HapticFeedback? = null
        compose.setContent {
            CompositionLocalProvider(LocalSurfaceHaptics provides NoHaptics, LocalHapticFeedback provides NoHaptics) {
                HapticSurfaceHost(HapticSurface.HOME, emptySet()) { seen = LocalHapticFeedback.current }
            }
        }
        compose.waitForIdle()
        assertSame(NoHaptics, seen)
    }

    @Test fun `a reveal comes and goes at once under Reduce Motion`() {
        var visible by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Column { SettingsReveal(visible) { Text("row", Modifier.testTag("row")) } }
            }
        }
        compose.waitForIdle()
        assertEquals(0, compose.count("row"))
        visible = true
        compose.waitForIdle()
        assertEquals(1, compose.count("row"))
        visible = false
        compose.waitForIdle()
        assertEquals(0, compose.count("row"))
    }

    private fun ComposeContentTestRule.count(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
}
