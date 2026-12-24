package com.mccal.folio

import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StatusCircleAndNetworkTest {
    private val none = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE

    @Test fun `the default scale leaves the circle at today's size`() {
        assertEquals(40.dp, statusGlyphSize(40.dp, 1f, 80.dp))
        assertEquals(36.dp, statusGlyphSize(36.dp, 1f, 80.dp))
        // Still held to the rail's width, as before.
        assertEquals(30.dp, statusGlyphSize(40.dp, 1f, 30.dp))
    }

    @Test fun `the scale grows and shrinks the circle but never past the rail`() {
        assertEquals(60.dp, statusGlyphSize(40.dp, 1.5f, 80.dp))
        assertEquals(32.dp, statusGlyphSize(40.dp, .8f, 80.dp))
        assertEquals(50.dp, statusGlyphSize(40.dp, 1.6f, 50.dp))
        // A value outside the slider's range is brought back into it.
        assertEquals(64.dp, statusGlyphSize(40.dp, 9f, 100.dp))
    }

    @Test fun `scale and network switch are saved, restored and default to nothing changed`() {
        val style = StatusStyle(glyphScale = 1.3f, showNetworkType = true)
        assertEquals(style, StatusStyle.fromJson(style.toJson()))
        val old = StatusStyle.fromJson(org.json.JSONObject())
        assertEquals(1f, old.glyphScale, 0f)
        assertFalse(old.showNetworkType)
        assertEquals(STATUS_GLYPH_SCALE_MAX, StatusStyle.fromJson(org.json.JSONObject().put("glyphScale", 50.0)).glyphScale, 0f)
    }

    @Test fun `network types are named`() {
        assertEquals(CellularNetwork.LTE, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_LTE, none))
        assertEquals(CellularNetwork.G5, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_NR, none))
        assertEquals(CellularNetwork.G3, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_HSPAP, none))
        assertEquals(CellularNetwork.G2, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_EDGE, none))
        assertNull(cellularNetworkOf(TelephonyManager.NETWORK_TYPE_UNKNOWN, none))
    }

    @Test fun `the carrier's 5G override wins over the LTE anchor`() {
        assertEquals(CellularNetwork.G5, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA))
        assertEquals(CellularNetwork.G5_PLUS, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED))
        assertEquals(CellularNetwork.LTE, cellularNetworkOf(TelephonyManager.NETWORK_TYPE_LTE, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))
    }
}
