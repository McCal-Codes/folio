package com.mccal.folio

import java.util.Locale

/** Locales whose people read imperial units by default (US, Liberia, Myanmar). Everywhere else reads metric. */
internal fun isMetricLocale(locale: Locale): Boolean = locale.country !in setOf("US", "LR", "MM")

/** One number the way the calculator shows it: whole numbers plain, otherwise up to six decimals with no trailing zeros. */
internal fun formatCalcNumber(value: Double): String? = when {
    value.isNaN() || value.isInfinite() -> null
    value == Math.rint(value) && kotlin.math.abs(value) < 1e15 -> value.toLong().toString()
    else -> String.format(Locale.ROOT, "%.6f", value).trimEnd('0').trimEnd('.')
}

private enum class Dim { LENGTH, MASS, VOLUME, SPEED }
private enum class Sys { METRIC, IMPERIAL, NEUTRAL }

/** [factor] converts one of this unit to the dimension's base (meter, kilogram, liter, meter per second). */
private class UnitDef(val symbol: String, val dim: Dim, val factor: Double, val sys: Sys, vararg val names: String)

private val UNITS: List<UnitDef> = listOf(
    UnitDef("mm", Dim.LENGTH, .001, Sys.METRIC, "mm", "millimeter", "millimeters", "millimetre", "millimetres"),
    UnitDef("cm", Dim.LENGTH, .01, Sys.METRIC, "cm", "centimeter", "centimeters", "centimetre", "centimetres", "厘米", "公分"),
    UnitDef("m", Dim.LENGTH, 1.0, Sys.METRIC, "m", "meter", "meters", "metre", "metres", "米", "미터"),
    UnitDef("km", Dim.LENGTH, 1000.0, Sys.METRIC, "km", "kilometer", "kilometers", "kilometre", "kilometres", "公里", "千米", "킬로미터"),
    UnitDef("in", Dim.LENGTH, .0254, Sys.IMPERIAL, "in", "inch", "inches", "英寸", "인치"),
    UnitDef("ft", Dim.LENGTH, .3048, Sys.IMPERIAL, "ft", "foot", "feet", "英尺", "피트"),
    UnitDef("yd", Dim.LENGTH, .9144, Sys.IMPERIAL, "yd", "yard", "yards", "码", "야드"),
    UnitDef("mi", Dim.LENGTH, 1609.344, Sys.IMPERIAL, "mi", "mile", "miles", "英里", "마일"),
    UnitDef("mg", Dim.MASS, 1e-6, Sys.METRIC, "mg", "milligram", "milligrams"),
    UnitDef("g", Dim.MASS, .001, Sys.METRIC, "g", "gram", "grams", "克", "그램"),
    UnitDef("kg", Dim.MASS, 1.0, Sys.METRIC, "kg", "kilo", "kilos", "kilogram", "kilograms", "公斤", "千克", "킬로그램"),
    UnitDef("oz", Dim.MASS, .028349523125, Sys.IMPERIAL, "oz", "ounce", "ounces", "盎司", "온스"),
    UnitDef("lb", Dim.MASS, .45359237, Sys.IMPERIAL, "lb", "lbs", "pound", "pounds", "磅", "파운드"),
    UnitDef("ml", Dim.VOLUME, .001, Sys.METRIC, "ml", "milliliter", "milliliters", "millilitre", "millilitres", "毫升", "밀리리터"),
    UnitDef("l", Dim.VOLUME, 1.0, Sys.METRIC, "l", "liter", "liters", "litre", "litres", "升", "리터"),
    UnitDef("tsp", Dim.VOLUME, .00492892159375, Sys.IMPERIAL, "tsp", "teaspoon", "teaspoons"),
    UnitDef("tbsp", Dim.VOLUME, .01478676478125, Sys.IMPERIAL, "tbsp", "tablespoon", "tablespoons"),
    UnitDef("fl oz", Dim.VOLUME, .0295735295625, Sys.IMPERIAL, "floz", "fl.oz", "fluidounce", "fluidounces"),
    UnitDef("cup", Dim.VOLUME, .2365882365, Sys.IMPERIAL, "cup", "cups", "杯", "컵"),
    UnitDef("pt", Dim.VOLUME, .473176473, Sys.IMPERIAL, "pt", "pint", "pints"),
    UnitDef("qt", Dim.VOLUME, .946352946, Sys.IMPERIAL, "qt", "quart", "quarts"),
    UnitDef("gal", Dim.VOLUME, 3.785411784, Sys.IMPERIAL, "gal", "gallon", "gallons", "加仑", "갤런"),
    UnitDef("m/s", Dim.SPEED, 1.0, Sys.METRIC, "m/s", "mps"),
    UnitDef("km/h", Dim.SPEED, 1000.0 / 3600.0, Sys.METRIC, "km/h", "kph", "kmh", "kmph"),
    UnitDef("mph", Dim.SPEED, 0.44704, Sys.IMPERIAL, "mph", "mi/h"),
    UnitDef("kn", Dim.SPEED, 1852.0 / 3600.0, Sys.NEUTRAL, "kn", "kt", "kts", "knot", "knots", "节", "노트"),
)

