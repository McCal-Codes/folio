package com.mccal.folio

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Folio's alert is always dark. A Text given its own style (bodySmall, say) drops the alert's text style and falls back to
 * LocalContentColor, so the alert has to provide it, or that text is black on the dark card (1.5:1 in the restore dialog).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class AlertContentColorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `title and message slots provide the alert's own content colors`() {
        var title = Color.Unspecified
        var text = Color.Unspecified
        compose.setContent {
            AlertDialog(onDismissRequest = {}, confirmButton = {},
                title = { title = LocalContentColor.current; Text("Title") },
                text = { text = LocalContentColor.current; Text("Message", style = MaterialTheme.typography.bodySmall) })
        }
        compose.waitForIdle()
        assertEquals("title slot content color", AlertTitleColor, title)
        assertEquals("text slot content color", AlertTextColor, text)
    }
}
