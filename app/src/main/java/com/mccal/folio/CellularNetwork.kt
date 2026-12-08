package com.mccal.folio

import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.compose.ui.unit.Dp

/** The network type the status rail names beside the signal, as the carrier's own display rules report it. */
enum class CellularNetwork(@androidx.annotation.StringRes val label: Int) {
    G5(R.string.network_type_5g),
    G5_PLUS(R.string.network_type_5g_plus),
    LTE(R.string.network_type_lte),
    G3(R.string.network_type_3g),
    G2(R.string.network_type_2g),
}

/**
 * What to call the network, from [TelephonyDisplayInfo]'s two numbers: the type the phone is on and the override the
 * carrier asks to show (5G over an LTE anchor, or 5G+ for the faster kind). Null for a type with no name here.
 */
internal fun cellularNetworkOf(networkType: Int, overrideType: Int): CellularNetwork? = when {
    overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> CellularNetwork.G5_PLUS
    overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> CellularNetwork.G5
    networkType == TelephonyManager.NETWORK_TYPE_NR -> CellularNetwork.G5
    networkType == TelephonyManager.NETWORK_TYPE_LTE -> CellularNetwork.LTE
    networkType in THREE_G -> CellularNetwork.G3
    networkType in TWO_G -> CellularNetwork.G2
    else -> null
}

private val THREE_G = setOf(
    TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
    TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_EVDO_0,
    TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD,
    TelephonyManager.NETWORK_TYPE_TD_SCDMA,
)
private val TWO_G = setOf(
    TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_CDMA,
    TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_GSM,
)

/** The slider's range for the status circle, as a multiple of its usual size; 1 is the size before there was a slider. */
internal const val STATUS_GLYPH_SCALE_MIN = .8f
internal const val STATUS_GLYPH_SCALE_MAX = 1.6f

/**
 * How big the status circle draws: [base] (today's size, which follows the Home icon within its floor and cap) times
 * [scale], never wider than the rail ([availableWidth]). A scale of 1 gives exactly [base] clamped to the rail.
 */
internal fun statusGlyphSize(base: Dp, scale: Float, availableWidth: Dp): Dp =
    minOf(base * scale.coerceIn(STATUS_GLYPH_SCALE_MIN, STATUS_GLYPH_SCALE_MAX), availableWidth)
