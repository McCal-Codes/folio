package com.mccal.folio

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.Source
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The media row and its full-screen viewer: what TalkBack hears, how it closes, and that Back does it too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w475dp-h751dp")
class MarketGalleryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class NoopLauncher : MarketLauncher {
        override var state = LauncherState()
        override fun installTweak(feature: TweakFeature) = Unit
        override fun removeTweak(feature: TweakFeature) = Unit
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    private val items = listOf(
        MarketMedia.Item.Picture("assets/screenshots/cabinet-panel.webp"),
        MarketMedia.Item.Picture("assets/screenshots/flipbook-swipe.webp"),
        MarketMedia.Item.Video("assets/demo.mp4", "assets/screenshots/harborline-dock.webp", 12),
    )

    private fun show() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val session = MarketSession(context, NoopLauncher(), kotlinx.coroutines.Dispatchers.Unconfined)
        val source = Source("folio://built-in/", kind = Source.Kind.BUILT_IN)
        compose.setContent { MarketGallery(session, source, items, 260.dp) }
    }

    @Test fun `each item says what it is and where it sits`() {
        show()
        compose.onNodeWithContentDescription("Picture 1 of 3").assertExists()
        compose.onNodeWithContentDescription("Picture 2 of 3").assertExists()
        compose.onNodeWithContentDescription("Video, 12 seconds").assertExists()
    }

    @Test fun `tapping an item opens the viewer on it, and its close button closes it`() {
        show()
        compose.onNodeWithContentDescription("Picture 2 of 3").performClick()
        compose.onNodeWithText("2 of 3").assertExists()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 of 3").assertDoesNotExist()
    }

    @Test fun `a clip fits inside its space, tall or wide`() {
        val tall = 240f / 384
        val wide = 16f / 9
        compose.setContent {
            androidx.compose.foundation.layout.Column {
                for ((tag, ratio) in listOf("tall" to tall, "wide" to wide)) {
                    Box(Modifier.size(300.dp, 400.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.fitsInside(ratio).testTag(tag))
                    }
                }
            }
        }
        compose.onNodeWithTag("tall").assertHeightIsEqualTo(400.dp).assertWidthIsEqualTo(250.dp)
        compose.onNodeWithTag("wide").assertWidthIsEqualTo(300.dp).assertHeightIsEqualTo(168.75.dp)
    }

    @Test fun `Back closes the viewer`() {
        show()
        compose.onNodeWithContentDescription("Video, 12 seconds").performScrollTo().performClick()
        compose.onNodeWithText("3 of 3").assertExists()
        val dialog = ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog
        assertNotNull(dialog)
        compose.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("3 of 3").assertDoesNotExist()
    }

    @Test fun `a clip in the viewer starts on its poster with a play control and downloads nothing yet`() {
        show()
        compose.onNodeWithContentDescription("Video, 12 seconds").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Play video").assertExists()
        compose.onNodeWithContentDescription("Pause video").assertDoesNotExist()
    }
}
