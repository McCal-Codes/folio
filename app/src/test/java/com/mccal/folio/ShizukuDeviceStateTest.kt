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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShizukuDeviceStateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // What `dumpsys device_state` prints on Android 14: DeviceState's own toString, one per supported state.
    private val android14 = """
        DEVICE STATE MANAGER (dumpsys device_state)
          mCommittedState=Optional[DeviceState{identifier=3, name='OPENED', app_accessible=true}]
          mPendingState=Optional.empty
          mBaseState=Optional[DeviceState{identifier=3, name='OPENED', app_accessible=true}]

          Supported states: size=4
            0: DeviceState{identifier=0, name='CLOSED', app_accessible=true}
            1: DeviceState{identifier=1, name='HALF_OPENED', app_accessible=true}
            2: DeviceState{identifier=2, name='TENT', app_accessible=true}
            3: DeviceState{identifier=3, name='OPENED', app_accessible=true}
    """.trimIndent()

    private val android15 = """
        Supported states: size=3
          DeviceState{identifier=0, name='CLOSED', app_accessible=true, cancel_when_requester_not_on_top=false}
          DeviceState{identifier=5, name='tent', app_accessible=false, cancel_when_requester_not_on_top=false}
          DeviceState{identifier=7, name='TENT', app_accessible=true, cancel_when_requester_not_on_top=true}
    """.trimIndent()

    @Test fun `an Android 14 dump names its states and its tent`() {
        val states = DeviceStateNames.parse(android14)
        assertEquals(mapOf(3 to "OPENED", 0 to "CLOSED", 1 to "HALF_OPENED", 2 to "TENT"), states)
        assertEquals(setOf(2), DeviceStateNames.tentIds(states))
    }

    @Test fun `an Android 15 dump may have more than one tent, in any case`() {
        assertEquals(setOf(5, 7), DeviceStateNames.tentIds(DeviceStateNames.parse(android15)))
    }

    @Test fun `the same id twice keeps its first name`() {
        val states = DeviceStateNames.parse("DeviceState{identifier=2, name='TENT'} DeviceState{identifier=2, name='OPENED'}")
        assertEquals(mapOf(2 to "TENT"), states)
    }

    @Test fun `no tent, and garbage, read as no tent or nothing`() {
        assertEquals(emptySet<Int>(), DeviceStateNames.tentIds(DeviceStateNames.parse("DeviceState{identifier=0, name='CLOSED', app_accessible=true}")))
        assertTrue(DeviceStateNames.parse(null).isEmpty())
        assertTrue(DeviceStateNames.parse("").isEmpty())
        assertTrue(DeviceStateNames.parse("Permission Denial: can't dump device_state").isEmpty())
        assertTrue(DeviceStateNames.parse("DeviceState{identifier=x, name='TENT'} DeviceState{name='TENT'}").isEmpty())
        assertEquals(setOf<Int>(), DeviceStateNames.tentIds(DeviceStateNames.parse("DeviceState{identifier=99999999999, name='TENT'}")))
    }

    @Test fun `saved ids make the tent readable and stay out of a setup backup`() {
        assertTrue(savedTentStateIds(context).isEmpty())
        saveTentStateIds(context, emptySet())
        assertFalse(tentStateListed(context))
        saveTentStateIds(context, setOf(7, 2))
        assertEquals(setOf(2, 7), savedTentStateIds(context))
        assertTrue(tentStateListed(context))
        assertFalse(SetupPrefs.allowed(SetupPrefs.FOLIO, "tent_state_ids"))
        assertFalse(SetupPrefs.allowed(SetupPrefs.FOLIO, "tent_listed"))
    }

    @Test fun `saving the ids changes a setting Home watches, so its tent way follows without a restart`() {
        val changed = mutableListOf<String?>()
        val prefs = context.getSharedPreferences("folio", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> changed += key }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        saveTentStateIds(context, setOf(1))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        assertTrue(changed.isNotEmpty())
        assertTrue(changed.all { it in TENT_READABLE_KEYS })
        assertTrue(TaughtTent.KEY in TENT_READABLE_KEYS)
    }

    private fun broker(running: Boolean, granted: Boolean, off: Boolean = false, safe: Boolean = false) =
        CapabilityBroker({ listOf(ShizukuDeviceStateProvider({ running }, { granted })) }, integrationOff = { off }, safeMode = { safe })

    @Test fun `the provider follows Shizuku, and the switch and Safe Mode stop it`() {
        val cap = FolioCapability.DEVICE_STATE_NAMES
        assertEquals(UnavailableReason.UNSUPPORTED, broker(running = false, granted = false).state(cap).reason)
        assertEquals(UnavailableReason.NOT_GRANTED, broker(running = true, granted = false).state(cap).reason)
        assertTrue(broker(running = true, granted = true).state(cap).available)
        assertEquals(PrivilegeTier.SHIZUKU, broker(running = true, granted = true).state(cap).via)
        assertEquals(UnavailableReason.DISABLED_BY_USER, broker(running = true, granted = true, off = true).state(cap).reason)
        assertEquals(UnavailableReason.SAFE_MODE, broker(running = true, granted = true, safe = true).state(cap).reason)
        var ran = false
        assertEquals("fell back", broker(running = true, granted = true, off = true).perform(cap, { "fell back" }) { ran = true; "ran" })
        assertFalse(ran)
    }

    @Test fun `Shizuku that is not installed reads as unsupported, never a crash`() {
        assertEquals(UnavailableReason.UNSUPPORTED, CapabilityBroker({ listOf(ShizukuDeviceStateProvider()) }).state(FolioCapability.DEVICE_STATE_NAMES).reason)
    }

    @Test fun `the capability is A3 and read only`() {
        assertEquals(FolioCapability.DEVICE_STATE_NAMES, FolioCapability.fromId("device.state.names"))
        assertEquals(PrivilegeTier.SHIZUKU, FolioCapability.DEVICE_STATE_NAMES.minTier)
        assertEquals(OperationRisk.OBSERVE, FolioCapability.DEVICE_STATE_NAMES.risk)
    }
}
