package com.mccal.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One app's badge changing rebuilds that app's icon only: it rebuilt every icon on Home, one ~40 ms frame per change. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BadgeReadsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a badge change reaches only the icon whose count changed`() {
        val counts = mutableStateOf(mapOf("mail" to 1, "chat" to 2))
        val dots = mutableStateOf(emptySet<String>())
        val runs = mutableMapOf<String, Int>()
        val seen = mutableMapOf<String, Int>()
        compose.setContent {
            CompositionLocalProvider(LocalBadgeCounts provides counts, LocalBadgeDots provides dots) {
                Icon("mail", runs, seen)
                Icon("chat", runs, seen)
                Folder(listOf("mail", "chat"), runs, seen)
            }
        }
        compose.runOnIdle { counts.value = mapOf("mail" to 5, "chat" to 2) }
        compose.waitForIdle()
        assertEquals(5, seen["mail"])
        assertEquals(7, seen["folder"])
        assertEquals(2, runs["mail"])
        assertEquals("an icon whose count didn't change must not be rebuilt", 1, runs["chat"]) // english-only
        assertEquals(2, runs["folder"])
    }

    @Test fun `a folder's badge is unsure when a counted app's is`() {
        val counts = mutableStateOf(mapOf("mail" to 1, "chat" to 0))
        val dots = mutableStateOf(setOf("chat"))
        var unsure: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalBadgeCounts provides counts, LocalBadgeDots provides dots) {
                unsure = badgeTotalOf(listOf("mail", "chat")).second
            }
        }
        compose.runOnIdle { assertEquals(false, unsure) } // chat is unsure but has no count, so it isn't counted
        compose.runOnIdle { counts.value = mapOf("mail" to 1, "chat" to 3) }
        compose.runOnIdle { assertEquals(true, unsure) }
    }
}

@Composable private fun Icon(key: String, runs: MutableMap<String, Int>, seen: MutableMap<String, Int>) {
    runs[key] = (runs[key] ?: 0) + 1
    seen[key] = badgeCountOf(key)
}

@Composable private fun Folder(keys: List<String>, runs: MutableMap<String, Int>, seen: MutableMap<String, Int>) {
    runs["folder"] = (runs["folder"] ?: 0) + 1
    seen["folder"] = badgeTotalOf(keys).first
}
