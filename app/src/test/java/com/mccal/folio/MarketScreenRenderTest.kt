package com.mccal.folio

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText

import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Renders the Market on the JVM, so the screen is checked without a phone: the packages Folio ships really appear,
 * Get applies one, and the introduction is shown once.
 *
 * These check structure and behaviour, not looks: Robolectric has no fonts, so text measures at the wrong size and a
 * screenshot would be meaningless. Looks are checked in the Mockup Lab and on the phone.
 */
@RunWith(RobolectricTestRunner::class)
// A real phone window: the default test window is too small for anything to count as displayed.
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketScreenRenderTest {
    @get:Rule val compose = createComposeRule()

    /**
     * Installing reads and writes files, so it happens off the main thread: the banner arrives a moment later. If it
     * never does, the failure says what the screen showed instead, so a CI run explains itself.
     */
    private fun awaitText(text: String, millis: Long = 5_000) = try {
        compose.waitUntil(millis) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
        val shown = compose.onAllNodesWithText("", substring = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text }
        }
        throw AssertionError("\"$text\" never showed (Market work: ${MarketWork.busyId ?: "idle"}); the screen showed $shown", timeout)
    }

    /**
     * Cabinet is Featured's second banner, so it shows once the carousel moves on by itself: one [FEATURED_ADVANCE_MS]
     * and the turn after it. Waiting a flat 5 seconds only passed while the carousel moved sooner than that.
     */
    private fun awaitCabinet() = awaitText("Cabinet", FEATURED_ADVANCE_MS + 3_000)

    private fun session(): MarketSession {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        return MarketSession(context, NoopLauncher(), kotlinx.coroutines.Dispatchers.Unconfined)
    }

    private class NoopLauncher : MarketLauncher {
        override var state = LauncherState()
        override fun installTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks + feature.id) }
        override fun removeTweak(feature: TweakFeature) { state = state.copy(installedTweaks = state.installedTweaks - feature.id) }
        override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = Unit
        override fun applyTheme(theme: FolioTheme) = Unit
        override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String = ""
        override fun restoreArtBackground(artId: String, snapshot: String) = Unit
    }

    /** A `.foliopkg` of one of Folio's own packages, zipped the way the build does it. */
    private fun packageFile(name: String): ByteArray {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val dir = java.io.File(root, "docs/sdk/source/packages/$name")
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { file ->
                zip.putNextEntry(java.util.zip.ZipEntry(file.relativeTo(dir).invariantSeparatorsPath))
                zip.write(file.readBytes())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // Found on the Fold8, 29 Sep 2026: opening a .foliopkg opened the Market and nothing else. The effect that reads
    // the file was keyed on MarketImport.pending and cleared it before its read suspended, so the next frame cancelled
    // the read. The other tests read on Dispatchers.Unconfined, which never suspends, so this one uses a real thread.
    @Test fun `a package file opened from another app shows its confirm sheet`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val session = MarketSession(context, NoopLauncher(), kotlinx.coroutines.Dispatchers.IO)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        try {
            MarketImport.pending = packageFile("cabinet")
            // On the phone the Market sits in a bottom sheet with its own window, and a composition there can be
            // thrown away and built again while the sheet opens. The sheet has to survive that.
            val build = androidx.compose.runtime.mutableIntStateOf(0)
            compose.setContent { androidx.compose.runtime.key(build.intValue) { MarketScreen(session, emptySet(), onClose = {}) } }
            compose.runOnIdle { build.intValue++ }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("From a file you opened", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            // The file waits until the user decides; Cancel is deciding.
            compose.onNodeWithText("Cancel").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("From a file you opened", substring = true).fetchSemanticsNodes().isEmpty()
            }
            assertEquals(null, MarketImport.pending)
        } finally {
            MarketImport.pending = null
        }
    }

    /** The SDK's Tilt example as a .foliopkg. The example says 0.6.9; this build may be older, and the version check
     *  isn't what these tests are about. */
    // The Settings tab and the Market are one window, so the list has to notice a tweak turned on there while it is open.
    @Test fun `a tweak turned on in Settings shows as installed, and one turned off again doesn't`() {
        val launcher = NoopLauncher()
        val session = MarketSession(ApplicationProvider.getApplicationContext(), launcher, kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        val on = androidx.compose.runtime.mutableStateOf(emptySet<String>())
        fun settings(tweaks: Set<String>) { launcher.state = LauncherState(installedTweaks = tweaks); on.value = tweaks }
        compose.setContent { MarketScreen(session, on.value, onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Get Harborline").assertExists()

        compose.runOnIdle { settings(setOf("dockMagnify")) }
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Get Harborline").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("com.mccal.folio.harborline"), session.installed().map { it.id })

        compose.runOnIdle { settings(emptySet()) }
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Get Harborline").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(emptyList<String>(), session.installed().map { it.id })
    }

    // Skipped while other package work held the one-at-a-time slot, the change would have stayed unseen until the next one.
    @Test fun `a tweak turned on while a package is going on shows once that is done`() {
        val launcher = NoopLauncher()
        val session = MarketSession(ApplicationProvider.getApplicationContext(), launcher, kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        val on = androidx.compose.runtime.mutableStateOf(emptySet<String>())
        compose.setContent { MarketScreen(session, on.value, onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { MarketWork.exclusive("another") { done.await() } }
        compose.waitUntil(5_000) { MarketWork.busy }

        compose.runOnIdle { launcher.state = LauncherState(installedTweaks = setOf("dockMagnify")); on.value = setOf("dockMagnify") }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), session.installed().map { it.id })

        done.complete(Unit)
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Get Harborline").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("com.mccal.folio.harborline"), session.installed().map { it.id })
    }

    private fun tiltPackage(): ByteArray {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val example = java.io.File(root, "docs/sdk/examples/page-effect-tilt")
        val manifest = org.json.JSONObject(java.io.File(example, "manifest.json").readText()).put("minFolio", "0.6.6")
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            for ((name, bytes) in listOf("manifest.json" to manifest.toString().toByteArray(), "effect.json" to java.io.File(example, "effect.json").readBytes())) {
                zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // When Flipbook's listing is installed but its tweak was removed in Settings, the listing offers only Remove, so
    // the message's action adds the tweak back itself (found in review of #191).
    @Test fun `the Market can add a tweak back without its listing`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val launcher = NoopLauncher()
        val session = MarketSession(context, launcher, kotlinx.coroutines.Dispatchers.Unconfined)
        assertEquals(true, session.addTweak("pageEffects"))
        assertEquals(true, "pageEffects" in launcher.state.installedTweaks)
        assertEquals(false, session.addTweak("no such tweak"))
    }

    // Like a script for jailbreak Cylinder, a page effect is an add-on to Flipbook. Without Flipbook the sheet says so
    // before Get rather than after it fails: Get is off, and the note's action opens Flipbook's own page to get it.
    @Test fun `an effect without Flipbook says so before Get, and offers Flipbook`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        try {
            MarketImport.pending = tiltPackage()
            compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("From a file you opened", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Works with Flipbook").assertExists()
            compose.onNodeWithText("Needs Flipbook. Get Flipbook first, then Tilt adds an effect to it.").assertExists()
            compose.onNodeWithTag("market-install-confirm").assertIsNotEnabled()
            compose.onNodeWithText("Get Flipbook").performScrollTo().performClick()
            // The sheet makes way for Flipbook's own page, and nothing was installed.
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("package-show-source").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, compose.onAllNodesWithTag("market-install-sheet").fetchSemanticsNodes().size)
            assertEquals(true, session.installed().none { it.id == "com.mccal.folio.effect.tilt" })
        } finally {
            MarketImport.pending = null
        }
    }

    @Test fun `with Flipbook on, an effect's sheet says what it works with, and Get goes ahead`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val session = MarketSession(context, NoopLauncher(), kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        assertEquals(true, session.addTweak("pageEffects"))
        try {
            MarketImport.pending = tiltPackage()
            compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("From a file you opened", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Works with Flipbook").assertExists()
            assertEquals(0, compose.onAllNodesWithTag("needs-host").fetchSemanticsNodes().size)
            compose.onNodeWithTag("market-install-confirm").assertIsEnabled().performScrollTo().performClick()
            awaitText("Tilt is on")
        } finally {
            MarketImport.pending = null
        }
    }

    @Test fun `an effect's page says it works with Flipbook, and without Flipbook Get waits for it`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://mccal-codes.github.io/folio-tweaks/", "Folio Tweaks", effectIndex())
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Tilt").performScrollTo().performClick()
        compose.onNodeWithText("Works with Flipbook").assertExists()
        compose.onNodeWithContentDescription("Get Tilt").assertIsNotEnabled()
        compose.onNodeWithTag("needs-host").assertExists()
    }

    // Found on the Fold8, 29 Sep 2026: a package installed from a file is listed by no source, and the Installed tab
    // only showed listings, so it was on the phone with no row to remove it by.
    @Test fun `a package installed from a file is under Installed and can be removed there`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        // Tilt is a Flipbook add-on, so Flipbook has to be on the phone for it to install.
        val session = MarketSession(context, NoopLauncher().apply { state = LauncherState(installedTweaks = setOf("pageEffects")) },
            kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        val result = kotlinx.coroutines.runBlocking { session.installFile(tiltPackage()) }
        assertEquals(true, result is com.mccal.folio.market.InstallResult.Installed)
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-installed").performClick()
        // A lazy list only builds what's on screen, so the list is scrolled to the section rather than the node.
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
            .performScrollToNode(androidx.compose.ui.test.hasText("Opened from Files", ignoreCase = true))
        // Group labels are drawn in capitals, as iOS does.
        compose.onNodeWithText("Opened from Files", ignoreCase = true).assertIsDisplayed()
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
            .performScrollToNode(androidx.compose.ui.test.hasContentDescription("Remove Tilt"))
        compose.onNodeWithContentDescription("Remove Tilt").performClick()
        compose.waitUntil(5_000) { session.installed().none { it.id == "com.mccal.folio.effect.tilt" } }
        awaitText("Tilt removed")
    }

    // A listed package is put back on its page, but one from a file has no page: its row only offered Remove, with
    // nothing saying why it had stopped working.
    @Test fun `a package from a file that Safe Mode turned off says so in its row, and Try Again puts it back`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val session = MarketSession(context, NoopLauncher().apply { state = LauncherState(installedTweaks = setOf("pageEffects")) },
            kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        val tilt = "com.mccal.folio.effect.tilt"
        assertEquals(true, kotlinx.coroutines.runBlocking { session.installFile(tiltPackage()) } is com.mccal.folio.market.InstallResult.Installed)
        session.disable(tilt, "Folio stopped twice just after this package changed.")
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-installed").performClick()
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
            .performScrollToNode(androidx.compose.ui.test.hasContentDescription("Try Again Tilt"))
        compose.onNodeWithText("Turned off after a crash").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Tilt").assertExists()
        compose.onNodeWithContentDescription("Try Again Tilt").assertHeightIsAtLeast(48.dp).performClick()
        awaitText("Tilt is back on")
        assertEquals(true, session.installed().first { it.id == tilt }.enabled)
    }

    @Test fun `the guide comes first, then Featured lists Folio's packages`() {
        val session = session()
        session.prefs.introductionSeen = false
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithText("What's a package?").assertIsDisplayed()
        // The first open has five steps (four cards and the Featured choice), so the count says 5, as the dots do.
        compose.onNodeWithText("1 OF 5").assertIsDisplayed()
        // "I know this, skip" is a 48 dp button, and skipping is remembered like finishing.
        compose.onNodeWithTag("market-guide-skip").assertHeightIsAtLeast(48.dp).performClick()
        awaitCabinet()
        compose.onNodeWithText("Cabinet").assertIsDisplayed()
        assertEquals(true, session.prefs.introductionSeen && session.prefs.packageGuideSeen)
    }

    @Test fun `the first open walks the four cards, then asks how Featured looks`() {
        val session = session()
        session.prefs.introductionSeen = false
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        repeat(4) { compose.onNodeWithTag("market-introduction-next").performClick() }
        compose.onNodeWithText("Choose how Featured looks").assertIsDisplayed()
        compose.onNodeWithText("5 OF 5").assertIsDisplayed()
        compose.onAllNodesWithTag("market-guide-skip").assertCountEquals(0)
        // Back steps to the iOS card, which says plainly what Folio does not need.
        compose.onNodeWithTag("market-guide-back").performClick()
        compose.onNodeWithText("Coming from iOS?").assertIsDisplayed()
        compose.onNodeWithText("No jailbreak needed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("market-introduction-next").performClick()
        compose.onNodeWithText("Open the Market").performClick()
        awaitCabinet()
        compose.onNodeWithText("Cabinet").assertIsDisplayed()
        assertEquals(true, session.prefs.packageGuideSeen)
    }

    @Test fun `someone who saw the old welcome gets the four cards once, ending on Done`() {
        val session = session()
        session.prefs.introductionSeen = true
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithText("What's a package?").assertIsDisplayed()
        repeat(3) { compose.onNodeWithTag("market-introduction-next").performClick() }
        compose.onNodeWithText("4 OF 4").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        awaitCabinet()
        compose.onNodeWithText("Cabinet").assertIsDisplayed()
        assertEquals(true, session.prefs.packageGuideSeen)
    }

    @Test fun `Featured opens the guide again, and it closes without asking about Featured`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-package-guide").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("1 OF 4").assertIsDisplayed()
        compose.onNodeWithTag("market-guide-skip").performClick()
        compose.onNodeWithTag("market-package-guide").performScrollTo().assertIsDisplayed()
    }

    @Test fun `Get applies a package and offers Undo`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        // Android's 48 dp targets: the pill, and the banner's Undo, which sits inside a banner that dismisses.
        compose.onNodeWithContentDescription("Get Cabinet").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("market-install-confirm").performScrollTo().performClick()
        awaitText("Cabinet is on")
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(48.dp)
    }

    @Test fun `Back closes the Get sheet first, then the page behind it`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        lateinit var back: androidx.activity.OnBackPressedDispatcher
        compose.setContent {
            back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            MarketScreen(session, emptySet(), onClose = {})
        }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Cabinet").performClick()
        compose.onNodeWithContentDescription("Get Cabinet").performClick()
        compose.onNodeWithTag("market-install-confirm").assertExists()

        compose.runOnUiThread { back.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("market-install-confirm").assertDoesNotExist()
        compose.onNodeWithText("INFORMATION").assertExists()
        assertTrue("Back never installs", session.installed().none { it.id == "com.mccal.folio.cabinet" })

        compose.runOnUiThread { back.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("INFORMATION").assertDoesNotExist()
    }

    @Test fun `a shared link puts the Get sheet away and opens its own page`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Get Cabinet").performClick()
        compose.onNodeWithTag("market-install-confirm").assertExists()
        compose.runOnUiThread { MarketLink.pending = MarketLink.Package("com.mccal.folio.duet") }
        compose.waitForIdle()
        compose.onNodeWithTag("market-install-confirm").assertDoesNotExist()
        compose.onNodeWithContentDescription("Get Duet").assertExists()
    }

    @Test fun `a message with Undo stays, after Get and after Remove, and a plain one goes away by itself`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Get Cabinet").performClick()
        compose.onNodeWithTag("market-install-confirm").performScrollTo().performClick()
        awaitText("Cabinet is on")
        // Dismissing Undo is what ends the chance to undo, so it waits for that rather than a clock.
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Undo").assertExists()
        // Removing offers Undo too, so it stays until it is used or replaced.
        compose.onNodeWithContentDescription("Remove Cabinet").performClick()
        awaitText("Cabinet removed")
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText("Cabinet removed").assertExists()
        // Its Undo puts Cabinet back, and that plain message leaves on its own.
        compose.onNodeWithText("Undo").performClick()
        awaitText("Cabinet is back on")
        assertTrue("Cabinet is installed again", session.installed().any { it.id == "com.mccal.folio.cabinet" && it.enabled })
        compose.mainClock.advanceTimeBy(10_000)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Cabinet is back on").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `a package Safe Mode turned off says so, and Try Again puts it back`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val launcher = NoopLauncher()
        val session = MarketSession(context, launcher, kotlinx.coroutines.Dispatchers.Unconfined)
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }

        val cabinet = session.source.index()!!.packages.first { it.id == "com.mccal.folio.cabinet" }
        session.get(cabinet)
        assertEquals("the tweak is on", setOf("appPanels"), launcher.state.installedTweaks)

        // What Safe Mode does after two crashes: the changes come off Home, the record stays.
        session.disable(cabinet.id, "Folio stopped twice just after this package changed.")
        assertEquals("off means off", emptySet<String>(), launcher.state.installedTweaks)

        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Cabinet").performClick()
        compose.onNodeWithText("Turned off after a crash").assertIsDisplayed()

        compose.onNodeWithTag("package-try-again").performScrollTo().performClick()
        awaitText("Cabinet is back on")
        assertEquals("and the tweak is on again", setOf("appPanels"), launcher.state.installedTweaks)
    }

    @Test fun `every tab opens, and the Market's settings offer both Featured styles`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        for (tab in MarketTab.entries) {
            compose.onNodeWithTag("market-tab-${tab.name.lowercase()}").performClick()
        }
        // Settings is the last tab; it offers the style choice and a way back to Folio's own settings.
        compose.onNodeWithText("Carousel").assertIsDisplayed()
        compose.onNodeWithText("Calm").assertIsDisplayed()
        compose.onNodeWithText("Open Folio Settings").assertIsDisplayed()
    }

    @Test fun `Sources lists Folio's own and offers to add one`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-sources").performClick()
        compose.onNodeWithText("Built into the app · no network").assertExists()
        compose.onNodeWithText("Add a source").performClick()
        // Adding one starts by asking for the address; nothing is trusted yet.
        compose.onNodeWithTag("market-add-source", useUnmergedTree = true).assertExists()
    }

    @Test fun `a link to a new source fills in Add a source, and the updates question waits for it`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.prefs.updatesQuestionSeen = false
        MarketLink.pending = MarketLink.Source("https://maya.example/folio/")
        try {
            compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("market-add-source", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodesWithText("Keep your packages up to date?").assertCountEquals(0)
        } finally {
            MarketLink.pending = null
        }
    }

    @Test fun `the Settings tab shows Folio's own settings when the launcher gives them`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        compose.setContent {
            MarketScreen(session, emptySet(), onClose = {}, settingsContent = { androidx.compose.material3.Text("Folio settings live here") })
        }
        compose.onNodeWithTag("market-tab-settings").performClick()
        compose.onNodeWithText("Folio settings live here").assertIsDisplayed()
    }

    @Test fun `the app icon opens the Market, unless something asked for a Settings page`() {
        assertEquals("market", sheetForAppIcon(null, CustomizationPage.OVERVIEW, marketEnabled = true))
        assertEquals("settings", sheetForAppIcon(null, CustomizationPage.OVERVIEW, marketEnabled = false))
        assertEquals("settings", sheetForAppIcon(CustomizationPage.PERMISSIONS, CustomizationPage.OVERVIEW, marketEnabled = true))
        assertEquals("settings", sheetForAppIcon(null, CustomizationPage.SOFTWARE_UPDATE, marketEnabled = true))
    }

    @Test fun `Get asks first, and the sheet says what changes and what it can't reach`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        session.installed().forEach { session.remove(it.id) }
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Get Cabinet").performClick()
        // Nothing has been applied yet: this is the confirm step.
        compose.onNodeWithTag("market-install-sheet", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Changes Folio tweaks").assertExists()
        compose.onNodeWithText("Your apps or their data").assertExists()
        assertEquals(emptyList<com.mccal.folio.market.InstalledPackage>(), session.installed())
        compose.onNodeWithTag("market-install-confirm").performScrollTo().performClick()
        awaitText("Cabinet is on")
        assertEquals(listOf("com.mccal.folio.cabinet"), session.installed().map { it.id })
    }

    @Test fun `the install sheet says when AI helped make a package, and says nothing when it didn't`() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        val cabinet = org.json.JSONObject(java.io.File(root, "docs/sdk/source/packages/cabinet/manifest.json").readText())
        fun manifest(json: org.json.JSONObject) =
            (com.mccal.folio.market.PackageManifest.parse(json.toString()) as com.mccal.folio.market.ParseResult.Ok).value
        val helped = manifest(org.json.JSONObject(cabinet.toString()).put("aiAssisted",
            org.json.JSONObject().put("tools", org.json.JSONArray().put("Claude").put("Example tool")).put("note", "Drafted the page.")))
        val shown = androidx.compose.runtime.mutableStateOf(helped)
        compose.setContent { MarketInstallSheet(shown.value, InstallOrigin("From a source"), onGet = {}, onCancel = {}) }
        compose.onNodeWithText("Made with help from AI: Claude, Example tool").assertExists()
        compose.onNodeWithText("Drafted the page.").assertExists()
        shown.value = manifest(cabinet)
        compose.waitForIdle()
        compose.onNodeWithTag("install-ai-assisted", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `a package from a source shows up in the list, with where it came from`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        // A source the user added, cached the way a refresh leaves it.
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex())
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Cabinet").assertExists()
        // Folio's own packages say nothing about a source; this one names it.
        compose.onNodeWithText("Example · Maya").assertExists()
    }

    @Test fun `a package that needs a later Folio says so on its row, with no Get, and its page says why`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex(minFolio = "9.0.0"))
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Sunset Icons").assertExists()
        compose.onNodeWithText("Needs Folio 9.0.0").assertExists()
        compose.onNodeWithContentDescription("Get Sunset Icons").assertDoesNotExist()
        compose.onNodeWithText("Sunset Icons").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("COMPATIBILITY").assertExists()
        compose.onNodeWithContentDescription("Get Sunset Icons").assertIsNotEnabled()
    }

    /** Sunset Icons as it would be after a Get of [version] from Maya's source. */
    private fun sunsetInstalled(version: String) {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.mccal.folio.market.InstalledStore(com.mccal.folio.market.FileStore(java.io.File(context.filesDir, "market"))).put(
            com.mccal.folio.market.InstalledPackage("dev.maya.sunset-icons", requireNotNull(com.mccal.folio.market.DebVersion.parse(version)), "Sunset Icons",
                com.mccal.folio.market.InstalledPackage.Origin.FOLIO_SOURCE, "https://maya.example/folio/", 1, emptyList()), emptyList())
    }

    @Test fun `an update that needs a later Folio waits under its own heading, with no Update`() {
        sunsetInstalled("1.0.0")
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex(minFolio = "9.0.0"))
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-installed").performClick()
        awaitText("Waiting for Folio")
        compose.onNodeWithText("1.0.0 → 1.2.0", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Needs Folio 9.0.0. Yours keeps working as it is.", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Update Sunset Icons").assertDoesNotExist()
        compose.onNodeWithContentDescription("Details Sunset Icons").assertExists()
    }

    @Test fun `a package's page lists the versions its source has, with Go back on older ones and betas when asked for`() {
        sunsetInstalled("1.2.0")
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex(versions = listOf("1.2.0", "1.1.0", "1.3.0~beta1")))
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-installed").performClick()
        awaitText("Sunset Icons")
        compose.onNodeWithText("Sunset Icons").performClick()
        awaitText("VERSIONS")
        compose.onNodeWithContentDescription("Go back, Sunset Icons 1.1.0").assertExists()
        compose.onNodeWithText("1.3.0~beta1", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("package-get-betas").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Update, Sunset Icons 1.3.0~beta1").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `a listing this Folio cannot read says it needs a newer Folio on its row and its page, and cannot be got`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex(kind = "settingsSchema"))
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Sunset Icons").assertExists()
        compose.onNodeWithContentDescription("Get Sunset Icons").assertDoesNotExist()
        compose.onNodeWithText("Sunset Icons").performClick()
        compose.waitForIdle()
        // The page offers no Get at all, rather than one that opens a blank sheet.
        compose.onNodeWithContentDescription("Get Sunset Icons").assertDoesNotExist()
        // The row and the page both say why (the list sits beside the page at this width).
        compose.onAllNodesWithText("Needs a newer Folio").assertCountEquals(2)
    }

    @Test fun `a source is a place with its packages in it`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex())
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-sources").performClick()
        // The row is the way in, the way a repo is in Cydia and Sileo - not a line with buttons on it.
        compose.onNodeWithText("Maya").performClick()
        compose.onNodeWithTag("market-source-page", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("https://maya.example/folio/").assertExists()
        compose.onNodeWithText("FROM THIS SOURCE").assertExists()
        // Its package is listed here, and it is the same row as anywhere else: Get and all.
        compose.onNodeWithText("Sunset Icons").assertExists()
        compose.onNodeWithContentDescription("Get Sunset Icons").assertExists()
    }

    @Test fun `a package names the source that lists it, and that leads there`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://maya.example/folio/", "Maya", mayaIndex())
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithText("Sunset Icons").performClick()
        compose.onNodeWithTag("package-show-source", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("market-source-page", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("https://maya.example/folio/").assertExists()
    }

    @Test fun `two sources list one package, and each row opens its own source's page`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://first.example/folio/", "First", mayaIndex())
        addCachedSource("https://second.example/folio/", "Second", mayaIndex())
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-sources").performClick()
        compose.onNodeWithText("Second").performClick()
        compose.onNodeWithText("Sunset Icons").performClick()
        // The page is the second source's: its Show source row leads back there, not to the first.
        compose.onNodeWithTag("package-show-source", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("https://second.example/folio/").assertExists()
        compose.onNodeWithText("https://first.example/folio/").assertDoesNotExist()
    }

    @Test fun `an app with a newer listing than the copy on the phone says Update, with both versions`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://mccal-codes.github.io/folio-keyd/", "Keyd", keydIndex())
        keydOnThePhone("0.2.0")
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Update Keyd").assertExists()
        compose.onNodeWithText("0.2.0 → 0.3.0").assertExists()
        // And it is listed under Updates in Installed, though Android has it rather than Folio.
        compose.onNodeWithTag("market-tab-installed").performClick()
        compose.onNodeWithContentDescription("Update Keyd").assertExists()
    }

    @Test fun `an app that is up to date says Open`() {
        val session = session()
        session.prefs.introductionSeen = true
        session.prefs.packageGuideSeen = true
        addCachedSource("https://mccal-codes.github.io/folio-keyd/", "Keyd", keydIndex())
        keydOnThePhone("0.3.0")
        compose.setContent { MarketScreen(session, emptySet(), onClose = {}) }
        compose.onNodeWithTag("market-tab-packages").performClick()
        compose.onNodeWithContentDescription("Open Keyd").assertExists()
        assertEquals(0, compose.onAllNodesWithText("0.2.0 → 0.3.0").fetchSemanticsNodes().size)
        // Installed lists it too, though Android has it rather than Folio.
        compose.onNodeWithTag("market-tab-installed").performClick()
        compose.onNodeWithContentDescription("Open Keyd").assertExists()
    }

    private fun keydOnThePhone(versionName: String) {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(context.packageManager).installPackage(
            android.content.pm.PackageInfo().apply {
                packageName = "com.mccal.keyd"
                this.versionName = versionName
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.mccal.keyd" }
            },
        )
    }

    /** Keyd's own source as it is published: one app, 0.3.0, installed from Obtainium or by Folio. */
    private fun keydIndex(): String {
        val manifest = """
            {"format":1,"id":"com.mccal.keyd","name":"Keyd","version":"0.3.0","author":{"name":"McCal"},
             "minFolio":"0.6.6","section":"tweaks","kind":["externalApp"],"permissions":[],
             "via":[{"store":"obtainium","repoUrl":"https://github.com/McCal-Codes/folio-keyd","id":"com.mccal.keyd"}]}
        """.trimIndent()
        return """{"format":1,"name":"Keyd","packages":[{"id":"com.mccal.keyd","version":"0.3.0",
            "url":"https://example.test/Keyd-0.3.0.apk","sha256":"${"a".repeat(64)}","size":1024,"manifest":$manifest}]}"""
    }

    /**
     * Writes what a successful refresh leaves behind — the source, its list and the entry that pinned it — using the
     * same store the client reads, so the screen is showing a real cached source rather than a stub.
     */
    private fun addCachedSource(url: String, name: String, indexJson: String) {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val files = com.mccal.folio.market.FileStore(java.io.File(context.filesDir, "market"))
        com.mccal.folio.market.SourceList(files).add(com.mccal.folio.market.Source(url, name = name, addedAt = 1))
        val store = com.mccal.folio.market.SourceStore(files)
        val bytes = indexJson.toByteArray()
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        store.cache(url, "index", indexJson)
        store.cache(
            url, "entry",
            """{"format":1,"keyId":"A1B2C3D4E5F60789","timestamp":1789660320,"maxAge":604800,
                "index":{"path":"index.json","sha256":"$hash","size":${bytes.size}}}""",
        )
    }

    /** A page effect listed by a source (an add-on to Flipbook), as its cached list. */
    private fun effectIndex(): String {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        // Lowered like tiltPackage's, so this test build (a beta of 0.6.8) doesn't count as too old for it.
        val manifest = org.json.JSONObject(java.io.File(root, "docs/sdk/examples/page-effect-tilt/manifest.json").readText())
            .put("minFolio", "0.6.6").apply { remove("\$schema") }
        return """{"format":1,"name":"Folio Tweaks","packages":[{"id":"com.mccal.folio.effect.tilt","version":"1.0.0",
            "url":"https://example.test/tilt.foliopkg","sha256":"${"b".repeat(64)}","size":2048,"manifest":$manifest}]}"""
    }

    /** A one-package index from another source, as its cached list. Its minFolio is low enough for this build to take, now that a row says when it isn't. */
    private fun mayaIndex(minFolio: String = "0.6.6", kind: String = "theme", versions: List<String> = listOf("1.2.0")): String {
        fun manifest(version: String) = """
            {"format":1,"id":"dev.maya.sunset-icons","name":"Sunset Icons","version":"$version",
             "author":{"name":"Example"},"minFolio":"$minFolio","section":"themes","kind":["$kind"],
             "permissions":["home.appearance"]}
        """.trimIndent()
        val listed = versions.joinToString(",") { version ->
            """{"id":"dev.maya.sunset-icons","version":"$version",
            "url":"packages/sunset.foliopkg","sha256":"${"a".repeat(64)}","size":1024,"manifest":${manifest(version)}}"""
        }
        return """{"format":1,"name":"Maya","packages":[$listed]}"""
    }
}