/** Names that, written alone, could mean something else ("5 m", "70 f", "5 in"): answered only with a target or a degree sign. */
private val AMBIGUOUS = setOf("m", "f", "c", "k", "in")

private enum class Temp(val symbol: String) { C("°C"), F("°F"), K("K") }

private val TEMPS: Map<String, Temp> = mapOf(
    "c" to Temp.C, "celsius" to Temp.C, "centigrade" to Temp.C, "℃" to Temp.C, "摄氏度" to Temp.C, "섭씨" to Temp.C,
    "f" to Temp.F, "fahrenheit" to Temp.F, "℉" to Temp.F, "华氏度" to Temp.F, "화씨" to Temp.F,
    "k" to Temp.K, "kelvin" to Temp.K,
)

private val BY_NAME: Map<String, UnitDef> = UNITS.flatMap { u -> u.names.map { it to u } }.toMap()
private val IMPERIAL_PICK = mapOf(
    Dim.LENGTH to listOf("mi", "ft", "in"), Dim.MASS to listOf("lb", "oz"),
    Dim.VOLUME to listOf("gal", "cup", "fl oz"), Dim.SPEED to listOf("mph"))
private val METRIC_PICK = mapOf(
    Dim.LENGTH to listOf("km", "m", "cm"), Dim.MASS to listOf("kg", "g"),
    Dim.VOLUME to listOf("l", "ml"), Dim.SPEED to listOf("km/h"))

private val QUERY = Regex("""^(-?(?:\d+\.?\d*|\.\d+))\s*([^\s\d]+)(?:\s+(?:in|to|into|as|->|→|=)\s+([^\s\d]+))?$""", RegexOption.IGNORE_CASE)

/**
 * Answers "5 km in mi", "70f to c", "3 cups to ml" or "10 kg" with the converted value and its unit, or null when the query isn't one.
 * Without a target the value goes to the other system (a unit in neither system goes to [metricDefault]'s). "m", "f", "c", "k" and "in"
 * alone are too ambiguous to answer; they count only with a target or a degree sign. Offline, no permission.
 */
internal fun convertUnits(query: String, metricDefault: Boolean): String? {
    val match = QUERY.matchEntire(query.trim()) ?: return null
    val value = match.groupValues[1].toDoubleOrNull() ?: return null
    val hasTarget = match.groups[3] != null
    val from = clean(match.groupValues[2])
    val to = if (hasTarget) clean(match.groupValues[3]) else null
    val fromDegree = match.groupValues[2].let { it.startsWith("°") || it.startsWith("º") }
    if (!hasTarget && from in AMBIGUOUS && !fromDegree) return null
    return convertTemperature(value, from, to, metricDefault) ?: convertLinear(value, from, to, metricDefault)
}

private fun clean(token: String) = token.trimStart('°', 'º').trimEnd('.').lowercase()

private fun convertTemperature(value: Double, from: String, to: String?, metricDefault: Boolean): String? {
    val source = TEMPS[from] ?: return null
    val target = if (to != null) TEMPS[to] ?: return null
    else when (source) { Temp.C -> Temp.F; Temp.F -> Temp.C; Temp.K -> if (metricDefault) Temp.C else Temp.F }
    val celsius = when (source) { Temp.C -> value; Temp.F -> (value - 32) * 5 / 9; Temp.K -> value - 273.15 }
    val result = when (target) { Temp.C -> celsius; Temp.F -> celsius * 9 / 5 + 32; Temp.K -> celsius + 273.15 }
    return formatConversion(result)?.let { "$it ${target.symbol}" }
}

private fun convertLinear(value: Double, from: String, to: String?, metricDefault: Boolean): String? {
    val source = BY_NAME[from] ?: return null
    val base = value * source.factor
    val target = if (to != null) BY_NAME[to]?.takeIf { it.dim == source.dim } ?: return null else {
        val system = when (source.sys) { Sys.METRIC -> Sys.IMPERIAL; Sys.IMPERIAL -> Sys.METRIC; Sys.NEUTRAL -> if (metricDefault) Sys.METRIC else Sys.IMPERIAL }
        val pick = (if (system == Sys.METRIC) METRIC_PICK else IMPERIAL_PICK).getValue(source.dim).map { symbol -> UNITS.first { it.symbol == symbol } }
        // The largest unit that keeps the number at 1 or more, so 5 km reads 3.11 mi and 50 cm reads 19.69 in.
        pick.firstOrNull { kotlin.math.abs(base / it.factor) >= 1 } ?: pick.last()
    }
    return formatConversion(base / target.factor)?.let { "$it ${target.symbol}" }
}

/** A conversion for reading: two decimals at most, or three significant digits when the result is under 1, trailing zeros dropped. */
private fun formatConversion(value: Double): String? {
    if (value.isNaN() || value.isInfinite()) return null
    val exact = java.math.BigDecimal(value)
    val rounded = if (kotlin.math.abs(value) < 1) exact.round(java.math.MathContext(3)) else exact.setScale(2, java.math.RoundingMode.HALF_UP)
    return if (rounded.signum() == 0) "0" else rounded.stripTrailingZeros().toPlainString()
}
