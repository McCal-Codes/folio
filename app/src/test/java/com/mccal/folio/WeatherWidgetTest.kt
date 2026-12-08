package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Weather widget's data: Open-Meteo's answer, the weather codes, rounding, the unit, the saved answer and the request. */
class WeatherWidgetTest {
    // A forecast as Open-Meteo writes it (shortened to the fields the widget asks for).
    private val sample = """
        {"latitude":40.71,"longitude":-74.0,"generationtime_ms":0.07,"utc_offset_seconds":-18000,"timezone":"America/New_York",
         "current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°F","weather_code":"wmo code","is_day":""},
         "current":{"time":"2026-12-07T09:15","interval":900,"temperature_2m":41.6,"weather_code":3,"is_day":1},
         "daily_units":{"time":"iso8601","weather_code":"wmo code","temperature_2m_max":"°F","temperature_2m_min":"°F"},
         "daily":{"time":["2026-12-07","2026-12-08","2026-12-09","2026-12-10"],"weather_code":[3,61,71,0],
                  "temperature_2m_max":[45.2,50.0,33.8,38.5],"temperature_2m_min":[36.1,41.4,27.0,29.9]}}
    """.trimIndent()

    private fun now(at: Long = 1_000_000L, unit: WeatherUnit = WeatherUnit.FAHRENHEIT) = parseWeather(sample, at, unit)!!

    @Test fun `a recorded answer reads into now, today and the next three days`() {
        val w = now()
        assertEquals(42, w.temperature)
        assertEquals(3, w.code)
        assertTrue(w.isDay)
        assertEquals(WeatherDay("2026-12-07", 3, 45, 36), w.today)
        assertEquals(listOf(WeatherDay("2026-12-08", 61, 50, 41), WeatherDay("2026-12-09", 71, 34, 27), WeatherDay("2026-12-10", 0, 39, 30)), w.next)
        assertEquals(1_000_000L, w.fetchedAt)
        assertEquals(WeatherUnit.FAHRENHEIT, w.unit)
    }

    @Test fun `an answer that is not a forecast reads as nothing`() {
        assertNull(parseWeather("", 0, WeatherUnit.CELSIUS))
        assertNull(parseWeather("not json", 0, WeatherUnit.CELSIUS))
        assertNull(parseWeather("""{"error":true,"reason":"Latitude must be in range"}""", 0, WeatherUnit.CELSIUS))
        assertNull(parseWeather(sample.replace("\"current\":{", "\"now\":{"), 0, WeatherUnit.CELSIUS))
    }

    @Test fun `a day with a missing value is skipped and night is read from is_day`() {
        val partial = sample.replace("[45.2,50.0,33.8,38.5]", "[45.2,null,33.8,38.5]").replace("\"is_day\":1}", "\"is_day\":0}")
        val w = parseWeather(partial, 0, WeatherUnit.CELSIUS)!!
        assertFalse(w.isDay)
        assertEquals(listOf("2026-12-09", "2026-12-10"), w.next.map { it.date })
    }

