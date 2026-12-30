package com.mccal.folio

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val context: Context get() = ApplicationProvider.getApplicationContext()
private fun tap(name: String) = PendingIntent.getBroadcast(context, name.hashCode(), Intent(name), PendingIntent.FLAG_IMMUTABLE)
private fun action(label: String, input: RemoteInput? = null) =
    Notification.Action.Builder(null as Icon?, label, tap(label)).apply { input?.let(::addRemoteInput) }.build()

/** What a clock app posts while it rings: the alarm category, the whole screen asked for, and it can't be swiped away. */
private fun ringing(vararg actions: Notification.Action, category: String = Notification.CATEGORY_ALARM, fullScreen: Boolean = true, stays: Boolean = true) =
    Notification.Builder(context, "Firing").setCategory(category).setOngoing(stays)
        .apply { if (fullScreen) setFullScreenIntent(tap("screen"), true) }
        .apply { actions.forEach(::addAction) }.build()

/** Which notifications are a ringing alarm, and which of their buttons is Snooze. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmControlsTest {
    @Test fun `a ringing alarm offers its own buttons with Snooze first`() {
        val n = ringing(action("Stop"), action("Snooze"))
        assertTrue(AlarmControls.isRinging(n))
        assertEquals(listOf(AlarmButton(1, "Snooze", true), AlarmButton(0, "Stop", false)), AlarmControls.buttons(n))
    }

    @Test fun `upcoming, snoozed and missed alarms are not ringing`() {
        assertFalse(AlarmControls.isRinging(ringing(action("Dismiss"), fullScreen = false)))
        assertFalse(AlarmControls.isRinging(ringing(action("Dismiss"), stays = false)))
    }

    private val clock = "com.sec.android.app.clockpackage"
    /** As Samsung's Clock posted it on a Fold: no buttons, no full screen, and held by its service. A tap opens the Clock's alarm page. */
    private fun samsung(group: String? = "ALARM_GROUP_KEY", service: Boolean = true, channel: String = "firing", vararg actions: Notification.Action) =
        Notification.Builder(context, channel).setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setGroup(group).setContentIntent(tap("cancel"))
            .apply { actions.forEach(::addAction) }.build().apply { if (service) flags = flags or Notification.FLAG_FOREGROUND_SERVICE }

    @Test fun `Samsung's Clock has no buttons of its own, so it gets Snooze and Stop`() {
        val n = samsung()
        assertFalse(AlarmControls.isRinging(n))
        assertTrue(AlarmControls.isRinging(clock, n))
        assertEquals(listOf(AlarmButton(AlarmControls.SAMSUNG_SNOOZE, "Snooze", true), AlarmButton(AlarmControls.SAMSUNG_STOP, "Stop", false)),
            AlarmControls.ringing(clock, n, "Snooze", "Stop"))
        assertTrue("left to the Clock on a locked phone", RingingAlarm("k", clock, "", AlarmControls.ringing(clock, n, "Snooze", "Stop"), false).needsUnlock)
        assertNull("not one of its actions", AlarmControls.intent(n, AlarmButton(AlarmControls.SAMSUNG_STOP, "Stop", false)))
    }

    @Test fun `only Samsung's Clock, only an alarm, and only while it rings`() {
        assertFalse(AlarmControls.isRinging("com.example.clock", samsung()))
        assertFalse("snoozed", AlarmControls.isRinging(clock, samsung(service = false, actions = arrayOf(action("Dismiss")))))
        assertFalse("another group", AlarmControls.isRinging(clock, samsung(group = "OTHER")))
        assertFalse("another channel", AlarmControls.isRinging(clock, samsung(group = null)))
        assertEquals(emptyList<AlarmButton>(), AlarmControls.ringing("com.example.clock", samsung(), "Snooze", "Stop"))
    }

    /** As it was on a Fold, 16 Dec 2026, while a timer that ran out rang. */
    private fun samsungTimer() = samsung(group = null, channel = "notification_channel_firing_alarm_and_timer_in_dex")
    private fun button(index: Int) = AlarmButton(index, "", false)

    @Test fun `a Samsung timer that ran out gets Stop alone`() {
        assertTrue(AlarmControls.isRinging(clock, samsungTimer()))
        assertEquals(listOf(AlarmButton(AlarmControls.SAMSUNG_TIMER_STOP, "Stop", false)), AlarmControls.ringing(clock, samsungTimer(), "Snooze", "Stop"))
        assertEquals("android.intent.action.DISMISS_TIMER", AlarmControls.samsungRequest(clock, samsungTimer(), button(AlarmControls.SAMSUNG_TIMER_STOP))?.action)
    }

    @Test fun `a timer is never answered with an alarm's request, which would turn off the next alarm`() {
        assertNull(AlarmControls.samsungRequest(clock, samsungTimer(), button(AlarmControls.SAMSUNG_STOP)))
        assertNull(AlarmControls.samsungRequest(clock, samsungTimer(), button(AlarmControls.SAMSUNG_SNOOZE)))
        assertNull(AlarmControls.samsungRequest(clock, samsung(), button(AlarmControls.SAMSUNG_TIMER_STOP)))
        assertNull("no longer ringing", AlarmControls.samsungRequest(clock, samsung(service = false), button(AlarmControls.SAMSUNG_STOP)))
    }

    @Test fun `every request goes to Samsung's Clock only, and asks it to stay out of sight`() {
        val snooze = AlarmControls.samsungRequest(clock, samsung(), button(AlarmControls.SAMSUNG_SNOOZE))!!
        val stop = AlarmControls.samsungRequest(clock, samsung(), button(AlarmControls.SAMSUNG_STOP))!!
        val timer = AlarmControls.samsungRequest(clock, samsungTimer(), button(AlarmControls.SAMSUNG_TIMER_STOP))!!
        assertEquals("android.intent.action.SNOOZE_ALARM", snooze.action)
        assertEquals("android.intent.action.DISMISS_ALARM", stop.action)
        // Without this the Clock asks which alarm is meant when there is more than one.
        assertEquals("android.next", stop.getStringExtra(android.provider.AlarmClock.EXTRA_ALARM_SEARCH_MODE))
        listOf(snooze, stop, timer).forEach {
            assertEquals(clock, it.`package`)
            assertTrue(it.getBooleanExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false))
        }
    }

    @Test fun `an incoming call is not an alarm`() {
        assertFalse(AlarmControls.isRinging(ringing(action("Answer"), action("Decline"), category = Notification.CATEGORY_CALL)))
    }

    @Test fun `an alarm without buttons has nothing to show`() {
        assertFalse(AlarmControls.isRinging(ringing()))
    }

    @Test fun `a word Folio doesn't know still gets its button, at the same size as the rest`() {
        assertEquals(listOf(AlarmButton(0, "Schlummern", false), AlarmButton(1, "Aus", false)),
            AlarmControls.buttons(ringing(action("Schlummern"), action("Aus"))))
    }

    @Test fun `a button that asks for typing is left out`() {
        assertEquals(listOf("Stop"), AlarmControls.buttons(ringing(action("Note", RemoteInput.Builder("note").build()), action("Stop"))).map { it.label })
    }

    @Test fun `a button is pressed only while the app still has it under the same word`() {
        val drawn = AlarmControls.buttons(ringing(action("Snooze"), action("Stop")))
        assertNotNull(AlarmControls.intent(ringing(action("Snooze"), action("Stop")), drawn[1]))
        assertNull(AlarmControls.intent(ringing(action("Snooze"), action("Skip")), drawn[1]))
        assertNull(AlarmControls.intent(ringing(action("Snooze")), drawn[1]))
    }

    @Test fun `night words read on both buttons`() {
        for (id in listOf("red", "amber", "blue")) for (snooze in listOf(true, false)) {
            val (ink, card) = standByNightPalette(id).let { it.text to it.card }
            assertEquals("solid, so nothing behind it shows through", 1f, card.alpha, 0f)
            val ratio = contrastRatio(ink.toArgb(), ink.copy(alpha = alarmKeyNightFill(snooze)).compositeOver(card).toArgb())
            assertTrue("$id, snooze $snooze: $ratio", ratio >= 4.5f)
        }
    }
}

