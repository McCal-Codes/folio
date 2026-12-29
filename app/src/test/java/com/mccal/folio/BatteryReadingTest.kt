package com.mccal.folio

import android.content.Intent
import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatteryReadingTest {
    private fun battery(level: Int?, scale: Int?, status: Int, plugged: Int) = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
        level?.let { putExtra(BatteryManager.EXTRA_LEVEL, it) }
        scale?.let { putExtra(BatteryManager.EXTRA_SCALE, it) }
        putExtra(BatteryManager.EXTRA_STATUS, status)
        putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
    }

    @Test fun `percent is level over scale`() {
        assertEquals(80, batteryReading(battery(40, 50, BatteryManager.BATTERY_STATUS_DISCHARGING, 0)).percent)
    }

    @Test fun `no level yet gives a null percent`() {
        assertNull(batteryReading(battery(null, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, 0)).percent)
        assertNull(batteryReading(battery(50, 0, BatteryManager.BATTERY_STATUS_DISCHARGING, 0)).percent)
    }

    // Samsung battery protection: plugged in but Android says not charging (#328).
    @Test fun `plugged in at a charge limit counts as charging`() {
        val reading = batteryReading(battery(80, 100, BatteryManager.BATTERY_STATUS_NOT_CHARGING, BatteryManager.BATTERY_PLUGGED_USB))
        assertTrue(reading.charging)
        assertEquals(80, reading.percent)
    }

    @Test fun `unplugged and discharging is not charging`() {
        assertFalse(batteryReading(battery(55, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, 0)).charging)
    }
}
