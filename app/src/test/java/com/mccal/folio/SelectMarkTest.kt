package com.mccal.folio

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The check on a picked row fades across, but TalkBack hears one mark, already the new one, and the row never shifts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelectMarkTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `mid-fade there is one mark, it reads the new state, and it keeps its size`() {
        var on by mutableStateOf(false)
        compose.setContent {
            SelectMark(on, Color.White, Modifier.size(24.dp).testTag("mark"), if (on) "Pinned" else "Not pinned")
        }
        assertEquals(1, compose.onAllNodesWithContentDescription("Not pinned").fetchSemanticsNodes().size)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { on = true }
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(48)
        assertEquals(1, compose.onAllNodesWithContentDescription("Pinned").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithContentDescription("Not pinned").fetchSemanticsNodes().size)
        compose.onNodeWithTag("mark").assertWidthIsEqualTo(24.dp).assertHeightIsEqualTo(24.dp)
    }

    @Test fun `with no description the pair stays silent`() {
        compose.setContent { SelectMark(true, Color.White, Modifier.testTag("mark")) }
        assertEquals(null, compose.onNodeWithTag("mark").fetchSemanticsNode().config
            .getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null })
    }
}
