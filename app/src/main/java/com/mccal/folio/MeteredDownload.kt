package com.mccal.folio

import android.content.Context
import android.net.ConnectivityManager
import android.text.format.Formatter

/** Whether the connection in use is billed or capped by amount (mobile data, a hotspot), as Android reports it. False when it cannot be read. */
internal fun onMeteredNetwork(context: Context): Boolean =
    runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull() == true

/** The size a metered-data warning names, in the phone's own units; null when there is nothing worth warning about. */
internal fun meteredSizeText(context: Context, bytes: Long?): String? = bytes?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
