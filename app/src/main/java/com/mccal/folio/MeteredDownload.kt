package com.mccal.folio

import android.content.Context
import android.net.ConnectivityManager
import android.text.format.Formatter

/** Whether the connection in use is billed or capped by amount (mobile data, a hotspot), as Android reports it. False when it cannot be read. */
internal fun onMeteredNetwork(context: Context): Boolean =
    runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull() == true

/** Whether the connection is metered now, and again whenever it changes while the caller is on screen. */
@androidx.compose.runtime.Composable
internal fun rememberMeteredNetwork(): androidx.compose.runtime.State<Boolean> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val metered = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(onMeteredNetwork(context)) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                metered.value = !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
            override fun onLost(network: android.net.Network) { metered.value = onMeteredNetwork(context) }
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    return metered
}

/** The size a metered-data warning names, in the phone's own units; null when there is nothing worth warning about. */
internal fun meteredSizeText(context: Context, bytes: Long?): String? = bytes?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }

/** What Get downloads in all: [bytes] over every package fetched from a source, and whether each of them listed a size. */
internal data class PlanDownload(val bytes: Long, val complete: Boolean)

/**
 * The package and every package it also installs, less what is inside Folio already (nothing to fetch). Null when nothing
 * is fetched at all. One that lists no size leaves [PlanDownload.complete] false, so the warning says "at least".
 */
internal fun planDownload(size: Int?, builtIn: Boolean, alsoInstalls: List<com.mccal.folio.market.PlanStep>): PlanDownload? {
    val sizes = buildList {
        if (!builtIn) add(size)
        alsoInstalls.filter { it.listing.sourceKind != com.mccal.folio.market.Source.Kind.BUILT_IN }.forEach { add(it.listing.listing.size) }
    }
    if (sizes.isEmpty()) return null
    return PlanDownload(sizes.sumOf { it?.toLong() ?: 0L }, sizes.all { it != null })
}
