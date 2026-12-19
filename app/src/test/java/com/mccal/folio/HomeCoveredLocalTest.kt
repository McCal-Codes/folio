package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Opening anything over Home (an icon's panel, Spotlight, a sheet) flips LocalHomeCovered. Only what reads it may be rebuilt: as a
 * static local it rebuilt all of Home, one ~40 ms frame each time a panel opened on the inner screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeCoveredLocalTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `covering Home rebuilds only what reads it`() {
        var covered by mutableStateOf(false)
        var readerRuns = 0
        var bystanderRuns = 0
        var seen = false
        compose.setContent {
            Covering({ covered }) {
                Bystander { bystanderRuns++ }
                Reader { readerRuns++; seen = it }
            }
        }
        compose.runOnIdle { covered = true }
        compose.waitForIdle()
        assertEquals(true, seen)
        assertEquals(2, readerRuns)
        assertEquals("Home's other parts must not be rebuilt when something covers it", 1, bystanderRuns) // english-only
    }
}

/** As MainActivity's root: the provider's own scope reads the state, and Home is content passed in. */
@androidx.compose.runtime.Composable private fun Covering(covered: () -> Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
    CompositionLocalProvider(LocalHomeCovered provides covered(), content = content)
}

@androidx.compose.runtime.Composable private fun Bystander(onRun: () -> Unit) { onRun() }

@androidx.compose.runtime.Composable private fun Reader(onRun: (Boolean) -> Unit) { onRun(LocalHomeCovered.current) }
