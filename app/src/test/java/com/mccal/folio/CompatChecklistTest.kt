package com.mccal.folio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.mccal.folio.market.CompatCheck
import com.mccal.folio.market.CompatState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each line of a package's requirement checklist says met or not met, why, and, where its reason doesn't already, how to fix it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class CompatChecklistTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `an Android line that blocks says how to fix it, and one that passes does not`() {
        assertEquals(R.string.compat_fix_other_version, compatLines(listOf(CompatCheck.Android(33, 36, 37))).single().fix)
        assertNull(compatLines(listOf(CompatCheck.Android(33, null, 37))).single().fix)
    }

    @Test fun `the card says not met in words and shows the fix`() {
        compose.setContent { CompatibilityCard(compatLines(listOf(CompatCheck.Android(33, 36, 37)))) }
        compose.onNodeWithContentDescription("Not met", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("compat-fix", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("To fix it, look for a version of this package made for your Android.", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun `a line that passes says met`() {
        val line = compatLines(listOf(CompatCheck.Android(33, null, 37))).single()
        assertEquals(CompatState.OK, line.state)
        compose.setContent { CompatibilityCard(listOf(line)) }
        compose.onNodeWithContentDescription("Met", useUnmergedTree = true).assertIsDisplayed()
    }
}
