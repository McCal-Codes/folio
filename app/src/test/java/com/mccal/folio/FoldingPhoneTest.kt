package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldingPhoneTest {
    @get:Rule val compose = createComposeRule()

    /** Degrees between the two halves: 180 is flat open, 0 is shut. */
    private fun hinge(body: PhoneBody, state: FoldState) = phonePose(body, state).let { it.back - it.cover }

    @Test fun openedHalfOpenAndClosedLookApart() {
        for (body in listOf(PhoneBody.FOLD, PhoneBody.FLIP)) {
            assertEquals("${body.kind} opened", 180f, hinge(body, FoldState.UNFOLDED), .1f)
            assertEquals("${body.kind} closed", 0f, hinge(body, FoldState.COVER), .1f)
            val half = FoldState.entries.filter { it != FoldState.UNFOLDED && it != FoldState.COVER }.map { hinge(body, it) }
            assertTrue("${body.kind} half open is $half", half.isNotEmpty() && half.all { it in 80f..115f })
        }
    }

    @Test fun movingTheHingeOnlyDrawsAgain() {
        val degrees = mutableFloatStateOf(180f)
        var composed = 0
        compose.setContent {
            FoldingPhone(PhoneBody.FOLD, { degrees.floatValue }, Modifier.fillMaxWidth()) {
                SideEffect { composed++ }
                Box(Modifier.size(200.dp, 180.dp))
            }
        }
        compose.onNodeWithTag("folding-phone").assertExists()
        compose.waitForIdle()
        val before = composed
        for (next in listOf(150f, 120f, 91f)) { degrees.floatValue = next; compose.waitForIdle() }
        assertEquals("what is on the phone was built again", before, composed)
    }
}
