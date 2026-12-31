package com.mccal.folio

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Folio's chip: choices read as radio buttons, actions as buttons, every one 48 dp to tap, in the surface's ink. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class IosChipTest {
    @get:Rule val compose = createComposeRule()

    private fun role(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role)

    /** The color a chip's label was drawn in. */
    private fun textColor(text: String): Color {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single().layoutInput.style.color
    }

    @Test fun `choice chips are radio buttons that say which one is chosen`() {
        var picked by mutableStateOf(0)
        compose.setContent {
            Row {
                IosChip(picked == 0, { picked = 0 }, { Text("One") }, Modifier.testTag("one"))
                IosChip(picked == 1, { picked = 1 }, { Text("Two") }, Modifier.testTag("two"))
            }
        }
        assertEquals(Role.RadioButton, role("one"))
        compose.onNodeWithTag("one").assertIsSelected()
        compose.onNodeWithTag("two").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithTag("one").assertIsNotSelected()
    }

    @Test fun `action chips are buttons with no selected state, filled or not`() {
        var taps = 0
        compose.setContent {
            Row {
                IosChipButton({ taps++ }, { Text("Choose Picture") }, Modifier.testTag("choose"))
                IosChipButton({ taps++ }, { Text("Done") }, Modifier.testTag("done"), filled = true)
            }
        }
        for (tag in listOf("choose", "done")) {
            assertEquals(Role.Button, role(tag))
            assertNull(compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
            compose.onNodeWithTag(tag).performClick()
        }
        compose.runOnIdle { assertEquals(2, taps) }
    }

    @Test fun `every chip is at least 48 dp to tap`() {
        compose.setContent {
            Row {
                IosChip(false, {}, { Text("A") }, Modifier.testTag("choice"))
                IosChipButton({}, { Text("B") }, Modifier.testTag("action"))
            }
        }
        for (tag in listOf("choice", "action")) compose.onNodeWithTag(tag)
            .assertHeightIsAtLeast(FolioTouch.MIN.dp).assertWidthIsAtLeast(FolioTouch.MIN.dp)
    }

    @Test fun `the ink follows the surface's content color`() {
        val ink = Color(0xFF243A46) // Folio's Light glass ink: a dark ink, so a selected chip's text is white
        compose.setContent {
            CompositionLocalProvider(LocalContentColor provides ink) {
                Row {
                    IosChip(false, {}, { Text("Off") })
                    IosChip(true, {}, { Text("On") })
                }
            }
        }
        assertEquals(ink, textColor("Off"))
        assertEquals(Color.White, textColor("On"))
    }
}
