package com.mccal.folio

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Follow Battery Saver: what Home draws while Battery Saver is on, the setting row, and the system holder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PowerLookTest {
    @get:Rule val compose = createComposeRule()

    private val saved = LauncherState(panelBlur = .8f, widgetGlass = .3f, glassOutline = .1f, liquidGlass = LiquidGlass(on = true))

    @Test fun `the saved state is untouched`() {
        val before = saved.copy()
        PowerLook.effective(saved, true)
        assertEquals(before, saved)
        assertTrue(saved.liquidGlass.on)
        assertEquals(.8f, saved.panelBlur, 0f)
    }

    @Test fun `every override applies while Battery Saver is on`() {
        val drawn = PowerLook.effective(saved, true)
        assertEquals(0f, drawn.panelBlur, 0f)
        assertFalse(drawn.liquidGlass.on)
        assertEquals(saved.reduceMotion, drawn.reduceMotion)
        assertTrue(drawn.widgetGlass >= .9f)
        assertTrue(drawn.glassOutline >= .45f)
        assertTrue(drawn.statusStyle.railGlass >= .9f)
    }

    @Test fun `Battery Saver off draws the saved look`() = assertSame(saved, PowerLook.effective(saved, false))

    @Test fun `with the setting off nothing changes`() {
        val off = saved.copy(followBatterySaver = false)
        assertSame(off, PowerLook.effective(off, true))
        assertSame(off, PowerLook.effective(off, 1f))
        assertFalse(PowerLook.solid(off, 1f))
    }

    @Test fun `Settings shows the saved Reduce Motion, blur, Liquid Glass and glass while the look is active`() {
        val drawn = PowerLook.effective(saved, 1f)
        val shown = PowerLook.forSettings(drawn, saved, 1f, solidWithoutPower = false)
        assertFalse(shown.reduceMotion)
        assertEquals(.8f, shown.panelBlur, 0f)
        assertTrue(shown.liquidGlass.on)
        assertEquals(.3f, shown.widgetGlass, 0f)
        assertEquals(.1f, shown.glassOutline, 0f)
        assertEquals(saved.statusStyle.railGlass, shown.statusStyle.railGlass, 0f)
    }

    @Test fun `Settings keeps the solid glass of Reduce Transparency, as before`() {
        val solidAlready = PowerLook.effective(saved, 1f).withSolidGlass()
        val shown = PowerLook.forSettings(solidAlready, saved, 1f, solidWithoutPower = true)
        assertTrue(shown.widgetGlass >= .9f)
        assertEquals(.8f, shown.panelBlur, 0f)
    }

    @Test fun `with Battery Saver off Settings reads the drawn state`() {
        val drawn = PowerLook.effective(saved, 0f)
        assertSame(drawn, PowerLook.forSettings(drawn, saved, 0f, false))
    }

    @Test fun `the setting is on by default`() = assertTrue(LauncherState().followBatterySaver)

    @Test fun `the fade eases the values and switches the on-off ones at the middle`() {
        val quarter = PowerLook.effective(saved, .25f)
        assertEquals(.6f, quarter.panelBlur, 1e-4f)
        assertTrue(quarter.liquidGlass.on)
        val half = PowerLook.effective(saved, .5f)
        assertFalse(half.liquidGlass.on)
        assertTrue(PowerLook.stills(saved, .5f))
        assertFalse(PowerLook.stills(saved, .25f))
        assertFalse(PowerLook.stills(saved.copy(followBatterySaver = false), 1f))
        assertTrue(PowerLook.solid(saved, .5f))
        assertFalse(PowerLook.solid(saved, .25f))
    }

    @Test fun `the fade is read in four steps`() {
        assertEquals(setOf(0f, .25f, .5f, .75f, 1f), (0..100).map { PowerLook.quantize(it / 100f) }.toSet())
    }

    @Test fun `the setting row shows its state and toggles`() {
        val on = mutableStateOf(true)
        compose.setContent { SettingsSwitch("Follow Battery Saver", on.value, { on.value = it }, "follow-battery-saver-switch") }
        compose.onNodeWithTag("follow-battery-saver-switch").assertIsOn()
        compose.onNodeWithTag("follow-battery-saver-switch").performClick()
        compose.runOnIdle { assertFalse(on.value) }
        compose.onNodeWithTag("follow-battery-saver-switch").assertIsOff()
    }

    @Test fun `the holder follows the system setting while started and stops listening when stopped`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val power = shadowOf(context.getSystemService(android.os.PowerManager::class.java))
        power.setIsPowerSaveMode(false)
        val holder = BatterySaverHolder(context)
        assertFalse(holder.on.value)
        holder.start()
        power.setIsPowerSaveMode(true)
        context.sendBroadcast(android.content.Intent(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(holder.on.value)
        holder.stop()
        power.setIsPowerSaveMode(false)
        context.sendBroadcast(android.content.Intent(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("stopped: no longer listening", holder.on.value)
    }
}
