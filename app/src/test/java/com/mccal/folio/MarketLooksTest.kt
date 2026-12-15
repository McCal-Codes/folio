package com.mccal.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.MarketLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Market's Look setting: Classic is the store as it was, and only another look shows the banner carousel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketLooksTest {
    @get:Rule val compose = createComposeRule()

    private class NoopLauncher : MarketLauncher {
        override var state = LauncherState()
        override fun installTweak(feature: TweakFeature) = Unit
        override fun removeTweak(feature: TweakFeature) = Unit
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    private fun session(look: MarketLook?): MarketSession {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        return MarketSession(context, NoopLauncher(), kotlinx.coroutines.Dispatchers.Unconfined).also {
            it.prefs.introductionSeen = true
            // Past the first-run guide and the updates question, so the store itself is on screen.
            it.prefs.packageGuideSeen = true
            it.prefs.updatesQuestionSeen = true
            if (look != null) it.prefs.look = look
        }
    }

    /**
     * What TalkBack hears under Folio's own banners (docs/sdk/source/index.json). Their titles are just package names,
     * which Featured's lists show too, so the carousel is found by its page count instead.
     */
    private val bannerPages: String get() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val count = org.json.JSONObject(java.io.File(root, "docs/sdk/source/index.json").readText()).getJSONObject("banners").getJSONArray("items").length()
        return "Featured, page 1 of $count"
    }

    @Test fun `Classic keeps the values the Market drew with before looks`() {
        val classic = MarketLookStyle.CLASSIC
        assertTrue(classic.classic)
        assertEquals(30, classic.titleSize)
        assertEquals(44, classic.iconSize)
        assertEquals(FolioRadius.GROUP, classic.groupRadius)
        assertFalse("Classic has no banner carousel", classic.bannerCarousel)
        assertEquals(MarketLookStyle.PageHeader.BAND, classic.pageHeader)
        assertEquals(MarketLookStyle.Action.TEXT, classic.action)
        assertEquals(MarketLookStyle.Rows.FLAT, classic.rows)
        assertEquals(classic, MarketLookStyle.of(MarketLook.CLASSIC))
    }

    @Test fun `a new install draws Classic, with no banners`() {
        val session = session(look = null)
        assertEquals(MarketLook.CLASSIC, session.prefs.look)
        compose.setContent { MarketScreen(session = session, installedTweaks = emptySet(), onClose = {}) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription(bannerPages).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `the Sileo look shows the source's banners on Featured`() {
        val session = session(MarketLook.SILEO)
        compose.setContent { MarketScreen(session = session, installedTweaks = emptySet(), onClose = {}) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription(bannerPages).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `the iOS look keeps Featured as it was`() {
        val session = session(MarketLook.IOS)
        compose.setContent { MarketScreen(session = session, installedTweaks = emptySet(), onClose = {}) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription(bannerPages).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `picking a look saves it`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val prefs = rememberedMarketPrefs(context)
        var look by androidx.compose.runtime.mutableStateOf(prefs.look)
        compose.setContent { MarketLookPicker(look, { chosen -> look = chosen; prefs.look = chosen }) }
        compose.onNodeWithTag("market-look-material").performClick()
        compose.waitForIdle()
        assertEquals(MarketLook.MATERIAL, rememberedMarketPrefs(context).look)
        compose.onNodeWithTag("market-look-classic").performClick()
        compose.waitForIdle()
        assertEquals(MarketLook.CLASSIC, rememberedMarketPrefs(context).look)
    }
}
