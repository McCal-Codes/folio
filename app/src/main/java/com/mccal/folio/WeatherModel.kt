package com.mccal.folio

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * The Weather widget's data, apart from the phone so it can be tested plainly: the Open-Meteo request, its answer, the WMO weather
 * codes, the unit and when a saved answer is still good. Where the answer comes from and where it is kept is WeatherRepository.kt.
 */

/** The only host the Weather widget talks to. */
internal const val WEATHER_HOST = "api.open-meteo.com"
/** A saved answer is used for this long, and a failed or empty try is not repeated sooner (unless the person asks to refresh). */
internal const val WEATHER_MAX_AGE_MS = 30 * 60_000L
/** The answer is a few hundred bytes; anything past this is not Open-Meteo's forecast. */
internal const val WEATHER_MAX_BYTES = 64 * 1024

internal enum class WeatherUnit { CELSIUS, FAHRENHEIT }

/** Fahrenheit where the region uses it (the US and its territories, Liberia, Myanmar), Celsius everywhere else. One rule, no setting yet. */
internal fun weatherUnitFor(country: String?): WeatherUnit = when (country?.uppercase(Locale.ROOT)) {
    "US", "PR", "GU", "VI", "AS", "MP", "UM", "LR", "MM" -> WeatherUnit.FAHRENHEIT
    else -> WeatherUnit.CELSIUS
}

/** What the sky is doing, as far as the widget tells it: a name and a static icon (nothing here animates). */
internal enum class WeatherCondition(val label: Int, val icon: ImageVector) {
    CLEAR_DAY(R.string.weather_clear, Icons.Rounded.WbSunny),
    CLEAR_NIGHT(R.string.weather_clear, Icons.Rounded.NightsStay),
    MAINLY_CLEAR(R.string.weather_mainly_clear, Icons.Rounded.WbSunny),
    PARTLY_CLOUDY(R.string.weather_partly_cloudy, Icons.Rounded.WbCloudy),
    OVERCAST(R.string.weather_overcast, Icons.Rounded.Cloud),
    FOG(R.string.weather_fog, Icons.Rounded.Dehaze),
    DRIZZLE(R.string.weather_drizzle, Icons.Rounded.Grain),
    RAIN(R.string.weather_rain, Icons.Rounded.WaterDrop),
    SNOW(R.string.weather_snow, Icons.Rounded.AcUnit),
    SHOWERS(R.string.weather_showers, Icons.Rounded.WaterDrop),
    SNOW_SHOWERS(R.string.weather_snow_showers, Icons.Rounded.AcUnit),
    THUNDERSTORM(R.string.weather_thunderstorm, Icons.Rounded.Thunderstorm),
    UNKNOWN(R.string.weather_unknown, Icons.Rounded.Cloud),
}

/** The WMO weather code Open-Meteo sends, as a condition. A code this list does not know is [WeatherCondition.UNKNOWN], never a crash. */
internal fun weatherCondition(code: Int, isDay: Boolean = true): WeatherCondition = when (code) {
    0 -> if (isDay) WeatherCondition.CLEAR_DAY else WeatherCondition.CLEAR_NIGHT
    1 -> WeatherCondition.MAINLY_CLEAR
    2 -> WeatherCondition.PARTLY_CLOUDY
    3 -> WeatherCondition.OVERCAST
    45, 48 -> WeatherCondition.FOG
    in 51..57 -> WeatherCondition.DRIZZLE
    in 61..67 -> WeatherCondition.RAIN
    in 71..77 -> WeatherCondition.SNOW
    in 80..82 -> WeatherCondition.SHOWERS
    85, 86 -> WeatherCondition.SNOW_SHOWERS
    in 95..99 -> WeatherCondition.THUNDERSTORM
    else -> WeatherCondition.UNKNOWN
}

/** One day of the forecast: [date] is the local calendar day as Open-Meteo writes it (2026-12-07). */
internal data class WeatherDay(val date: String, val code: Int, val high: Int, val low: Int)

/** The forecast the card draws: now, today, and the next three days, in [unit], fetched at [fetchedAt] (epoch ms). */
internal data class WeatherNow(
    val temperature: Int, val code: Int, val isDay: Boolean,
    val today: WeatherDay, val next: List<WeatherDay>,
    val fetchedAt: Long, val unit: WeatherUnit,
)

/** A saved answer with where it was asked: the coordinates are already rounded. */
internal data class WeatherCache(val weather: WeatherNow, val latitude: Double, val longitude: Double)

