package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mccal.folio.market.MarketLook
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Market's package page and Installed tab through the UI matrix's layout checks (UiMatrix.kt): nothing cut off, no word
 * broken in the middle, no tap target under 48 dp. The window is as tall as the whole page, so every part of it is checked.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarketUiMatrixTest(private val config: UiConfig) {
    companion object {
        private const val TALL = 3200

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun configs(): List<Array<Any>> = UiMatrix.configs.filter { it.widthDp < 500 || it.fontScale == 1f }
            .map { arrayOf(it.copy(heightDp = TALL)) }

        /**
         * The tab bar keeps each label on one line. They fit in English, Korean and Chinese; only the accented pseudolocale,
         * which makes a one-word label three words long, is cut.
         */
        private val SCREENS = listOf("market-page", "market-page-classic", "market-installed")
        private val KNOWN_GAPS = SCREENS.flatMap { screen ->
            UiMatrix.configs.filter { it.name.endsWith("-xa") }.map {
                KnownUiGap(screen, it.name, UiDefectKind.TEXT_CUT, 5, "tab bar labels are one line, and this pseudolocale triples a one-word label", "none needed for the shipped languages")
            }
        }
    }

    private val compose = uiMatrixComposeRule()
    @get:Rule val rules: TestRule = uiMatrixRules(config, compose)

    private class Launcher : MarketLauncher {
        override var state = LauncherState()
        override fun installTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks + feature.id) }
        override fun removeTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks - feature.id) }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    private fun open(look: MarketLook): MarketSession {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val session = MarketSession(context, Launcher(), kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.prefs.updatesQuestionSeen = true
        session.prefs.look = look
        compose.setContent {
            androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { MarketScreen(session, emptySet(), onClose = {}) }
            }
        }
        compose.waitForIdle()
        return session
    }

    private fun check(screen: String) {
        compose.waitForIdle()
        captureScreenRoboImage("${UiMatrix.OUTPUT_DIR}/${screen}_${config.name}.png")
        val density = compose.activity.resources.displayMetrics.density
        val window = compose.activity.resources.configuration.let { it.screenWidthDp * density to it.screenHeightDp * density }
        val found = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { uiDefects(it, density, window) }
        assertOnlyKnownUiGaps(screen, config, found, KNOWN_GAPS)
    }

    private fun page(screen: String, look: MarketLook) {
        open(look)
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithTag("market-search").performTextInput("Flipbook")
        compose.waitForIdle()
        compose.onAllNodes(hasText("Flipbook") and !hasSetTextAction()).onLast().performClick()
        check(screen)
    }

    @Test fun packagePage() = page("market-page", MarketLook.SILEO)

    @Test fun packagePageClassic() = page("market-page-classic", MarketLook.CLASSIC)

    @Test fun installedTab() {
        open(MarketLook.SILEO)
        compose.onNodeWithTag("market-tab-installed").performClick()
        check("market-installed")
    }
}