/** The glow behind the clock before and during an alarm: it must not go dark in between. */
class StandBySunriseTest {
    private val due = 1_000_000_000L
    private val minute = 60_000L
    private val alarm = RingingAlarm("k", "clock", "", listOf(AlarmButton(0, "Snooze", true), AlarmButton(1, "Stop", false)), true)

    @Test fun `it rises over the last fifteen minutes`() {
        assertEquals(0f, standBySunrise(due - 16 * minute, due, due, null), 0f)
        assertEquals(.5f, standBySunrise(due - 15 * minute / 2, due, due, null), .001f)
        assertEquals(1f, standBySunrise(due, due, due, null), 0f)
    }

    @Test fun `it holds from the alarm's time until the clock app rings, though Android already forgot the alarm`() {
        assertEquals(1f, standBySunrise(due, null, due, null), 0f)
        assertEquals(1f, standBySunrise(due + 2_000, null, due, null), 0f)
        assertEquals(1f, standBySunrise(due + 2_000, due + 24 * 60 * minute, due, null), 0f)
        assertEquals(1f, standBySunrise(due + 3_000, null, null, alarm), 0f)
    }

    @Test fun `tomorrow's alarm doesn't take over until this one has rung`() {
        val tomorrow = due + 24 * 60 * minute
        assertEquals(due, standBySunriseFor(due - minute, due, null, false))
        assertEquals(due, standBySunriseFor(due + 2_000, tomorrow, due, false))
        assertNull(standBySunriseFor(due + 3_000, tomorrow, due, true))
        assertEquals(tomorrow, standBySunriseFor(due + 9_000, tomorrow, null, false))
        assertEquals(tomorrow, standBySunriseFor(due + minute, tomorrow, due, false))
        assertNull("turned off before its time", standBySunriseFor(due - minute, null, due, false))
    }