    @Test fun `the WMO codes map to conditions and an unknown code is Unknown`() {
        assertEquals(WeatherCondition.CLEAR_DAY, weatherCondition(0, true))
        assertEquals(WeatherCondition.CLEAR_NIGHT, weatherCondition(0, false))
        assertEquals(WeatherCondition.MAINLY_CLEAR, weatherCondition(1))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, weatherCondition(2))
        assertEquals(WeatherCondition.OVERCAST, weatherCondition(3))
        assertEquals(WeatherCondition.FOG, weatherCondition(45))
        assertEquals(WeatherCondition.FOG, weatherCondition(48))
        for (code in 51..57) assertEquals(WeatherCondition.DRIZZLE, weatherCondition(code))
        for (code in 61..67) assertEquals(WeatherCondition.RAIN, weatherCondition(code))
        for (code in 71..77) assertEquals(WeatherCondition.SNOW, weatherCondition(code))
        for (code in 80..82) assertEquals(WeatherCondition.SHOWERS, weatherCondition(code))
        assertEquals(WeatherCondition.SNOW_SHOWERS, weatherCondition(85))
        assertEquals(WeatherCondition.SNOW_SHOWERS, weatherCondition(86))
        for (code in 95..99) assertEquals(WeatherCondition.THUNDERSTORM, weatherCondition(code))
        for (code in listOf(-1, 4, 44, 49, 58, 68, 78, 83, 84, 87, 94, 100, 999)) assertEquals(WeatherCondition.UNKNOWN, weatherCondition(code))
    }

    @Test fun `coordinates round to two decimals before anything is stored or sent`() {
        assertEquals(40.71, roundCoordinate(40.7128), 0.0)
        assertEquals(-74.01, roundCoordinate(-74.0060), 0.0)
        assertEquals(0.0, roundCoordinate(0.004), 0.0)
        assertEquals(51.51, roundCoordinate(51.5074), 0.0)
    }

    @Test fun `the unit follows the region`() {
        for (c in listOf("US", "us", "PR", "GU", "VI", "AS", "MP", "UM", "LR", "MM")) assertEquals(c, WeatherUnit.FAHRENHEIT, weatherUnitFor(c))
        for (c in listOf("GB", "DE", "KR", "CN", "CA", "", null)) assertEquals(c, WeatherUnit.CELSIUS, weatherUnitFor(c))
    }

    @Test fun `a saved answer is fresh for 30 minutes at the same rounded place and unit`() {
        val cache = WeatherCache(now(at = 1_000_000L), 40.71, -74.0)
        val unit = WeatherUnit.FAHRENHEIT
        assertTrue(weatherCacheFresh(cache, 1_000_000L + 60_000L, 40.7128, -74.0049, unit))
        assertTrue(weatherCacheFresh(cache, 1_000_000L + WEATHER_MAX_AGE_MS, 40.71, -74.0, unit))
        assertFalse("stale by time", weatherCacheFresh(cache, 1_000_000L + WEATHER_MAX_AGE_MS + 1, 40.71, -74.0, unit))
        assertFalse("stale by a moved place", weatherCacheFresh(cache, 1_000_000L + 60_000L, 40.73, -74.0, unit))
        assertFalse("another unit", weatherCacheFresh(cache, 1_000_000L + 60_000L, 40.71, -74.0, WeatherUnit.CELSIUS))
        assertFalse("a clock that moved back", weatherCacheFresh(cache, 1_000_000L - 1, 40.71, -74.0, unit))
        assertFalse("nothing saved", weatherCacheFresh(null, 0, 40.71, -74.0, unit))
    }

    @Test fun `a saved answer survives its JSON round trip and garbage reads as nothing`() {
        val cache = WeatherCache(now(), 40.71, -74.0)
        assertEquals(cache, weatherCacheFromJson(cache.toJson()))
        assertNull(weatherCacheFromJson(null))
        assertNull(weatherCacheFromJson("{}"))
        assertNotNull(weatherCacheFromJson(cache.toJson()))
    }

    @Test fun `the request only targets Open-Meteo with rounded coordinates`() {
        val url = weatherUrl(40.712776, -74.005974, WeatherUnit.CELSIUS)
        assertEquals("https", url.protocol)
        assertEquals(WEATHER_HOST, url.host)
        assertEquals("api.open-meteo.com", url.host)
        assertEquals("/v1/forecast", url.path)
        assertTrue(url.query.contains("latitude=40.71&longitude=-74.01&"))
        assertTrue(url.query.contains("forecast_days=4"))
        assertTrue(url.query.contains("timezone=auto"))
        assertFalse(url.query.contains("fahrenheit"))
        assertTrue(weatherUrl(40.712776, -74.005974, WeatherUnit.FAHRENHEIT).query.endsWith("&temperature_unit=fahrenheit"))
        // However fine the input, no digit past the second decimal leaves the phone.
        assertFalse(Regex("""=-?\d+\.\d{3,}""").containsMatchIn(weatherUrl(12.3456789, 98.7654321, WeatherUnit.CELSIUS).query))
    }

    @Test fun `the widget is registered, backed up and gated for Folio Dev until it opens`() {
        assertEquals(-13, WEATHER_WIDGET)
        assertTrue(WEATHER_WIDGET in BACKUP_BUILTIN_WIDGETS)
        assertNotNull(builtinWidgetConstraints(WEATHER_WIDGET))
        assertTrue(FeatureGate.WEATHER_WIDGET.devOnly)
        // Closed: a supporter is kept out, Folio Dev sees it. Open: everyone does, with no code asked.
        assertFalse(FeatureGate.opensFor(open = false, devBuild = false, devOnly = true) { true })
        assertTrue(FeatureGate.opensFor(open = false, devBuild = true, devOnly = true) { false })
        assertTrue(FeatureGate.opensFor(open = true, devBuild = false, devOnly = true) { false })
    }

    @Test fun `the menu offers Refresh and the Open-Meteo credit only for the weather widget`() {
        assertEquals(listOf(WidgetMoreEntry.CUSTOM_SIZE, WidgetMoreEntry.WEATHER_REFRESH, WidgetMoreEntry.WEATHER_CREDIT),
            widgetMoreEntries(1, false, false, false, false, weather = true))
        assertFalse(WidgetMoreEntry.WEATHER_REFRESH in widgetMoreEntries(1, false, false, false, false))
    }
}
