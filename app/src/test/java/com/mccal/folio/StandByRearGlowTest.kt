package com.mccal.folio

import android.content.Context
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.core.ExperimentalWindowApi
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cover screen can go away between asking for StandBy's glow and showing it (a crash on a Fold8, 15 Dec 2026). */
@OptIn(ExperimentalWindowApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
class StandByRearGlowTest {
    private class Session(private val coverGone: Boolean = false) : WindowAreaSessionPresenter {
        var shown = 0
        var closes = 0
        override val context: Context = ApplicationProvider.getApplicationContext()
        override val window: android.view.Window? = null
        override fun setContentView(view: View) {
            if (coverGone) throw WindowManager.InvalidDisplayException("the specified display can not be found")
            shown++
        }
        override fun close() { closes++ }
    }

    private val glow = StandByRearGlow { }

    @Test fun `a cover that went away closes the glow instead of Folio`() {
        val session = Session(coverGone = true)
        glow.onSessionStarted(session)
        assertEquals(1, session.closes)
    }

    @Test fun `a glow that starts after StandBy ended is closed, not shown`() {
        val session = Session()
        glow.close()
        glow.onSessionStarted(session)
        assertEquals(0, session.shown)
        assertEquals(1, session.closes)
    }

    @Test fun `a glow is shown, and closed once`() {
        val session = Session()
        glow.onSessionStarted(session)
        assertEquals(1, session.shown)
        glow.close()
        glow.close()
        assertEquals(1, session.closes)
    }

    @Test fun `it says when the cover has it, and when the cover is gone`() {
        val said = mutableListOf<Boolean>()
        val glow = StandByRearGlow(onUp = { said += it }) { }
        glow.onSessionStarted(Session())
        assertEquals(listOf(true), said)
        glow.onSessionEnded(null)
        assertEquals(false, said.last())
    }

    @Test fun `the cover is asked for once at a time, and not forever`() {
        var asks = 0
        glow.ask { asks++ }
        glow.ask { asks++; error("one is already active") }
        assertEquals("Android says twice that the cover is free", 1, asks)
        val session = Session()
        glow.onSessionStarted(session)
        assertEquals(1, session.shown)
        assertEquals("still up", 0, session.closes)
        glow.onSessionEnded(null)
        glow.ask { asks++; error("not now") }
        assertEquals("free again after it ended", 2, asks)
        repeat(9) { glow.ask { asks++; error("not now") } }
        assertEquals(4, asks)
    }
}