    @Test fun `it goes when the alarm is stopped, turned off early, or never rings`() {
        assertEquals(0f, standBySunrise(due + 5_000, null, null, null), 0f)
        assertEquals(0f, standBySunrise(due - 5 * minute, null, due, null), 0f)
        assertEquals(0f, standBySunrise(due + SUNRISE_HOLD_MS, null, due, null), 0f)
    }

    @Test fun `a timer that ran out starts no sunrise`() {
        assertEquals(0f, standBySunrise(due, null, null, alarm.copy(buttons = listOf(AlarmButton(0, "Stop", false)))), 0f)
    }
}

/** The buttons themselves: sizes, taps, and what a locked phone may read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp")
class StandByAlarmPanelTest {
    @get:Rule val compose = createComposeRule()

    private val alarm = RingingAlarm("k", "clock", "Wake up", listOf(AlarmButton(0, "Snooze", true), AlarmButton(1, "Stop", false)), shownLocked = false)
    private val pressed = mutableListOf<String>()
    private var behind = 0

    private fun show(width: Int = 375, height: Int = 475, shown: RingingAlarm = alarm, locked: Boolean = false) = compose.setContent {
        Box(Modifier.size(width.dp, height.dp).clickable { behind++ }) {
            StandByAlarmPanel(shown, locked, night = false, Color.White, Color.Gray, FolioColors.SecondaryBackground, Modifier.fillMaxSize()) { pressed += it.label }
        }
    }
    private fun snooze() = compose.onNodeWithTag("standby-alarm-snooze").getUnclippedBoundsInRoot()
    private fun stop() = compose.onNodeWithTag("standby-alarm-button").getUnclippedBoundsInRoot()

    @Test fun `each button presses its own`() {
        show()
        compose.onNodeWithText("Snooze").performClick()
        compose.onNodeWithText("Stop").performClick()
        assertEquals(listOf("Snooze", "Stop"), pressed)
    }

    @Test fun `Snooze is the large one, above Stop`() {
        show()
        assertTrue("${snooze().height} and ${stop().height}", snooze().height > stop().height * 1.5f)
        assertTrue(snooze().bottom < stop().top)
        assertTrue(stop().height >= 48.dp)
    }

    @Test fun `a short half puts them side by side, still big enough to hit`() {
        show(width = 360, height = 170)
        assertTrue(snooze().right < stop().left)
        assertTrue(snooze().width > stop().width * 1.5f)
        assertTrue("${snooze().height}", snooze().height >= 48.dp)
    }

    @Test fun `a miss between the buttons does nothing`() {
        show()
        compose.onNodeWithTag("standby-alarm", useUnmergedTree = true).performTouchInput { down(Offset(4f, 4f)); up() }
        assertEquals(0, behind)
        assertEquals(emptyList<String>(), pressed)
    }

    @Test fun `a locked phone doesn't read out a private alarm's name`() {
        show(locked = true)
        compose.onAllNodesWithText("Wake up").assertCountEquals(0)
        compose.onNodeWithText("Alarm").assertExists()
    }

    @Test fun `a locked phone may show a public one`() {
        show(shown = alarm.copy(shownLocked = true), locked = true)
        compose.onNodeWithText("Wake up").assertExists()
    }
}

/** StandBy itself, driven by the Island tester's silent alarm. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h420dp-land")
class StandByAlarmFaceTest {
    @get:Rule val compose = createComposeRule()

    private val dev: Context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) {
        override fun getPackageName() = "com.mccal.folio.dev"
    }

    @After fun quiet() = IslandTester.clear(dev)

    private fun show(config: StandByEffectiveConfig, posture: StandByPosture = StandByPosture.LANDSCAPE) {
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                StandByFace(status = DeviceStatus(battery = 83, charging = true), posture = posture, config = config)
            }
        }
        IslandTester.alarm(dev)
    }
    private fun shown() = compose.onAllNodesWithTag("standby-alarm").fetchSemanticsNodes().isNotEmpty()

    @Test fun `the half under the clock becomes the alarm and goes back after it`() {
        show(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER))
        compose.waitUntil(5_000) { shown() }
        val (alarm, face) = compose.onNodeWithTag("standby-alarm").getUnclippedBoundsInRoot() to compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue("the clock keeps the upper half: $alarm in $face", alarm.top >= face.height * .45f)
        assertTrue("in the middle, under the clock: $alarm in $face", alarm.left < face.width * .3f && alarm.right > face.width * .7f)
        IslandTester.clear(dev)
        compose.waitUntil(5_000) { !shown() }
    }

    @Test fun `an open book keeps the alarm under the clock on one page`() {
        show(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER), StandByPosture.BOOK)
        compose.waitUntil(5_000) { shown() }
        val (alarm, face) = compose.onNodeWithTag("standby-alarm").getUnclippedBoundsInRoot() to compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue("$alarm in $face", alarm.right <= face.width * .5f && alarm.top >= face.height * .4f)
    }

    @Test fun `StandBy without its package stays as it was`() {
        show(StandByEffectiveConfig.LEGACY_0_6_9)
        compose.waitUntil(5_000) { IslandListenerService.ringing.value != null }
        compose.waitForIdle()
        assertFalse(shown())
    }

    @Test fun `the test alarm that ignores its buttons rings on after Stop`() {
        show(StandByEffectiveConfig(activePackage = true, nightMode = StandByNightMode.NEVER))
        IslandTester.alarm(dev, answers = false)
        compose.waitUntil(5_000) { IslandListenerService.ringing.value?.key == IslandTester.DEAF_KEY }
        compose.waitUntil(5_000) { shown() }
        compose.onNodeWithText("Stop").performClick()
        compose.waitForIdle()
        assertTrue(shown())
    }

    @Test fun `a public build can't be given a made-up alarm`() {
        val public = object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) { override fun getPackageName() = "com.mccal.folio" }
        assertFalse(IslandTester.alarm(public))
    }
}