/** A coordinate to two decimals, about 1 km: done before anything is stored or sent. */
internal fun roundCoordinate(value: Double): Double = (value * 100.0).roundToLong() / 100.0

private fun coordinateText(value: Double) = String.format(Locale.ROOT, "%.2f", roundCoordinate(value))

/** The one request the widget makes. The coordinates are rounded here too, so no caller can send a finer place. */
internal fun weatherUrl(latitude: Double, longitude: Double, unit: WeatherUnit): URL = URL(
    "https://$WEATHER_HOST/v1/forecast?latitude=${coordinateText(latitude)}&longitude=${coordinateText(longitude)}" +
        "&current=temperature_2m,weather_code,is_day&daily=weather_code,temperature_2m_max,temperature_2m_min" +
        "&forecast_days=4&timezone=auto" + if (unit == WeatherUnit.FAHRENHEIT) "&temperature_unit=fahrenheit" else "")

private fun JSONArray.number(index: Int): Double? = if (isNull(index)) null else optDouble(index).takeUnless { it.isNaN() }

/** Reads Open-Meteo's answer. Null for anything that is not a forecast with a current reading and at least today. */
internal fun parseWeather(json: String, fetchedAt: Long, unit: WeatherUnit): WeatherNow? = runCatching {
    val root = JSONObject(json)
    val current = root.getJSONObject("current")
    val daily = root.getJSONObject("daily")
    val dates = daily.getJSONArray("time")
    val codes = daily.getJSONArray("weather_code")
    val highs = daily.getJSONArray("temperature_2m_max")
    val lows = daily.getJSONArray("temperature_2m_min")
    val days = (0 until minOf(dates.length(), codes.length(), highs.length(), lows.length(), 4)).mapNotNull { i ->
        val high = highs.number(i) ?: return@mapNotNull null
        val low = lows.number(i) ?: return@mapNotNull null
        val code = codes.number(i) ?: return@mapNotNull null
        WeatherDay(dates.getString(i), code.toInt(), high.roundToInt(), low.roundToInt())
    }
    if (days.isEmpty()) return@runCatching null
    WeatherNow(
        temperature = current.getDouble("temperature_2m").roundToInt(), code = current.getInt("weather_code"),
        isDay = current.optInt("is_day", 1) != 0, today = days.first(), next = days.drop(1), fetchedAt = fetchedAt, unit = unit)
}.getOrNull()

internal fun WeatherCache.toJson(): String = JSONObject().put("lat", latitude).put("lon", longitude)
    .put("at", weather.fetchedAt).put("unit", weather.unit.name).put("temp", weather.temperature).put("code", weather.code).put("day", weather.isDay)
    .put("days", JSONArray().apply {
        (listOf(weather.today) + weather.next).forEach { put(JSONObject().put("d", it.date).put("c", it.code).put("h", it.high).put("l", it.low)) }
    }).toString()

internal fun weatherCacheFromJson(text: String?): WeatherCache? = runCatching {
    val root = JSONObject(text ?: return@runCatching null)
    val days = root.getJSONArray("days").let { a -> (0 until a.length()).map { a.getJSONObject(it).let { d -> WeatherDay(d.getString("d"), d.getInt("c"), d.getInt("h"), d.getInt("l")) } } }
    if (days.isEmpty()) return@runCatching null
    WeatherCache(WeatherNow(root.getInt("temp"), root.getInt("code"), root.getBoolean("day"), days.first(), days.drop(1),
        root.getLong("at"), WeatherUnit.valueOf(root.getString("unit"))), root.getDouble("lat"), root.getDouble("lon"))
}.getOrNull()

/**
 * Whether the saved answer is still good for a phone at [latitude], [longitude] (any precision: it is rounded here) that wants [unit]:
 * not older than [WEATHER_MAX_AGE_MS] (an age below zero, from a clock that moved back, is not fresh), asked for the same rounded
 * place and in the same unit.
 */
internal fun weatherCacheFresh(cache: WeatherCache?, nowMs: Long, latitude: Double, longitude: Double, unit: WeatherUnit): Boolean {
    if (cache == null || cache.weather.unit != unit) return false
    val age = nowMs - cache.weather.fetchedAt
    return age in 0..WEATHER_MAX_AGE_MS && cache.latitude == roundCoordinate(latitude) && cache.longitude == roundCoordinate(longitude)
}
