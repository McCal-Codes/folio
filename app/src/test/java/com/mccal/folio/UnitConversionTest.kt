package com.mccal.folio

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitConversionTest {
    private fun c(q: String, metric: Boolean = true) = convertUnits(q, metric)

    @Test fun length() {
        assertEquals("3.11 mi", c("5 km in mi"))
        assertEquals("1000 m", c("1 km to m"))
        assertEquals("5 km", c("5 kilometers to km"))
    }

    @Test fun smallResultsKeepThreeSignificantDigits() {
        assertEquals("0.0311 mi", c("50 m to mi"))
        assertEquals("0 °C", c("32 f to c"))
    }

    @Test fun mass() {
        assertEquals("1 kg", c("1000 g to kg"))
        assertEquals("453.59 g", c("1 lb to g"))
    }

    @Test fun volume() {
        assertEquals("709.76 ml", c("3 cups to ml"))
        assertEquals("3.79 l", c("1 gal to l"))
    }

    @Test fun speed() {
        assertEquals("62.14 mph", c("100 km/h to mph"))
    }

    @Test fun temperature() {
        assertEquals("21.11 °C", c("70f to c"))
        assertEquals("212 °F", c("100 °C to f"))
        assertEquals("-40 °C", c("-40 f to c"))
        assertEquals("273.15 K", c("0 c to k"))
        assertEquals("21.11 °C", c("70°F"))
    }

    @Test fun noTargetGoesToTheOtherSystem() {
        assertEquals("22.05 lb", c("10 kg", metric = true))
        assertEquals("22.05 lb", c("10 kg", metric = false))
        assertEquals("8.05 km", c("5 miles", metric = false))
    }

    @Test fun noTargetForNeutralUnitsFollowsTheLocale() {
        assertEquals("18.52 km/h", c("10 knots", metric = true))
        assertEquals("11.51 mph", c("10 knots", metric = false))
        assertEquals("26.85 °C", c("300 k to c"))
        assertEquals("80.33 °F", c("300 kelvin", metric = false))
        assertEquals("26.85 °C", c("300 kelvin", metric = true))
    }

    @Test fun localeSystems() {
        assertFalse(isMetricLocale(Locale.US))
        assertFalse(isMetricLocale(Locale("en", "LR")))
        assertFalse(isMetricLocale(Locale("my", "MM")))
        assertTrue(isMetricLocale(Locale.UK))
        assertTrue(isMetricLocale(Locale.GERMANY))
    }

    @Test fun ambiguousUnitsNeedATarget() {
        assertNull(c("5 m"))
        assertNull(c("70 f"))
        assertNull(c("70f"))
        assertNull(c("5 in"))
        assertEquals("16.4 ft", c("5 m to ft"))
        assertEquals("21.11 °C", c("70 f to c"))
    }

    @Test fun nonMatchesReturnNull() {
        assertNull(c(""))
        assertNull(c("hello"))
        assertNull(c("5"))
        assertNull(c("5 apples"))
        assertNull(c("5 km to kg"))
        assertNull(c("5 km to"))
        assertNull(c("5 km to widgets"))
        assertNull(c("12*3"))
        assertNull(c("2026-09-12"))
    }

    @Test fun otherLanguageWords() {
        assertEquals("3.11 mi", c("5公里 in mi"))
        assertEquals("11.02 lb", c("5 킬로그램"))
    }
}
