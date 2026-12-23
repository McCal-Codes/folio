package com.mccal.folio

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The Display aids card on Folio Dev's Developer page, before and after the one adb grant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisplayAidsCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `without the grant the first protected switch carries the Copy button`() {
        compose.setContent { DisplayAidsCard() }
        compose.onNodeWithTag("display-aid-copy").assertExists()
        // The command is written out once; the next protected switch points back to it.
        compose.onNodeWithTag("display-aid-same-grant").assertExists()
    }

    @Test fun `once the grant is given the card still opens, with no Copy button`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        compose.setContent { DisplayAidsCard() }
        compose.onNodeWithTag("display-aids-android").assertExists()
        compose.onNodeWithTag("display-aid-copy").assertDoesNotExist()
        compose.onNodeWithTag("display-aid-same-grant").assertDoesNotExist()
    }
}
