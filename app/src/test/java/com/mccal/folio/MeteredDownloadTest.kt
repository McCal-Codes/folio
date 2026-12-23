package com.mccal.folio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On mobile data the install sheet names the size before Get; on Wi-Fi, or with nothing to download, it says nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MeteredDownloadTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun manifest() = run {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }
        (com.mccal.folio.market.PackageManifest.parse(java.io.File(root, "docs/sdk/source/packages/cabinet/manifest.json").readText())
            as com.mccal.folio.market.ParseResult.Ok).value
    }

    @Test fun `the size is in the phone's own units, and nothing is said without one`() {
        assertEquals("2.0 MB", meteredSizeText(context, 2_000_000)?.replace(",", "."))
        assertNull(meteredSizeText(context, null))
        assertNull(meteredSizeText(context, 0))
    }

    @Test fun `on mobile data the sheet warns with the size`() {
        compose.setContent { MarketInstallSheet(manifest(), InstallOrigin("From a source"), onGet = {}, onCancel = {}, downloadBytes = 5_000_000, onMobileData = true) }
        compose.onNodeWithTag("market-metered").performScrollTo().assertIsDisplayed()
    }

    @Test fun `on Wi-Fi the sheet has no warning`() {
        compose.setContent { MarketInstallSheet(manifest(), InstallOrigin("From a source"), onGet = {}, onCancel = {}, downloadBytes = 5_000_000, onMobileData = false) }
        compose.onAllNodesWithTag("market-metered").assertCountEquals(0)
    }
}
