package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A setup page takes the first look that fits its screen, and a page too long for any look still draws (25 Dec 2026 crash). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetupPageFitTest {
    @get:Rule val compose = createComposeRule()

    private fun page(viewportDp: Int, restDp: Int) = compose.setContent {
        val viewport = with(LocalDensity.current) { viewportDp.dp.roundToPx() }
        SetupPageFit(viewport, SetupRoom.fitOrder,
            // Each look's top is as tall as its symbol plus 40 dp of title, like the real one.
            head = { look -> Box(Modifier.height((look.headDp + 40).dp)) { Text(look.name) } },
            rest = { Box(Modifier.height(restDp.dp)) })
    }

    @Test fun `a page with room keeps the full look`() {
        page(viewportDp = 600, restDp = 200)
        compose.onNodeWithText("TALL").assertExists()
    }

    @Test fun `a short page drops to the first look that fits`() {
        page(viewportDp = 260, restDp = 200)
        compose.onNodeWithText("TINY").assertExists()
    }

    @Test fun `a page too long for any look draws the fullest top that takes at most half the screen`() {
        page(viewportDp = 200, restDp = 2_000)
        compose.onNodeWithText("SHORT").assertExists()
    }
}
