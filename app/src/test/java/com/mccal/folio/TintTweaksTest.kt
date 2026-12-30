package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Palette's and Afterglow's settings, and that words stay readable at every one of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TintTweaksTest {
    @get:Rule val compose = createComposeRule()
    private val none = emptyMap<String, Map<String, String>>()
    private val colors = listOf(Color.Yellow, Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.White, Color(0xFFE8553B), Color(0xFF102040))
    private fun set(tweak: String, vararg values: Pair<String, String>) = TweakOptions.change(none, tweak, values.toMap())

    @Test fun `nobody who never opened the pages sees a change`() {
        val tints = tintOptionsFor(LauncherState(), wide = false)
        assertTrue(tints.notifications && tints.appMenu && tints.islandNotifications && tints.media && tints.mediaIsland)
        assertEquals(1f, tints.palette)
        assertEquals(emptySet<String>(), tints.plain)
        assertEquals(AlbumTint(), tints.album)
        for (color in colors) assertEquals(color.copy(alpha = MEDIA_TINT_ALPHA).let { mediaCardColor(Color.Transparent, color) }, mediaCardColor(Color.Transparent, color, albumTint(none)))
    }

    @Test fun `words stay readable at every strength of both`() {
        for (strength in listOf("subtle", "balanced", "rich")) for (color in colors) for (amount in listOf(PALETTE_CARD, PALETTE_PANEL)) {
            val tint = paletteTint(FolioGlass.card, color, amount * paletteStrength(set(PALETTE_ID, "strength" to strength)))
            assertTrue("$strength $color", quietContrast(tint) >= 4.5f)
        }
        for (look in listOf("album", "soft")) for (strength in listOf("40", "60", "80", "100")) for (color in colors) {
            val card = mediaCardColor(Color.White.copy(alpha = .08f), color, albumTint(set(AFTERGLOW_ID, "look" to look, "strength" to strength)))
            assertTrue("$look $strength $color", whiteContrast(card.compositeOver(Color.White)) >= 4.5f)
        }
    }

    @Test fun `more strength is more color, and Soft is less`() {
        fun color(c: Color) = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
        val red = Color(0xFFB03020)
        fun palette(strength: String) = color(paletteTint(FolioGlass.card, red, PALETTE_CARD * paletteStrength(set(PALETTE_ID, "strength" to strength))))
        assertTrue(palette("subtle") < palette("balanced") && palette("balanced") < palette("rich"))
        fun card(vararg values: Pair<String, String>) = color(mediaCardColor(Color.Transparent, red, albumTint(set(AFTERGLOW_ID, *values))))
        assertTrue(card("strength" to "40") < card("strength" to "80") && card("strength" to "80") < card())
        assertTrue(card("look" to "soft") < card())
    }

    @Test fun `apps are kept as package names, and anything else is refused`() {
        val some = set(PALETTE_ID, "plain" to TweakOptions.appsValue(listOf("com.example.bank", "com.example.mail", "com.example.bank")))
        assertEquals(setOf("com.example.bank", "com.example.mail"), TweakOptions.apps(some, PALETTE_ID, "plain"))
        assertEquals(setOf("com.example.bank", "com.example.mail"), tintOptionsFor(LauncherState(tweakOptions = some), wide = true).plain)
        assertEquals("none left is the same as never picked", none, TweakOptions.set(some, PALETTE_ID, "plain", ""))
        for (bad in listOf("bank", "com.example.bank,", "com example", "<b>.x", (1..101).joinToString(",") { "com.example.a$it" })) assertEquals(bad, some, TweakOptions.set(some, PALETTE_ID, "plain", bad))
    }

    @Test fun `StandBy's clock follows the album only when asked, with both tweaks on`() {
        fun config(state: LauncherState) = resolveStandByConfig(state, gateOpen = true, onCover = true)
        val both = LauncherState(installedTweaks = setOf(STANDBY2_ID, AFTERGLOW_ID), standBy2 = true)
        assertFalse(config(both).clockFollowsAlbum)
        val asked = both.copy(tweakOptions = set(AFTERGLOW_ID, "standby" to "on"))
        assertTrue(config(asked).clockFollowsAlbum)
        assertFalse(config(asked.copy(tintMedia = false)).clockFollowsAlbum)
        assertEquals(StandByEffectiveConfig.LEGACY_0_6_9, config(asked.copy(standBy2 = false)))
    }

    @Test fun `picking an app to leave plain counts at once, and unpicking it does too`() {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val apps = listOf("Bank", "Mail").map { AppEntry("com.example.${it.lowercase()}/.Main", it, bitmap) }
        var picked by mutableStateOf(emptySet<String>())
        compose.setContent { TweakAppsRow("Leave these plain", apps, picked, "plain", enabled = true) { picked = it } }
        compose.onNodeWithText("None").assertIsDisplayed()
        compose.onNodeWithTag("plain").performClick()
        compose.onNodeWithText("Bank").performClick()
        compose.runOnIdle { assertEquals(setOf("com.example.bank"), picked) }
        compose.onNodeWithText("Bank").performClick()
        compose.runOnIdle { assertEquals(emptySet<String>(), picked) }
    }

    @Test fun `both pictures draw with no apps and nothing playing, large and kept small`() {
        var tall by mutableStateOf(260.dp)
        compose.setContent {
            Box(Modifier.width(380.dp).height(tall)) { PalettePreview(LauncherState(), null) }
            Box(Modifier.width(380.dp).height(tall)) { AfterglowPreview(LauncherState(), null) }
        }
        compose.onNodeWithTag("palette-preview").assertExists()
        compose.runOnIdle { tall = 90.dp }
        compose.onNodeWithTag("afterglow-preview").assertExists()
    }
}
