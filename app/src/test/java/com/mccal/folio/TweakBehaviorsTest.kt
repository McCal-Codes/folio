package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import com.mccal.folio.duet.DuetOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the built-in tweaks do where two rules meet: a filter and Clear, a drag and the dock's swell, a bright icon and gray words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TweakBehaviorsTest {
    @get:Rule val compose = createComposeRule()

    private fun note(key: String, app: String, clearable: Boolean = true) =
        NotificationItem(key, app, app, null, key, null, 0L, clearable, null)

    @Test fun `Clear takes only the app shown, and never what can't be cleared`() {
        val items = listOf(note("a1", "a"), note("a2", "a", clearable = false), note("b1", "b"))
        assertEquals(listOf("a1"), clearableShown(items, "a").map { it.key })
        assertEquals(listOf("a1", "b1"), clearableShown(items, null).map { it.key })
        assertTrue(clearableShown(listOf(note("a2", "a", clearable = false), note("b1", "b")), "a").isEmpty())
    }

    @Test fun `the dock swells under a finger on it and stops once the finger has left`() {
        // Four places of 100 in a side dock 80 wide.
        fun at(x: Float, y: Float) = dockSwellAt(Offset(x, y), horizontal = false, width = 80f, height = 400f, place = 100f)
        assertEquals(150f, at(40f, 150f))
        assertEquals("a little past the end is still the last app", 399f, at(40f, 430f))
        assertNull("past the end", at(40f, 470f))
        assertNull("above the first app", at(40f, -60f))
        assertNull("off the side, onto Home", at(200f, 150f))
        // The bottom bar runs the other way.
        assertEquals(150f, dockSwellAt(Offset(150f, 40f), horizontal = true, width = 400f, height = 80f, place = 100f))
        assertNull(dockSwellAt(Offset(150f, -200f), horizontal = true, width = 400f, height = 80f, place = 100f))
    }

    @Test fun `quiet words stay readable on every Palette surface, whatever the icon's color`() {
        val surfaces = mapOf(
            "menu" to (FolioColors.PopoverSurface.copy(alpha = .96f) to .45f),
            "panel" to (FolioColors.PopoverSurface.copy(alpha = .97f) to .45f),
            "island" to (FolioColors.SurfaceLowest to .45f),
            "card" to (FolioGlass.card to .32f),
        )
        val accents = listOf(0xFFFFFC00, 0xFF25D366, 0xFFFFFFFF, 0xFF00FFFF, 0xFFFF9500, 0xFF0A84FF, 0xFFFF3B30).map { Color(it) }
        for ((name, surface) in surfaces) {
            val (base, amount) = surface
            assertEquals("no color leaves the $name alone", base, paletteTint(base, null, amount))
            for (accent in accents) {
                val tint = paletteTint(base, accent, amount)
                assertTrue("$name on $accent: ${quietContrast(tint)}", quietContrast(tint) >= 4.5f)
                assertEquals("$name keeps its own see-through", base.alpha, tint.alpha, .01f)
            }
        }
    }

    @Test fun `a color that is dark enough already is not deepened`() {
        val navy = Color(0xFF14213D)
        assertEquals(mixColor(FolioColors.SurfaceLowest, navy, .45f), paletteTint(FolioColors.SurfaceLowest, navy, .45f))
    }

    @Test fun `Reset keeps a tweak on and puts back what its page shows`() {
        val scopes = FeatureScopes.set(emptyMap(), "dockMagnify", FolioScreen.COVER, ScopeValue.OFF)
        val harborline = LauncherState(dockMagnify = true, featureScopes = scopes, tweakOptions = mapOf("dockMagnify" to mapOf("amount" to "strong")))
            .withTweakReset("dockMagnify")
        assertTrue(harborline.dockMagnify)
        assertTrue(harborline.featureScopes.isEmpty() && harborline.tweakOptions.isEmpty())

        val duet = LauncherState(foldEffect = true, foldIntensity = .5f, foldSnapshot = true, duet = DuetOptions(frost = .2f, direction = "open"))
            .withTweakReset(DUET_ID)
        assertTrue(duet.foldEffect)
        assertEquals(DuetOptions(), duet.duet)
        assertEquals(1f, duet.foldIntensity)
        assertTrue(!duet.foldSnapshot)
    }

    @Test fun `Reset puts Flipbook back on the cube, and leaves it off when it was off`() {
        val other = PageEffect.CHOICES.first { it != PageEffect.CUBE }
        assertEquals(PageEffect.CUBE, LauncherState().withPageEffect(other).withTweakReset("pageEffects").pageEffect)
        val off = LauncherState().withPageEffect(other).withPageEffectOn(false).withTweakReset("pageEffects")
        assertEquals(PageEffect.NONE, off.pageEffect)
        assertEquals(PageEffect.CUBE, off.lastPageEffect)
    }

    @Test fun `music keeps the island green while Afterglow is off there`() {
        val red = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE8553B.toInt()) }
        BadgeAccents.of(red)
        val seen = mutableMapOf<Boolean, Color>()
        compose.setContent {
            for (on in listOf(true, false)) CompositionLocalProvider(LocalTintOptions provides TintOptions(mediaIsland = on)) { seen[on] = musicAccent(red) }
        }
        compose.waitForIdle()
        assertEquals(IslandGreen, seen[false])
        assertNotEquals(IslandGreen, seen[true])
    }
}
