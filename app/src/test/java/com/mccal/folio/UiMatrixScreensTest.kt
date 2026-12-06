package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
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

        private const val SWITCH_TARGET = "IosSwitch is a 51 x 31 dp tap target and the row around it does not toggle (A11Y-1)"

        /**
         * Defects on main on 1 Dec 2026 (df48baa2, after the large text and right-to-left fixes landed); see KnownUiGap.
         * Each count is exact, so a new defect or a fixed one
         * fails until this list is updated. Checked for typos by the last test.
         */
        private const val SEGMENT_TARGET = "IosSegmented's segments are 32 dp tall at normal text size, in every place Folio uses it (A11Y-1)"

        internal val KNOWN_GAPS: List<KnownUiGap> =
            UiMatrix.configs.map { KnownUiGap("search-settings", it.name, UiDefectKind.SMALL_TARGET, 8, SWITCH_TARGET, "none yet, needs its own change") } +
            // The Liquid Glass sheet's Look, Color and More tabs are one segmented control: three segments on each page.
            listOf("liquid-glass-look", "liquid-glass-color", "liquid-glass-more").flatMap { screen ->
                UiMatrix.configs.filter { it.fontScale == 1f }.map { KnownUiGap(screen, it.name, UiDefectKind.SMALL_TARGET, 3, SEGMENT_TARGET, "none yet, needs its own change") }
            }

        internal val SCREENS = setOf("home-edit-menu", "app-menu", "search-settings", "whats-new", "whats-new-fixes", "tint-swatches", "folder-colors",
            "liquid-glass-look", "liquid-glass-color", "liquid-glass-more")

        /**
         * A beta's notes written by the 90-character rule (REL-41), with an earlier beta and an older release for Version
         * History. The lines are 0.7.0 beta 7's titles with a short first sentence each, as the Mockup Lab scene has them.
         */
        private val SHORT_NOTES = WhatsNew.parse("""
            ## [0.7.0] - Unreleased
            ### Added
            - **A backup brings back your whole setup:** Save Backup now also keeps your settings, wallpaper and Market sources. Restoring puts all of it back in one step. <!-- beta 8 -->
            - **Import from Nova Launcher:** Bring your Home pages, folders and dock across from a Nova backup file. <!-- beta 8 -->
            - **Stories on Home:** The Discover widget shows real news stories from Google News. <!-- beta 8 -->
            - **Change an app's category:** Hold an app in the App Library, then More › Change Category. <!-- beta 8 -->
            - **Recently Added in the App Library:** A tile shows up to eight apps installed in the last 30 days. <!-- beta 8 -->
            - **Dual-screen fold:** An experiment on the Duet page, off until you turn it on. <!-- beta 7 -->
            ### Changed
            - **Toggles carry the way pages turn:** In Control Center edit mode, holding a toggle at the bottom carries it to the next page. <!-- beta 8 -->
            ### Fixed
            - **Black strip during a fold:** The strip along the bottom of the screen no longer turns black while the phone is folding. <!-- beta 8 -->
            - **Privacy & Permissions:** The banking note and long "Used by" lines no longer run into other text. <!-- beta 8 -->
            - **Back from the Market:** Opened from Settings, the Market now goes back to its page in Settings. <!-- beta 7 -->
            ### For testers
            - **Folio Dev lists the beta so far:** The This build page lists each change in the beta being built. <!-- beta 8 -->
            ## [0.6.9] - 2026-10-31
            ### Added
            - **Crackgate:** A pretend hinge glitch, off until you turn it on.
        """.trimIndent())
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

    /** The Tinted icons' color swatches (CustomizeHomeSheet.kt), shared by Customize and Settings: each a 48 dp target (A11Y-1). */
    @Test fun tintSwatches() = check("tint-swatches") {
        androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) { Box(Modifier.fillMaxSize().background(Color.Black)) {
            IconTintSwatches(fromWallpaper = false, tint = FolioColors.Value.Warning, onWallpaper = {}, onColor = {})
        } }
    }

    /** The folder menu's color row (FolderPanel.kt): none and seven colors, each a 48 dp target (A11Y-1). */
    @Test fun folderColors() = check("folder-colors") {
        androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) { Box(Modifier.fillMaxSize().background(Color.Black)) {
            FolderColorRow(color = null, onColor = {})
        } }
    }

    private fun whatsNew(fixesOpen: Boolean): @androidx.compose.runtime.Composable () -> Unit = {
        val shown = WhatsNew.sheetNotes(SHORT_NOTES.map { WhatsNew.forReaders(it, dev = false) }, "0.7.0-beta.8")
        androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) { Box(Modifier.fillMaxSize().background(Color(FolioColors.Value.MenuSurface))) {
            WhatsNewContent(shown, dev = false, onWhatToTest = {}, onFullChangelog = {}, onDismiss = {}, fixesOpenAtFirst = fixesOpen)
        } }
    }

    /** What's New after an update to a beta (WhatsNew.kt): four features as a title and one short sentence, the rest folded. */
    @Test fun whatsNew() = check("whats-new", whatsNew(fixesOpen = false))

    /** The same sheet with Fixes and Improvements open: every line a title and one short sentence, then Full Changelog. */
    @Test fun whatsNewFixes() = check("whats-new-fixes", whatsNew(fixesOpen = true))

    /**
     * One page of the Liquid Glass sheet (LiquidGlassSheet.kt) as it is laid out: the full window width on the cover, where it is a
     * bottom sheet, and the panel's width on the open screen. Dark Appearance, so More has every row it can have.
     */
    private fun liquidGlass(page: LiquidPage): @androidx.compose.runtime.Composable () -> Unit = {
        val glass = LiquidGlass(on = true, look = LiquidLook.COLOR, saved = listOf(0xFFFF6B63L), recent = listOf(0xFF30D158L))
        val colors = BackgroundColors(light = 0xFF9AA0A8.toInt(), dark = 0xFF102030.toInt(),
            suggestions = listOf(0xFF002443.toInt(), 0xFFE8995A.toInt(), 0xFF5A2D4F.toInt(), 0xFF9A9A9A.toInt()), picture = Bitmap.createBitmap(8, 12, Bitmap.Config.ARGB_8888))
        val beside = liquidPanelBeside(config.widthDp)
        androidx.compose.material3.MaterialTheme(colorScheme = FolioSheetColors) { Box(Modifier.fillMaxSize().background(Color(FolioColors.Value.MenuSurface))) {
            Column((if (beside) Modifier.width(360.dp) else Modifier.fillMaxWidth()).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
                LiquidGlassHeader(original = glass.copy(look = LiquidLook.CLEAR), glass = glass, onDone = {})
                LiquidGlassPages(glass, {}, page, {}, colors, background = null, dark = true, inkDark = false, dim = .3f, beside = beside, onDropper = {})
            }
        } }
    }

    @Test fun liquidGlassLook() = check("liquid-glass-look", liquidGlass(LiquidPage.LOOK))
    @Test fun liquidGlassColor() = check("liquid-glass-color", liquidGlass(LiquidPage.COLOR))
    @Test fun liquidGlassMore() = check("liquid-glass-more", liquidGlass(LiquidPage.MORE))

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
