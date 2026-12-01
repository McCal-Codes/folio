package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Three screens across the UI matrix (UiMatrix.kt): every window, text size and locale. Each test renders one screen in one
 * configuration and fails on a layout defect that is not in [KNOWN_GAPS].
 *
 * Add a screen: write a `@Test fun` that calls [check] with a short screen name and the composable, run it, and either
 * fix what it finds or add each real defect to [KNOWN_GAPS] with its reason and the branch that fixes it (testing.md).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiMatrixScreensTest(private val config: UiConfig) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun configs(): List<Array<Any>> = UiMatrix.configs.map { arrayOf(it) }

        private const val LARGE_TEXT_RTL = "fix/large-text-rtl-polish"
        private const val MENU_ROW_ONE_LINE = "MenuRow is one line, so a long (en-XA) or 200% label ends in an ellipsis"
        private const val MENU_ROW_SQUEEZED = "IosMenuRow gives its value the room first and squeezes the title until it breaks letter by letter"
        private const val SWITCH_TARGET = "IosSwitch is a 51 x 31 dp tap target and the row around it does not toggle (A11Y-1)"

        /**
         * Defects on main on 1 Dec 2026 (b12d4db0); see KnownUiGap. Each count is exact, so a new defect or a fixed one
         * fails until this list is updated. Checked for typos by the last test.
         */
        internal val KNOWN_GAPS: List<KnownUiGap> = listOf(
            KnownUiGap("home-edit-menu", "cover-100-xa", UiDefectKind.TEXT_CUT, 4, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "cover-200-en", UiDefectKind.TEXT_CUT, 3, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "cover-200-xa", UiDefectKind.TEXT_CUT, 8, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "cover-200-xb", UiDefectKind.TEXT_CUT, 3, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "inner-100-xa", UiDefectKind.TEXT_CUT, 4, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "inner-200-en", UiDefectKind.TEXT_CUT, 3, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "inner-200-xa", UiDefectKind.TEXT_CUT, 8, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("home-edit-menu", "inner-200-xb", UiDefectKind.TEXT_CUT, 3, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "cover-100-xa", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "cover-200-en", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "cover-200-xa", UiDefectKind.TEXT_CUT, 2, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "cover-200-xb", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "inner-100-xa", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "inner-200-en", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "inner-200-xa", UiDefectKind.TEXT_CUT, 2, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("app-menu", "inner-200-xb", UiDefectKind.TEXT_CUT, 1, MENU_ROW_ONE_LINE, LARGE_TEXT_RTL),
            KnownUiGap("search-settings", "cover-200-xa", UiDefectKind.MID_WORD_BREAK, 20, MENU_ROW_SQUEEZED, LARGE_TEXT_RTL),
            KnownUiGap("search-settings", "cover-200-xa", UiDefectKind.TEXT_CUT, 1, MENU_ROW_SQUEEZED, LARGE_TEXT_RTL),
        ) + UiMatrix.configs.map { KnownUiGap("search-settings", it.name, UiDefectKind.SMALL_TARGET, 8, SWITCH_TARGET, "none yet, needs its own change") }

        internal val SCREENS = setOf("home-edit-menu", "app-menu", "search-settings")
    }

    private val compose = uiMatrixComposeRule()
    @get:Rule val rules: TestRule = uiMatrixRules(config, compose)

    private fun check(screen: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val found = compose.renderUiMatrix(screen, config, content)
        assertOnlyKnownUiGaps(screen, config, found, KNOWN_GAPS)
    }

    /** Home's Edit menu (LauncherActionSheet.kt), with both page rows, as while icons wiggle on a page that can be removed. */
    @Test fun homeEditMenu() = check("home-edit-menu") {
        HomeEditMenu(anchor = null, onDismiss = {}, onWidgets = {}, onWallpaper = {}, onPhoto = {}, onLook = {}, onCustomize = {},
            onPageOverview = {}, onAddPage = {}, onRemovePage = {})
    }

    /** The app hold menu on Home (AppContextMenu.kt), with Folio's own rows. */
    @Test fun appMenu() = check("app-menu") {
        val app = AppEntry("com.example.notes/.Main", "Notes", Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888))
        AppContextMenu(app, onHome = true, hidden = false, onDismiss = {}, onMove = {}, onAddOrRemove = {}, onCreateFolder = {},
            onWidgets = {}, onToggleHidden = {}, onInfo = {}, onRename = {}, onRemoveApp = {})
    }

    /** Settings › Search & App Library's rows, built from the same row composables the page uses (CustomizationSheet.kt). */
    @Test fun searchSettings() = check("search-settings") {
        androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) { Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SettingsCard(stringResource(R.string.spotlight)) {
                    IosMenuRow(stringResource(R.string.search_with_enter),
                        listOf("GOOGLE" to stringResource(R.string.google_no_ai), "DUCKDUCKGO" to stringResource(R.string.duckduckgo)), "GOOGLE", {}, tag = "search-engine")
                    SpotlightSection.entries.forEach { SettingsSwitch(stringResource(it.title), true, {}, "spotlight-${it.name.lowercase()}") }
                }
                SettingsCard(stringResource(R.string.suggestions)) {
                    CardAction(stringResource(R.string.clear_suggestions_history), destructive = true, onClick = {})
                    CardNote(stringResource(R.string.suggestions_start_again_from_now))
                }
                SettingsCard(stringResource(R.string.app_library)) {
                    SettingsSwitch(stringResource(R.string.group_apps_into_categories), true, {}, "library-categories-switch")
                    SettingsSwitch(stringResource(R.string.add_new_apps_to_home_screen), false, {}, "add-new-apps-switch")
                    CardNote(stringResource(R.string.off_new_downloads_go_to_the_app_library))
                }
                SettingsCard(stringResource(R.string.search)) {
                    SettingsSwitch(stringResource(R.string.search_button_opens_the_google_app), false, {}, "google-search-switch")
                    CardNote(stringResource(R.string.when_off_the_search_button_opens_spotlig))
                }
            }
        } }
    }

    /** Every known gap names a screen and a configuration that exist, so a typo can't hide a defect. */
    @Test fun knownGapsNameRealScreensAndConfigs() {
        val names = UiMatrix.configs.map { it.name }.toSet()
        KNOWN_GAPS.forEach { gap ->
            assertTrue("$gap: unknown screen", gap.screen in SCREENS)
            assertTrue("$gap: unknown configuration", gap.config in names)
            assertTrue("$gap: needs a reason and the branch that fixes it", gap.reason.isNotBlank() && gap.fixedBy.isNotBlank() && gap.count > 0)
        }
    }
}
