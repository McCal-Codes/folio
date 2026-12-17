package com.mccal.folio

import android.content.Context
import android.net.http.HttpEngine
import android.os.Build
import androidx.annotation.RequiresApi
import com.mccal.folio.market.UrlHttpClient
import java.net.HttpURLConnection
import java.net.URL

/**
 * How the Market opens a connection. Android 14 and later have a network engine that tries a host's IPv4 and IPv6 addresses together, so
 * a network where one of them goes nowhere costs half a second rather than seconds for each address. Older phones, plain HTTP to this
 * phone and a phone whose engine doesn't start use `HttpURLConnection`. [UrlHttpClient]'s rules are the same over both.
 */
internal object FolioConnections {
    /** The engine for this run, or null once it failed to start, so that is only tried once. */
    @Volatile private var engine: Result<HttpURLConnectionOpener>? = null

    private fun interface HttpURLConnectionOpener { fun open(url: URL): HttpURLConnection }

    /** The client for everything the Market downloads; Folio Dev's may also read a source served from this phone. */
    fun client(context: Context): UrlHttpClient {
        val app = context.applicationContext ?: context
        return UrlHttpClient(allowLocalhost = com.mccal.folio.market.MarketFeature.isDevBuild(context.packageName), open = { open(app, it) })
    }

    private fun open(context: Context, url: URL): HttpURLConnection {
        val fast = if (Build.VERSION.SDK_INT >= 34 && url.protocol.equals("https", ignoreCase = true)) engine(context) else null
        return fast?.open(url) ?: url.openConnection() as HttpURLConnection
    }

    @RequiresApi(34)
    private fun engine(context: Context): HttpURLConnectionOpener? = (engine ?: synchronized(this) {
        engine ?: runCatching {
            // No cache and no cookies: Folio keeps its own copies, and a source must not be able to tell phones apart.
            val made = HttpEngine.Builder(context).setUserAgent(UrlHttpClient.USER_AGENT)
                .setEnableHttpCache(HttpEngine.Builder.HTTP_CACHE_DISABLED, 0).build()
            HttpURLConnectionOpener { made.openConnection(it) as HttpURLConnection }
        }.also { engine = it }
    }).getOrNull()
}
