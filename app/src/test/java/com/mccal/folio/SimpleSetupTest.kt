package com.mccal.folio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First setup's Simple branch: only behind its gate, three pages that skip navigation and Advanced, and a resumable pick. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SimpleSetupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `with the gate shut, setup has no branch pages, and navigation and Advanced are no longer pages`() {
        assertFalse("no branch, whatever was asked for or saved", simpleSetupBranch(gateOpen = false, wanted = true))
        assertEquals(listOf("welcome", "feel", "home", "done"), setupPageKeys(homeDone = false, simpleBranch = false))
        assertEquals(listOf("welcome", "feel", "done"), setupPageKeys(homeDone = true, simpleBranch = false))
        for (home in listOf(false, true)) for (apps in listOf(false, true)) for (search in listOf(false, true)) {
            val keys = setupPageKeys(home, simpleBranch = false, homeApps = apps, searchChoice = search)
            assertTrue(SimpleSetupPages.all.none { it in keys })
            assertTrue("navigation is a row on the starting point page", "nav" !in keys)
            assertTrue("System Bridge is in Finish setting up", "adv" !in keys)
            assertEquals(!home, "home" in keys); assertEquals(apps, "apps" in keys); assertEquals(search, "search" in keys)
        }
    }

    @Test fun `the Home apps page sits after the starting point, and the branch keeps its own`() {
        assertEquals(listOf("welcome", "feel", "apps", "home", "done"), setupPageKeys(homeDone = false, simpleBranch = false, homeApps = true))
        assertEquals(listOf("welcome", "feel", "su-style", "su-apps", "home", "su-ready"), setupPageKeys(homeDone = false, simpleBranch = true, homeApps = true))
    }

    @Test fun `the branch has three pages, drops navigation and Advanced, and still asks for Home`() {
        assertEquals(listOf("welcome", "feel", "su-style", "su-apps", "home", "su-ready"),
            setupPageKeys(homeDone = false, simpleBranch = true))
        assertEquals(listOf("welcome", "feel", "su-style", "su-apps", "su-ready"), setupPageKeys(homeDone = true, simpleBranch = true))
        assertTrue("a restart mid-branch comes back into it", simpleSetupBranch(gateOpen = true, wanted = "su-apps" in SimpleSetupPages.all))
    }

    @Test fun `the helper's picks survive a restart, start checked, and never leave Home empty`() {
        val prefs = context.getSharedPreferences("setup_experience_test", Context.MODE_PRIVATE)
        val offered = listOf("com.phone/.P", "com.msg/.M")
        val choices = SimpleSetupChoices(prefs)
        assertEquals(SimpleStyle.LIST, choices.style)
        assertEquals("everything the phone offers starts checked", offered, choices.apps(offered))
        choices.pick(SimpleStyle.GRID)
        choices.toggle("com.msg/.M", offered)
        choices.toggle("com.phone/.P", offered)
        assertEquals("the last checked app stays", listOf("com.phone/.P"), choices.apps(offered))
        val again = SimpleSetupChoices(prefs)
        assertEquals(SimpleStyle.GRID, again.style)
        assertEquals(listOf("com.phone/.P"), again.apps(offered))
        again.clear()
        assertEquals(SimpleStyle.LIST, SimpleSetupChoices(prefs).style)
    }

    @Test fun `the first-open line shows once, after setup, and never again after OK`() {
        assertFalse(SimpleFirstOpen.pending(context))
        SimpleFirstOpen.arm(context)
        assertTrue(SimpleFirstOpen.pending(context))
        SimpleFirstOpen.done(context)
        assertFalse(SimpleFirstOpen.pending(context))
    }

    @Test fun `what Search opens is asked after the Home apps only where the Google app answers`() {
        assertEquals(listOf("welcome", "feel", "apps", "search", "home", "done"),
            setupPageKeys(homeDone = false, simpleBranch = false, homeApps = true, searchChoice = true))
        assertEquals(listOf("welcome", "feel", "search", "done"), setupPageKeys(homeDone = true, simpleBranch = false, searchChoice = true))
        assertEquals(false, "search" in setupPageKeys(homeDone = false, simpleBranch = true, searchChoice = true))
    }
}
