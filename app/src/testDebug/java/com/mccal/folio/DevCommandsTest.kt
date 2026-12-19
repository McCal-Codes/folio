package com.mccal.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The adb commands reach the Island tester, and a kind that does not exist does nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevCommandsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dev: Context = object : ContextWrapper(app) { override fun getPackageName() = "com.mccal.folio.dev" }

    @Before fun fresh() { IslandTester.clear(dev); StandByPause.pauseFor(0) }
    @After fun done() { IslandTester.clear(dev); StandByPause.pauseFor(0) }

    private fun send(action: String, kind: String? = null) =
        DevCommands().onReceive(dev, Intent(DevCommands.action(dev, action)).apply { kind?.let { putExtra("kind", it) } })

    @Test fun `every kind reaches the tester`() {
        for (kind in DevCommands.kinds.keys) assertTrue(kind, DevCommands.run(dev, kind))
    }

    @Test fun `a command through the receiver shows the state, and clear removes it`() {
        send(DevCommands.ISLAND, "countdown")
        assertNotNull(IslandTester.fake.value)
        send(DevCommands.ISLAND, "clear")
        assertNull(IslandTester.fake.value)
    }

    @Test fun `an unknown kind does nothing`() {
        assertFalse(DevCommands.run(dev, "nope"))
        send(DevCommands.ISLAND, "nope")
        send(DevCommands.ISLAND)
        assertNull(IslandTester.fake.value)
    }

    @Test fun `the StandBy pause command holds StandBy off, and 0 lets it back`() {
        DevCommands().onReceive(dev, Intent(DevCommands.action(dev, DevCommands.STANDBY_PAUSE)).putExtra("minutes", 5))
        assertTrue(StandByPause.paused())
        DevCommands().onReceive(dev, Intent(DevCommands.action(dev, DevCommands.STANDBY_PAUSE)).putExtra("minutes", 0))
        assertFalse(StandByPause.paused())
    }

    @Test fun `the tent record command answers whoever asked`() {
        val before = TentLightLog.on
        TentLightLog.on = true
        TentLightLog.add("Hinge 90")
        send(DevCommands.TENT_RECORD) // Nobody waits for an answer: nothing to do, and no crash.
        var answer: String? = null
        app.registerReceiver(DevCommands(), android.content.IntentFilter(DevCommands.action(app, DevCommands.TENT_RECORD)), Context.RECEIVER_NOT_EXPORTED)
        app.sendOrderedBroadcast(Intent(DevCommands.action(app, DevCommands.TENT_RECORD)).setPackage(app.packageName), null, object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { answer = resultData }
        }, null, 0, null, null)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("$answer", answer.orEmpty().contains("Hinge 90"))
        TentLightLog.lines.clear(); TentLightLog.on = before
    }

    @Test fun `the StandBy pause command without minutes holds it off for ten`() {
        val before = android.os.SystemClock.elapsedRealtime()
        send(DevCommands.STANDBY_PAUSE)
        assertTrue(StandByPause.until.longValue >= before + 10 * 60_000L)
    }
}
