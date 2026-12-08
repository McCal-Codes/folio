package com.mccal.folio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** What the widget is doing besides showing its saved answer. */
internal enum class WeatherStatus { IDLE, LOCATING, LOADING, NO_LOCATION, FAILED }

/**
 * Where the Weather widget's answer comes from and where it is kept. Nothing here runs by itself: a card that is on screen, with Folio in
 * front, calls [refresh] (see WeatherWidget.kt), so there is no service, no worker and no fetch in the background. The saved answer is
 * one JSON string in SharedPreferences (the forecast, when it was fetched and the rounded place) and is never part of a layout backup.
 */
internal object WeatherRepository {
    private const val PREFS = "folio_weather"
    private const val KEY = "cache"
    private const val LOCATION_TIMEOUT_MS = 10_000L

    private val cache = MutableStateFlow<WeatherCache?>(null)
    private val statusFlow = MutableStateFlow(WeatherStatus.IDLE)
    private val refreshRequests = MutableStateFlow(0)
    private val mutex = Mutex()
    private var loaded = false
    private var lastTry = 0L
    private var lastTryPlace: Pair<Double, Double>? = null

    val answer: StateFlow<WeatherCache?> get() = cache
    val status: StateFlow<WeatherStatus> get() = statusFlow
    /** Counts the person's Refresh taps; a card that is on screen answers each with a forced [refresh]. */
    val refreshTaps: StateFlow<Int> get() = refreshRequests

    fun requestRefresh() { refreshRequests.value += 1 }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        cache.value = weatherCacheFromJson(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    }

    /** Whether the person has said no to the location question: after that Android may stop asking, and the card opens Settings instead. */
    fun refused(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("refused", false)
    fun setRefused(context: Context, value: Boolean) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("refused", value).apply()

    /** The saved answer, read once. Cheap enough to call when a card appears. */
    fun restore(context: Context) = load(context.applicationContext)

    /**
     * Asks for a new forecast if the saved one is older than 30 minutes or was made for another rounded place, or always with [force].
     * Offline or on any error the saved answer stays; a try is not repeated sooner than 30 minutes (for the same place) unless [force].
     */
    suspend fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (!hasPermission(app)) return
        mutex.withLock {
          // A try cut short (the card left the screen, Folio went to the back) must not leave the card saying "Finding your
          // location" for good, and must not count as a try: the next one starts at once.
          try {
            load(app)
            val now = System.currentTimeMillis()
            val unit = weatherUnitFor(Locale.getDefault().country)
            val saved = cache.value
            val savedFresh = weatherCacheFresh(saved, now, saved?.latitude ?: 0.0, saved?.longitude ?: 0.0, unit)
            // A last known place costs nothing; only without one, and without a good answer, does the phone get asked to find itself.
            var place = lastKnown(app)
            if (place == null) {
                if (savedFresh && !force) return
                statusFlow.value = WeatherStatus.LOCATING
                place = current(app)
            }
            if (place == null) { statusFlow.value = if (saved == null) WeatherStatus.NO_LOCATION else WeatherStatus.IDLE; return }
            val rounded = roundCoordinate(place.latitude) to roundCoordinate(place.longitude)
            if (!force && weatherCacheFresh(saved, now, rounded.first, rounded.second, unit)) { statusFlow.value = WeatherStatus.IDLE; return }
            if (!force && lastTryPlace == rounded && now - lastTry in 0 until WEATHER_MAX_AGE_MS) { statusFlow.value = WeatherStatus.IDLE; return }
            statusFlow.value = WeatherStatus.LOADING
            val fresh = withContext(Dispatchers.IO) {
                runCatching {
                    val reply = NewsHttp.get(weatherUrl(rounded.first, rounded.second, unit), WEATHER_MAX_BYTES, "application/json", setOf(WEATHER_HOST))
                    parseWeather(String(reply.bytes, Charsets.UTF_8), System.currentTimeMillis(), unit)
                }.getOrNull()
            }
            lastTry = now
            lastTryPlace = rounded
            if (fresh == null) { statusFlow.value = WeatherStatus.FAILED; return }
            val next = WeatherCache(fresh, rounded.first, rounded.second)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.toJson()).apply()
            cache.value = next
            statusFlow.value = WeatherStatus.IDLE
          } finally {
            if (statusFlow.value == WeatherStatus.LOCATING || statusFlow.value == WeatherStatus.LOADING) statusFlow.value = WeatherStatus.IDLE
          }
        }
    }

    @SuppressLint("MissingPermission") // lint check name, not text // english-only
    private fun lastKnown(context: Context): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    /** One fix from the network provider, when the phone has none stored and the person is on Android 11 or later. */
    @SuppressLint("MissingPermission") // lint check name, not text // english-only
    private suspend fun current(context: Context): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
            suspendCancellableCoroutine { go ->
                val signal = CancellationSignal()
                go.invokeOnCancellation { signal.cancel() }
                runCatching {
                    manager.getCurrentLocation(LocationManager.NETWORK_PROVIDER, signal, ContextCompat.getMainExecutor(context)) { go.resume(it) }
                }.onFailure { if (go.isActive) go.resume(null) }
            }
        }
    }
}
