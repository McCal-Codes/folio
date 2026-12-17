package com.mccal.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.togetherWith
import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter

/** How the side-rail status capsule looks. Saved with the launcher state. */
data class StatusStyle(
    val showTime: Boolean = true,
    val showDate: Boolean = true,
    val showBatteryPercent: Boolean = true,
    val glyph: StatusGlyph = StatusGlyph.GAUGE,
    val colorfulBattery: Boolean = true,
    /** A small bolt beside the percentage while charging. Off leaves the green colour and the moving light to say it. */
    val chargingBolt: Boolean = true,
    /** Frost strength shared by the status, dock and island capsules (0 = clear, 1 = solid). */
    val railGlass: Float = .26f,
    /** A bell with a slash while the ringer is on silent or vibrate, like iPhone's status bar. */
    val showSilent: Boolean = true,
    /** The frosted capsule behind the status (the dock keeps its own). */
    val background: Boolean = true,
    /** Space between the status items (time, date, icons) in dp: [STANDARD_SPACING], or [COMPACT_SPACING] packed tight. */
    val spacing: Float = STANDARD_SPACING,
    /** Thicker rings with a clearer track (also on while Android's Bold text is on, see [RingLook]). */
    val strongRings: Boolean = false,
    /** The status circle's size as a multiple of its usual one; 1 is the size before there was a slider. */
    val glyphScale: Float = 1f,
    /** The network type (5G, LTE) under the cellular signal. Off until asked for, and nothing listens for it while off. */
    val showNetworkType: Boolean = false,
) {
    /** At or near Compact, text lines pack tight too, as the old Compact choice did. */
    val tight get() = spacing < (COMPACT_SPACING + STANDARD_SPACING) / 2f
    fun toJson(): org.json.JSONObject = org.json.JSONObject().put("showTime", showTime).put("showDate", showDate)
        .put("showBatteryPercent", showBatteryPercent).put("glyph", glyph.name).put("colorfulBattery", colorfulBattery).put("chargingBolt", chargingBolt)
        .put("railGlass", railGlass.toDouble()).put("showSilent", showSilent)
        .put("background", background).put("spacing", spacing.toDouble()).put("strongRings", strongRings)
        .put("glyphScale", glyphScale.toDouble()).put("showNetworkType", showNetworkType)

    companion object {
        const val STANDARD_SPACING = 4f
        const val COMPACT_SPACING = 0f
        fun fromJson(j: org.json.JSONObject?): StatusStyle = if (j == null) StatusStyle() else StatusStyle(
            showTime = j.optBoolean("showTime", true), showDate = j.optBoolean("showDate", true),
            showBatteryPercent = j.optBoolean("showBatteryPercent", true),
            glyph = runCatching { StatusGlyph.valueOf(j.optString("glyph")) }.getOrDefault(StatusGlyph.GAUGE),
            colorfulBattery = j.optBoolean("colorfulBattery", true),
            chargingBolt = j.optBoolean("chargingBolt", true),
            railGlass = j.optDouble("railGlass", .26).toFloat().coerceIn(0f, 1f),
            showSilent = j.optBoolean("showSilent", true),
            background = j.optBoolean("background", true),
            strongRings = j.optBoolean("strongRings", false),
            glyphScale = j.optDouble("glyphScale", 1.0).toFloat().takeIf { it.isFinite() }?.coerceIn(STATUS_GLYPH_SCALE_MIN, STATUS_GLYPH_SCALE_MAX) ?: 1f,
            showNetworkType = j.optBoolean("showNetworkType", false),
            // Before the slider, spacing was Standard or Compact.
            spacing = if (j.has("spacing")) j.optDouble("spacing", STANDARD_SPACING.toDouble()).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 16f) ?: STANDARD_SPACING
                else if (j.optBoolean("compactSpacing", false)) COMPACT_SPACING else STANDARD_SPACING)
    }
}

enum class StatusGlyph(@androidx.annotation.StringRes val label: Int) {
    RING(R.string.ring),
    /** Apple Watch Activity-style: battery, Wi-Fi and cellular as three nested rings. */
    RINGS(R.string.rings),
    /** The battery ring with the percentage inside, like iPhone's Batteries widget. */
    PERCENT(R.string.ring_with_percentage),
    /** The Duo's stack: the ring with the percentage inside, then the Wi-Fi and cellular marks under it, with SOS when there is no signal. */
    STACK(R.string.status_stack),
    /** One mark: the connection inside a battery arc, with the percentage above the arc's opening. */
    GAUGE(R.string.gauge),
    ICONS(R.string.icons), MINIMAL(R.string.battery_only), NONE(R.string.hidden),
}

/**
 * The Gauge's ring, split in two: gaps at the top for the percentage and at the bottom for the signal's dots.
 * Angles are Compose's: 0 is 3 o'clock and they grow clockwise.
 */
/**
 * How far each half of the Gauge's ring is filled, in degrees, for a battery level from 0 to 1. The left half fills
 * first, from the top down, so half a charge is the left half dark; the right then fills from the bottom up.
 */
internal fun gaugeSweeps(level: Float, side: Float = gaugeRing(2, showsReading = true).side): Pair<Float, Float> {
    val halves = level.coerceIn(0f, 1f) * 2f
    return minOf(halves, 1f) * side to (halves - 1f).coerceIn(0f, 1f) * side
}

/**
 * The Gauge's ring, as angles: the break at the top is opened just wide enough for the reading plus a margin either
 * side, so 100 has the same air around it as 9 does, and closes altogether when the percentage is off. The break at
 * the bottom is fixed, for the dots.
 */
internal fun gaugeRing(digits: Int, showsReading: Boolean): GaugeRing {
    val topGap = if (!showsReading) 0f else {
        val needed = gaugeReadingWidth(digits) + 2f * GAUGE_READING_PAD
        val half = Math.toDegrees(kotlin.math.asin((needed / (2f * GAUGE_RADIUS)).coerceIn(0f, 1f).toDouble())).toFloat()
        (half * 2f).coerceIn(60f, 130f)
    }
    val side = (360f - topGap - GAUGE_BOTTOM_GAP) / 2f
    val leftStart = 90f + GAUGE_BOTTOM_GAP / 2f
    return GaugeRing(topGap, side, leftStart, leftStart + side + topGap)
}

/** Where the Gauge's two arcs begin and how long they are, in degrees (0 is 3 o'clock, growing clockwise). */
internal data class GaugeRing(val topGap: Float, val side: Float, val leftStart: Float, val rightStart: Float)

/**
 * How tall the Gauge's reading is, as a fraction of the glyph's width. A full charge is three digits and takes a
 * smaller size so it still fits across the ring; 1 and 10 keep the larger one, since they have room.
 */
internal fun gaugeReadingSize(digits: Int): Float = if (digits > 2) .245f else .28f

/** Roughly how wide a reading of this many digits comes out, in the same fractions, for keeping it inside the mark. */
internal fun gaugeReadingWidth(digits: Int): Float = digits * gaugeReadingSize(digits) * .62f

/** Everything below is a fraction of the glyph's width: the mark is taller than it is wide, like the one it copies. */
private const val GAUGE_CENTER = .70f
private const val GAUGE_RADIUS = .36f
private const val GAUGE_DOT_GAP = .10f
private const val GAUGE_DOT_RADIUS = .045f
private const val GAUGE_DOT_PITCH = .15f
private const val GAUGE_BOTTOM_GAP = 66f
/** Air either side of the reading inside the break. */
private const val GAUGE_READING_PAD = .055f
/** Where drawWifiFan puts its apex and drawCellBars its middle, and where drawSearchingFan puts its apex. */
private const val GAUGE_FAN_ORIGIN = .56f
private const val GAUGE_SEARCH_ORIGIN = .60f

/** The status gauge never draws smaller than this (or the rail's own width, if narrower); compact windows are short, so a little less. */
internal val STATUS_GLYPH_MIN = 40.dp
internal val STATUS_GLYPH_MIN_COMPACT = 36.dp
internal val STATUS_GLYPH_MAX_COMPACT = 36.dp

/** Shared capsule look for the side rail (status, dock, island). */

@Composable
fun StatusRail(
    status: DeviceStatus,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    iconSize: Dp = 40.dp,
    locationInUse: Boolean = false,
    island: (@Composable () -> Unit)? = null,
    style: StatusStyle = StatusStyle(),
    /** The Focus that's on: its icon sits above the time, as iPhone shows it beside the clock. */
    focus: FocusMode? = null,
    /** A tap on the rail, as on the iPhone Duo's status control: Home passes the one that opens Control Center. Null leaves the rail plain. */
    onOpen: (() -> Unit)? = null,
    openLabel: String? = null,
) {
    // Text sits on the frosted capsule, not straight on the wallpaper, so pick its color from how light the capsule
    // looks: the wallpaper's main color seen through the glass. An explicit Light or Dark "Text on Home" still wins.
    val tone = LocalWallpaperTone.current
    val glassColor = Glass
    val homeInk = LocalHomeInk.current.let { base ->
        if (!base.automatic) base else {
            val wallpaperLum = tone.primary?.let { Color(it).luminance() } ?: if (tone.prefersDarkText) .75f else .25f
            // Without the capsule the text sits right on the wallpaper.
            val capsuleLum = if (!style.background) wallpaperLum
                else wallpaperLum + (glassColor.luminance() - wallpaperLum) * style.railGlass.coerceIn(0f, 1f) * 1.6f
            HomeInk(dark = capsuleLum.coerceIn(0f, 1f) > .5f, automatic = true)
        }
    }
    val ink = homeInk.primary
    // Over light wallpapers (dark text) the frosted capsule is light too, so dim parts and colors need more weight to read.
    val onLight = homeInk.dark
    fun faint(alpha: Float) = if (onLight) (alpha * 1.6f).coerceAtMost(.6f) else alpha
    val look = RingLook.of(style.strongRings, androidx.compose.ui.platform.LocalConfiguration.current.fontWeightAdjustment)
    val charging = if (onLight) BatteryChargingOnLight else BatteryCharging
    val low = if (onLight) BatteryLowOnLight else BatteryLow
    // Ticker, not a loop of its own: one clock for the whole app, stopped while nothing is watching (DYN-14).
    val now = displayNow(rememberMinuteTick().value)
    val format = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm"
    val timeFormatter = remember(format) { DateTimeFormatter.ofPattern(format) }
    // Each language's own order for the date (strings.xml), for the rail and for what TalkBack reads.
    val shortDate = stringResource(R.string.mmm_d)
    val dateFormatter = remember(shortDate) { DateTimeFormatter.ofPattern(shortDate) }
    val longDate = stringResource(R.string.eeee_mmmm_d)
    val longDateFormatter = remember(longDate) { DateTimeFormatter.ofPattern(longDate) }
    val networkLabel = status.network?.takeIf { style.showNetworkType && !status.airplane && style.glyph != StatusGlyph.NONE }?.let { stringResource(it.label) }
    val description = listOfNotNull(
        if (locationInUse) stringResource(R.string.location_in_use) else null,
        focus?.let { stringResource(R.string.text_1_s_is_on, it.name) },
        if (status.silent && style.showSilent) stringResource(R.string.silent_mode) else null,
        "${now.format(longDateFormatter)}, ${now.format(timeFormatter)}",
        status.battery?.let { stringResource(if (status.charging) R.string.battery_1_d_percent_charging else R.string.battery_1_d_percent, it) }
            ?: stringResource(R.string.battery_unavailable),
        if (!status.wifiConnected) stringResource(R.string.wi_fi_disconnected)
        else status.wifiLevel?.let { stringResource(R.string.wi_fi_connected_signal_1_d_of_4, it) } ?: stringResource(R.string.wi_fi_connected),
        if (status.airplane) stringResource(R.string.airplane_mode)
        else status.cellularLevel?.let { stringResource(R.string.cellular_signal_1_d_of_4, it) } ?: stringResource(R.string.cellular_signal_unavailable),
        networkLabel?.let { stringResource(R.string.network_type_named, it) },
    ).joinToString(". ")
    val fontScale = LocalDensity.current.fontScale
    val wifiVisual = wifiSignalVisual(status.wifiConnected, status.wifiLevel)
    val cellularVisual = cellularSignalVisual(status.cellularLevel, status.airplane)
    val activeDots = (cellularVisual as? CellularSignalVisual.Available)?.activeDots ?: 0
    val batteryColor = when {
        !style.colorfulBattery -> ink
        status.charging -> charging
        (status.battery ?: 100) <= 20 -> low
        else -> ink
    }
    val capsule = RoundedCornerShape(FolioRadius.RAIL.dp)
    // The press shows on the visible capsule, not as the default ripple over the whole rail: the rail also holds the empty location slot above the capsule,
    // and the ripple lit that as a faint second pill behind it.
    val press = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val pressShade by animateFloatAsState(if (pressed && onOpen != null) .14f else 0f, FolioMotion.fade(LocalReduceMotion.current, 120), label = "rail press") // english-only
    val still = LocalReduceMotion.current
    val chargingSurge = remember { Animatable(0f) }
    LaunchedEffect(status.charging) {
        if (status.charging && !still) {
            chargingSurge.snapTo(0f)
            chargingSurge.animateTo(1f, tween(400, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            chargingSurge.animateTo(0f, tween(600, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        }
    }
    val surgeVal = chargingSurge.value
    // Reaching a full charge on the cable: one swell round the ring, and a check where the number is for a moment.
    val fullSwell = remember { Animatable(0f) }
    var fullCheck by remember { mutableStateOf(false) }
    val isFull = status.charging && (status.battery ?: 0) >= 100
    // Android 15+ files a layer with no motion hint as "normal", which many phones run at 60 Hz. The ring's one-off moves (the glide, the digit
    // roll, the swell, the check) ask for the display's top rate for the second or so they take, then hand the choice back. The slow loops
    // (the comet, the breathing) don't: at five and three seconds a turn they look the same at 60 Hz and cost far less.
    var burst by remember { mutableStateOf(false) }
    LaunchedEffect(status.battery, status.charging, fullCheck) {
        if (!still) {
            burst = true
            delay(1_400)
            burst = false
        }
    }
    RequestFastFrames(burst)
    // The charge as the styles draw it: it glides to a new reading instead of jumping, the same spring in every style.
    val glidingLevel by animateFloatAsState((status.battery ?: 0).coerceIn(0, 100) / 100f,
        if (still) snap() else FolioMotion.spring<Float>(FolioMotion.Glide), label = "battery glide") // english-only
    LaunchedEffect(isFull) {
        if (isFull) {
            fullCheck = true
            if (!still) {
                fullSwell.animateTo(1f, tween(500, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                fullSwell.animateTo(0f, tween(900, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
            }
            delay(2_200)
            fullCheck = false
        } else fullCheck = false
    }
    BoxWithConstraints(modifier.testTag("status-rail")
        .then(if (onOpen != null) Modifier.clip(capsule).clickable(interactionSource = press, indication = null, onClickLabel = openLabel, role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen) else Modifier)
        .semantics(mergeDescendants = true) { contentDescription = description }) {
        val availableWidth = (maxWidth - 16.dp).coerceAtLeast(28.dp)
        // The gauge is a glanceable readout (battery number, signal rings, dots inside it), so it follows the rail's width and keeps a floor
        // of its own instead of shrinking with a small Home icon: a flip's cover had a 26 dp gauge with a reading too small to read.
        val visualSize = statusGlyphSize(minOf(maxOf(iconSize * .9f, if (compact) STATUS_GLYPH_MIN_COMPACT else STATUS_GLYPH_MIN), if (compact) STATUS_GLYPH_MAX_COMPACT else 44.dp),
            style.glyphScale, availableWidth)
        val timeSize = minOf(17f, availableWidth.value / (2.5f * fontScale)).sp
        val detailSize = minOf(11f, availableWidth.value / (3.3f * fontScale)).sp
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Compact windows omit the reserve so status stays clear of the fixed dock.
            if (!compact) Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
                // Callers currently leave this false; the slot waits for a truthful activity signal.
                if (locationInUse) Icon(Icons.Rounded.LocationOn, null, tint = ink,
                    modifier = Modifier.size(18.dp))
            }
            val hasContent = style.showTime || (!compact && style.showDate) || style.glyph != StatusGlyph.NONE ||
                (!compact && style.showBatteryPercent)
            // Same frosted capsule as the dock so status and dock read as one side rail.
            val tight = style.tight
            if (hasContent) Column(Modifier.fillMaxWidth()
                .then(if (style.background) Modifier.background(liquidGlassFill(LiquidSurface.DOCK) ?: Glass.copy(alpha = style.railGlass), capsule)
                    .liquidGlassRim(LiquidSurface.DOCK, FolioRadius.RAIL * androidx.compose.ui.platform.LocalDensity.current.density)
                    .border(1.dp, LocalGlassLook.current.outlineColor, capsule) else Modifier)
                .then(if (pressShade > 0f) Modifier.background(ink.copy(alpha = pressShade), capsule) else Modifier)
                // Standard (4) and Compact (0) keep their old padding; the slider moves between and past them.
                .padding(vertical = if (compact) FolioSpace.SMALL.dp else (8f + style.spacing).coerceAtMost(12f).dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(style.spacing.dp)) {
                focus?.let { Icon(it.icon(), stringResource(R.string.focus_on_named, it.name), tint = androidx.compose.ui.graphics.Color(it.color).let { c ->
                    if (LocalHomeInk.current.dark) c else androidx.compose.ui.graphics.lerp(c, androidx.compose.ui.graphics.Color.White, .35f) },
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp).testTag("status-focus")) }
                if (status.silent && style.showSilent) Icon(Icons.Rounded.NotificationsOff, null,
                    tint = if (style.colorfulBattery) (if (onLight) SilentOnLight else Silent) else ink,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp).testTag("status-silent"))
                if (style.showTime) Text(now.format(timeFormatter), color = ink, fontSize = timeSize, fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    lineHeight = if (tight) timeSize * 1.05f else androidx.compose.ui.unit.TextUnit.Unspecified,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                if (!compact && style.showDate) Text(now.format(dateFormatter), color = ink.copy(alpha = if (onLight) .85f else .7f), fontSize = detailSize,
                    lineHeight = if (tight) detailSize * 1.1f else androidx.compose.ui.unit.TextUnit.Unspecified,
                    fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                when (style.glyph) {
                    StatusGlyph.RINGS -> Box(Modifier.padding(top = FolioSpace.HAIR.dp).size(visualSize), contentAlignment = Alignment.Center) {
                        val colorful = style.colorfulBattery
                        val batteryRing = if (!colorful) ink else if (status.charging || (status.battery ?: 100) > 20) (if (onLight) RingGreenOnLight else RingGreen) else low
                        val wifiRing = if (colorful) (if (onLight) RingBlueOnLight else RingBlue) else ink
                        val cellRing = if (colorful) (if (onLight) RingOrangeOnLight else RingOrange) else ink
                        val wifiFraction = if (status.wifiConnected) ((status.wifiLevel ?: 4) / 4f).coerceIn(.08f, 1f) else 0f
                        Canvas(Modifier.fillMaxSize()) {
                            val w = size.width
                            val stroke = w * .075f * look.strokeScale
                            listOf(
                                .44f to (batteryRing to (if (status.battery != null) glidingLevel else 0f)),
                                .30f to (wifiRing to wifiFraction),
                                .16f to (cellRing to activeDots / 5f),
                            ).forEach { (r, ring) ->
                                val (color, fraction) = ring
                                val radius = w * r
                                val topLeft = Offset(w / 2 - radius, w / 2 - radius)
                                drawCircle(color.copy(alpha = faint(look.trackAlpha)), radius, Offset(w / 2, w / 2), style = Stroke(stroke))
                                if (fraction > 0f) drawArc(color, -90f, 360f * fraction, false, topLeft, Size(radius * 2, radius * 2),
                                    style = Stroke(stroke, cap = StrokeCap.Round))
                            }
                        }
                        if (status.airplane) Icon(Icons.Rounded.AirplanemodeActive, stringResource(R.string.airplane_mode_2), tint = ink, modifier = Modifier.size(visualSize * .2f))
                    }
                    StatusGlyph.PERCENT, StatusGlyph.STACK -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                    Box(Modifier.padding(top = FolioSpace.HAIR.dp).size(visualSize), contentAlignment = Alignment.Center) {
                        // The ring glides to a new level and colour instead of jumping, and plugging in sends one soft swell around it
                        // (the same one the Gauge has). Both stand still when motion is reduced.
                        val ringLevel by animateFloatAsState((status.battery ?: 0).coerceIn(0, 100) / 100f,
                            if (still) snap() else FolioMotion.spring<Float>(FolioMotion.Glide), label = "ring level") // english-only
                        val ringColor by animateColorAsState(batteryColor, if (still) snap() else tween(FolioMotion.GAUGE_MS), label = "ring color") // english-only
                        val motion = rememberRingMotion(status.charging, status.battery, still)
                        Canvas(Modifier.fillMaxSize()) {
                            val swell = maxOf(surgeVal, fullSwell.value)
                            val breath = motion.breath?.value ?: 1f
                            val drift = motion.drift?.value ?: -1f
                            val w = size.width
                            val radius = w * .44f
                            val topLeft = Offset(w / 2 - radius, w / 2 - radius)
                            val ringStroke = w * .07f * look.strokeScale
                            drawCircle(ink.copy(alpha = faint(look.trackAlpha)), radius, Offset(w / 2, w / 2), style = Stroke(ringStroke))
                            if (status.battery != null) {
                                if (swell > 0f) drawArc(ringColor.copy(alpha = .35f * swell), -90f, 360f * ringLevel, false, topLeft,
                                    Size(radius * 2, radius * 2), style = Stroke(width = ringStroke * (1f + .45f * swell), cap = StrokeCap.Round))
                                drawArc(ringColor.copy(alpha = breath), -90f, 360f * ringLevel, false, topLeft,
                                    Size(radius * 2, radius * 2), style = Stroke(width = ringStroke, cap = StrokeCap.Round))
                                val filled = 360f * ringLevel
                                if (drift >= 0f && filled > 40f) {
                                    // A comet: a bright head and a tail of fainter pieces behind it, fading in and out at the ends of the arc.
                                    val head = -90f + filled * drift
                                    val fade = kotlin.math.sin(Math.PI * drift).toFloat()
                                    for (k in 0 until 6) {
                                        val start = head - (k + 1) * 6f
                                        if (start < -90f) break
                                        drawArc(Color.White.copy(alpha = .85f * fade * (1f - k / 6f)), start, 6.6f, false, topLeft,
                                            Size(radius * 2, radius * 2), style = Stroke(width = ringStroke * .8f, cap = StrokeCap.Butt))
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            if (status.charging && style.chargingBolt && !fullCheck) {
                                Icon(Icons.Rounded.Bolt, null, tint = if (style.colorfulBattery) charging else ink, modifier = Modifier.size((visualSize.value * .26f / fontScale).dp))
                            }
                            androidx.compose.animation.AnimatedContent(fullCheck, label = "ring check", // english-only
                                transitionSpec = {
                                    if (still) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                                    else (androidx.compose.animation.fadeIn(tween(260, delayMillis = 100)) + androidx.compose.animation.scaleIn(tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing), initialScale = .6f)) togetherWith
                                        androidx.compose.animation.fadeOut(tween(160))
                                }) { showCheck ->
                                if (showCheck) Icon(Icons.Rounded.Check, null, tint = if (style.colorfulBattery) charging else ink, modifier = Modifier.size((visualSize.value * .42f / fontScale).dp))
                                else RollingNumber(status.battery, if (status.charging && style.colorfulBattery) charging else ink,
                                    (visualSize.value * (if (status.charging) .28f else .34f) / fontScale).sp, still)
                            }
                        }
                    }
                    if (style.glyph == StatusGlyph.STACK) {
                        // The connection marks: Wi-Fi when joined (an airplane in Airplane Mode), then the cellular bars, or SOS with no signal at all.
                        if (wifiVisual is WifiSignalVisual.Connected) Canvas(Modifier.size(width = 22.dp, height = 16.dp)) { drawWifiFan(size.width, wifiVisual, centered = true, ink = ink, onLight = onLight) }
                        else if (status.airplane) Icon(Icons.Rounded.AirplanemodeActive, stringResource(R.string.airplane_mode_2), tint = ink, modifier = Modifier.size(16.dp))
                        if (!status.airplane && status.cellularLevel == 0) Text(stringResource(R.string.status_sos), color = ink, fontSize = detailSize, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        else if (cellularVisual is CellularSignalVisual.Available) Canvas(Modifier.size(width = 22.dp, height = 14.dp)) {
                            val bar = size.width / 7
                            for (i in 0 until 5) {
                                val h = size.height * (.3f + .7f * i / 4)
                                drawRoundRect(ink.copy(alpha = if (i < activeDots) 1f else faint(.28f)),
                                    Offset(i * bar * 1.5f, size.height - h), Size(bar, h),
                                    androidx.compose.ui.geometry.CornerRadius(bar / 2))
                            }
                        }
                    }
                    }
                    StatusGlyph.RING, StatusGlyph.MINIMAL -> Box(Modifier.padding(top = FolioSpace.HAIR.dp).size(visualSize), contentAlignment = Alignment.Center) {
                        // Inside the battery ring, like iPhone's status bar: Wi-Fi when joined; otherwise cellular bars,
                        // an airplane in Airplane Mode, or a slowly sweeping fan while there's no connection at all.
                        val offline = !status.wifiConnected && cellularVisual !is CellularSignalVisual.Available && !status.airplane
                        // With Reduce Motion, a still fan with a slash instead.
                        val sweep = rememberSearchSweep(offline && style.glyph == StatusGlyph.RING && !LocalReduceMotion.current && !LocalHomeHidden.current.value)
                        Canvas(Modifier.fillMaxSize()) {
                            val w = size.width
                            val center = Offset(w / 2, w / 2)
                            // Battery: one thin full ring, filled clockwise from the top.
                            val radius = w * .44f
                            drawCircle(ink.copy(alpha = faint(look.trackAlpha)), radius, center, style = Stroke(w * .06f * look.strokeScale))
                            status.battery?.let { level ->
                                drawArc(batteryColor, -90f, 360f * glidingLevel, false, Offset(center.x - radius, center.y - radius),
                                    Size(radius * 2, radius * 2), style = Stroke(width = w * .06f * look.strokeScale, cap = StrokeCap.Round))
                            }
                            if (style.glyph == StatusGlyph.RING) when {
                                wifiVisual is WifiSignalVisual.Connected -> {
                                    drawWifiFan(w, wifiVisual, ink = ink, onLight = onLight)
                                    // Cellular: a short row of dots under the fan.
                                    for (i in 0..4) drawCircle(ink.copy(alpha = if (i < activeDots) 1f else faint(.28f)), w * .026f,
                                        Offset(center.x + (i - 2) * w * .085f, w * .74f))
                                }
                                cellularVisual is CellularSignalVisual.Available -> drawCellBars(w, activeDots, ink, onLight)
                                status.airplane -> Unit // the airplane icon draws on top
                                else -> drawSearchingFan(w, sweep?.value ?: -1f, ink, onLight)
                            } else status.battery?.let { level ->
                                // Minimal: nothing inside the ring but a small charge dot when charging.
                                if (status.charging) drawCircle(batteryColor, w * .06f, center)
                            }
                        }
                        if (style.glyph == StatusGlyph.RING && status.airplane && !status.wifiConnected)
                            Icon(Icons.Rounded.AirplanemodeActive, null, tint = ink, modifier = Modifier.size(visualSize * .42f))
                    }
                    StatusGlyph.GAUGE -> {
                        // With the percentage on, the ring breaks at the top to hold it; with it off, the ring closes
                        // over the top and the mark is shorter. The break at the bottom is always there for the dots.
                        val showsReading = style.showBatteryPercent
                        // Dots only when there is cellular strength to show, and the reading only when it's on: the
                        // mark reserves room for what it draws and nothing else, at any rail size.
                        val showsDots = !status.airplane && cellularVisual is CellularSignalVisual.Available
                        val headroom = if (showsReading) GAUGE_CENTER - GAUGE_RADIUS else .06f
                        val ringCenter = headroom + GAUGE_RADIUS
                        val reading = status.battery?.toString() ?: "\u2014"
                        val readingSize = gaugeReadingSize(reading.length)
                        val ring = gaugeRing(reading.length, showsReading)
                        val dotsY = ringCenter + GAUGE_RADIUS + GAUGE_DOT_GAP
                        val markHeight = if (showsDots) dotsY + GAUGE_DOT_RADIUS + .04f else ringCenter + GAUGE_RADIUS + .06f
                        Box(Modifier.padding(top = FolioSpace.HAIR.dp).width(visualSize).height(visualSize * markHeight),
                        contentAlignment = Alignment.TopCenter) {
                        // The mark McCal asked for: a ring broken at top and bottom, the reading overlapping the top
                        // break, the connection filling the ring, and the cellular dots in a row underneath it.
                        val rawLevel = ((status.battery ?: 0).coerceIn(0, 100)) / 100f
                        val effectiveTarget = if (surgeVal > 0f) maxOf(rawLevel, rawLevel + (1f - rawLevel) * .45f * surgeVal) else rawLevel
                        val level by animateFloatAsState(effectiveTarget,
                            if (still) snap() else FolioMotion.spring<Float>(FolioMotion.Glide),
                            label = "gauge level") // english-only
                        val motion = rememberRingMotion(status.charging, status.battery, still)
                        val arcColor by animateColorAsState(batteryColor,
                            if (still) snap() else tween(FolioMotion.GAUGE_MS), label = "gauge color") // english-only
                        val searching = !status.wifiConnected && cellularVisual !is CellularSignalVisual.Available && !status.airplane
                        val sweep = rememberSearchSweep(searching && !still && !LocalHomeHidden.current.value)
                        Canvas(Modifier.fillMaxSize()) {
                            val w = size.width
                            val center = Offset(w / 2, w * ringCenter)
                            val radius = w * GAUGE_RADIUS
                            val corner = Offset(center.x - radius, center.y - radius)
                            val box = Size(radius * 2, radius * 2)
                            val stroke = Stroke(width = w * .115f * (if (look === RingLook.STRONG) RingLook.GAUGE_SCALE else 1f), cap = StrokeCap.Round)
                            val track = ink.copy(alpha = faint(look.trackAlpha))
                            if (ring.topGap > 0f) {
                                drawArc(track, ring.leftStart, ring.side, false, corner, box, style = stroke)
                                drawArc(track, ring.rightStart, ring.side, false, corner, box, style = stroke)
                            } else drawArc(track, ring.leftStart, ring.side * 2f, false, corner, box, style = stroke)
                            if (status.battery != null) {
                                val (left, right) = gaugeSweeps(level, ring.side)
                                val swell = maxOf(surgeVal, fullSwell.value)
                                val breath = motion.breath?.value ?: 1f
                                val drift = motion.drift?.value ?: -1f
                                if (swell > 0f) {
                                    val glowStroke = Stroke(width = stroke.width * (1f + .45f * swell), cap = StrokeCap.Round)
                                    val glowColor = arcColor.copy(alpha = .35f * swell)
                                    if (left > 0f) drawArc(glowColor, ring.leftStart + ring.side, -left, false, corner, box, style = glowStroke)
                                    if (right > 0f) drawArc(glowColor, ring.rightStart + ring.side, -right, false, corner, box, style = glowStroke)
                                }
                                // Both halves fill towards the top: the left from the top down, the right from the
                                // bottom up, so the ring closes as the battery fills.
                                if (left > 0f) drawArc(arcColor.copy(alpha = breath), ring.leftStart + ring.side, -left, false, corner, box, style = stroke)
                                if (right > 0f) drawArc(arcColor.copy(alpha = breath), ring.rightStart + ring.side, -right, false, corner, box, style = stroke)
                                if (drift >= 0f) {
                                    // The comet runs down each half in step: a bright head with a fading tail, fading in and out at the ends.
                                    val fade = kotlin.math.sin(Math.PI * drift).toFloat()
                                    val cometStroke = Stroke(width = stroke.width * .8f, cap = StrokeCap.Butt)
                                    for ((begin, filled) in listOf(ring.leftStart + ring.side to left, ring.rightStart + ring.side to right)) {
                                        if (filled < 12f) continue
                                        val travelled = filled * drift
                                        for (k in 0 until 5) {
                                            val back = (k + 1) * 5f
                                            if (back > travelled) break
                                            drawArc(Color.White.copy(alpha = .85f * fade * (1f - k / 5f)), begin - travelled + back, -5.6f, false, corner, box, style = cometStroke)
                                        }
                                    }
                                }
                            }
                            // Each of these draws around its own origin: the Wi-Fi fan's apex and the cell bars' middle
                            // both sit at 56% of the width, the searching fan's apex at 60%. Shifting them all by the
                            // same amount left the searching fan low, so each is moved by its own to sit in the ring.
                            fun centred(origin: Float, draw: DrawScope.() -> Unit) =
                                translate(0f, (ringCenter + .07f - origin) * w) { scale(.80f, center) { draw() } }
                            when {
                                wifiVisual is WifiSignalVisual.Connected -> centred(GAUGE_FAN_ORIGIN) { drawWifiFan(w, wifiVisual, ink = ink, onLight = onLight) }
                                cellularVisual is CellularSignalVisual.Available -> centred(GAUGE_FAN_ORIGIN) { drawCellBars(w, activeDots, ink, onLight) }
                                searching -> centred(GAUGE_SEARCH_ORIGIN) { drawSearchingFan(w, sweep?.value ?: -1f, ink, onLight) }
                                else -> Unit
                            }
                            // Cellular strength as a row of dots under the ring, where the lower break opens.
                            if (showsDots) for (i in 0..4) drawCircle(
                                ink.copy(alpha = if (i < activeDots) 1f else faint(.28f)), w * GAUGE_DOT_RADIUS,
                                Offset(center.x + (i - 2) * w * GAUGE_DOT_PITCH, w * dotsY))
                        }
                        if (showsReading) Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(top = visualSize *
                                ((ringCenter - GAUGE_RADIUS) - readingSize * .97f).coerceAtLeast(0f))
                        ) {
                            // The number stays exactly on the ring's centre line; the bolt hangs off its left side instead of sharing the row,
                            // so nothing grows and nothing shifts when it comes and goes.
                            if (status.charging && style.chargingBolt && !fullCheck) {
                                val bolt = (visualSize.value * readingSize * .85f / fontScale).dp
                                Icon(Icons.Rounded.Bolt, null, tint = if (style.colorfulBattery) charging else ink,
                                    modifier = Modifier.align(Alignment.CenterStart).offset(x = -bolt).size(bolt))
                            }
                            androidx.compose.animation.AnimatedContent(fullCheck, label = "gauge check", // english-only
                                transitionSpec = {
                                    if (still) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                                    else (androidx.compose.animation.fadeIn(tween(260, delayMillis = 100)) + androidx.compose.animation.scaleIn(tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing), initialScale = .6f)) togetherWith
                                        androidx.compose.animation.fadeOut(tween(160))
                                }) { showCheck ->
                                if (showCheck) Icon(Icons.Rounded.Check, null, tint = if (style.colorfulBattery) charging else ink, modifier = Modifier.size((visualSize.value * readingSize * 1.1f / fontScale).dp))
                                else RollingNumber(status.battery, if (status.charging && style.colorfulBattery) charging else ink,
                                    (visualSize.value * readingSize / fontScale).sp, still, FontWeight.Bold)
                            }
                        }
                        if (status.airplane && !status.wifiConnected)
                            Icon(Icons.Rounded.AirplanemodeActive, null, tint = ink,
                                modifier = Modifier.padding(top = visualSize * (ringCenter - .15f)).size(visualSize * .3f))
                        }
                    }
                    StatusGlyph.ICONS -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp),
                        modifier = Modifier.padding(top = FolioSpace.HAIR.dp)) {
                        // Wi-Fi when joined (in Home's text color, so it reads on light wallpapers), an airplane in Airplane Mode;
                        // otherwise nothing, and the cellular bars below say how you're connected.
                        if (wifiVisual is WifiSignalVisual.Connected) Canvas(Modifier.size(width = 22.dp, height = 16.dp)) { drawWifiFan(size.width, wifiVisual, centered = true, ink = ink, onLight = onLight) }
                        else if (status.airplane) Icon(Icons.Rounded.AirplanemodeActive, stringResource(R.string.airplane_mode_2), tint = ink, modifier = Modifier.size(16.dp))
                        Canvas(Modifier.size(width = 22.dp, height = 14.dp)) {
                            val bar = size.width / 7
                            for (i in 0 until 5) {
                                val h = size.height * (.3f + .7f * i / 4)
                                drawRoundRect(ink.copy(alpha = if (i < activeDots) 1f else faint(.28f)),
                                    Offset(i * bar * 1.5f, size.height - h), Size(bar, h),
                                    androidx.compose.ui.geometry.CornerRadius(bar / 2))
                            }
                        }
                        Canvas(Modifier.size(width = 26.dp, height = 12.dp)) {
                            val body = Size(size.width * .86f, size.height)
                            drawRoundRect(ink.copy(alpha = if (onLight) .75f else .55f), Offset.Zero, body, androidx.compose.ui.geometry.CornerRadius(size.height * .3f),
                                style = Stroke(size.height * .1f))
                            drawRoundRect(ink.copy(alpha = if (onLight) .75f else .55f), Offset(body.width + size.width * .03f, size.height * .3f),
                                Size(size.width * .08f, size.height * .4f), androidx.compose.ui.geometry.CornerRadius(size.height * .1f))
                            status.battery?.let { level ->
                                val inset = size.height * .18f
                                if (surgeVal > 0f) {
                                    drawRoundRect(batteryColor.copy(alpha = .35f * surgeVal), Offset(inset - 1.5f, inset - 1.5f),
                                        Size((body.width - inset * 2) * maxOf(glidingLevel, surgeVal) + 3f, size.height - inset * 2 + 3f),
                                        androidx.compose.ui.geometry.CornerRadius(size.height * .15f))
                                }
                                drawRoundRect(batteryColor, Offset(inset, inset), Size((body.width - inset * 2) * glidingLevel, size.height - inset * 2),
                                    androidx.compose.ui.geometry.CornerRadius(size.height * .15f))
                            }
                        }
                    }
                    StatusGlyph.NONE -> Unit
                }
                if (networkLabel != null) Text(networkLabel, color = ink.copy(alpha = if (onLight) .85f else .7f), fontSize = detailSize, fontWeight = FontWeight.Medium,
                    maxLines = 1, softWrap = false, modifier = Modifier.testTag("status-network"))
                // The percentage is already inside the ring in that style.
                // Glyphs that carry the number themselves don't need it repeated underneath.
                if (!compact && style.showBatteryPercent && style.glyph != StatusGlyph.PERCENT && style.glyph != StatusGlyph.STACK && style.glyph != StatusGlyph.GAUGE) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (status.charging && style.chargingBolt) {
                            Icon(Icons.Rounded.Bolt, null, tint = if (style.colorfulBattery) charging else ink, modifier = Modifier.size(10.dp))
                        }
                        val captionColor = if (status.charging && style.colorfulBattery) charging else ink
                        if (!status.airplane && status.battery != null) {
                            RollingNumber(status.battery, captionColor, detailSize, still, FontWeight.Medium)
                            Text("%", color = captionColor, fontSize = detailSize, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                        } else Text(if (status.airplane) stringResource(R.string.status_airplane) else "—",
                            color = captionColor,
                            fontSize = detailSize, fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                    }
                }
            }
            if (island != null) { Spacer(Modifier.height(8.dp)); island() }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWifiFan(w: Float, wifiVisual: WifiSignalVisual, centered: Boolean = false, ink: Color = Color.White, onLight: Boolean = false) {
    val cx = size.width / 2
    val fanY = if (centered) size.height * .95f else w * .56f
    val scale = if (centered) size.height / (w * .325f + w * .04f) * .9f else 1f
    if (wifiVisual is WifiSignalVisual.Connected) {
        for (i in 1..3) {
            val r = w * (.07f + i * .075f) * scale
            drawArc(ink.copy(alpha = signalAlpha(wifiVisual.elements[i], onLight)), 225f, 90f, false,
                Offset(cx - r, fanY - r), Size(r * 2, r * 2), style = Stroke(w * .05f * scale, cap = StrokeCap.Round))
        }
        drawCircle(ink.copy(alpha = signalAlpha(wifiVisual.elements[0], onLight)), w * .04f * scale, Offset(cx, fanY))
    } else {
        drawLine(ink.copy(alpha = .7f), Offset(cx - w * .1f, fanY - w * .2f), Offset(cx + w * .1f, fanY), w * .05f, StrokeCap.Round)
    }
}

private val BatteryCharging = Color(0xFF6EE39A)
/** Activity-ring colors (iOS system green, cyan-blue and orange), with darker versions for light capsules. */
private val RingGreen = FolioColors.Green
private val RingGreenOnLight = Color(0xFF248A3D)
private val RingBlue = FolioColors.Cyan
private val RingBlueOnLight = Color(0xFF0071A4)
private val RingOrange = FolioColors.Orange
private val RingOrangeOnLight = Color(0xFFC93400)
/** iOS shows Silent mode's bell in red. */
private val Silent = FolioColors.Red
private val SilentOnLight = Color(0xFFD70015)
private val BatteryLow = Color(0xFFFFB35C)
/** iOS's darker system green and orange, which keep their contrast on light backgrounds. */
private val BatteryChargingOnLight = Color(0xFF248A3D)
private val BatteryLowOnLight = Color(0xFFC93400)

/** Four rising cellular bars centered in the ring, lit up to [activeDots] of 5. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCellBars(w: Float, activeDots: Int, ink: Color, onLight: Boolean = false) {
    val bar = w * .075f
    val gap = w * .045f
    val left = w / 2 - (4 * bar + 3 * gap) / 2
    val bottom = w * .66f
    for (i in 0 until 4) {
        val h = w * (.12f + i * .07f)
        drawRoundRect(ink.copy(alpha = if (i < (activeDots * 4 + 4) / 5) 1f else if (onLight) .45f else .28f), Offset(left + i * (bar + gap), bottom - h), Size(bar, h),
            androidx.compose.ui.geometry.CornerRadius(bar / 2))
    }
}

/** No connection: a dim Wi-Fi fan whose arcs light one after another, like it's looking; with a slash when still ([phase] < 0). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSearchingFan(w: Float, phase: Float, ink: Color, onLight: Boolean = false) {
    val cx = size.width / 2
    val fanY = w * .6f
    for (i in 1..3) {
        val r = w * (.07f + i * .075f)
        val lit = if (phase < 0f) 0f else (1f - kotlin.math.abs(phase * 4f - i)).coerceIn(0f, 1f)
        drawArc(ink.copy(alpha = (if (onLight) .36f else .22f) + .5f * lit), 225f, 90f, false, Offset(cx - r, fanY - r), Size(r * 2, r * 2),
            style = Stroke(w * .05f, cap = StrokeCap.Round))
    }
    drawCircle(ink.copy(alpha = .3f), w * .04f, Offset(cx, fanY))
    if (phase < 0f) drawLine(ink.copy(alpha = .7f), Offset(cx - w * .16f, fanY - w * .26f), Offset(cx + w * .16f, fanY + w * .02f), w * .045f, StrokeCap.Round)
}

private fun signalAlpha(emphasis: SignalElementEmphasis, onLight: Boolean = false): Float = when (emphasis) {
    SignalElementEmphasis.DIM -> if (onLight) .45f else .3f
    SignalElementEmphasis.NEUTRAL -> if (onLight) .75f else .62f
    SignalElementEmphasis.LIT -> 1f
}

/**
 * The ring's number, with each digit rolling on its own: only the digits that changed move, upward when the charge rises and
 * downward when it falls, clipped to the number's own box. Stands still when motion is reduced.
 */
@Composable
private fun RollingNumber(value: Int?, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, still: Boolean, weight: FontWeight = FontWeight.SemiBold) {
    val textStyle = TextStyle(fontFeatureSettings = "tnum")
    if (value == null) {
        Text("—", color = color, fontSize = fontSize, fontWeight = weight, style = textStyle, maxLines = 1, softWrap = false)
        return
    }
    var previous by remember { mutableIntStateOf(value) }
    val rising = value >= previous
    SideEffect { previous = value }
    val text = value.toString()
    // Digits always read left to right, even in a right-to-left layout.
    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { index, digit ->
            key(text.length - 1 - index) {
                androidx.compose.animation.AnimatedContent(digit, label = "ring digit", // english-only
                    transitionSpec = {
                        if (still) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                        else {
                            val ease = androidx.compose.animation.core.FastOutSlowInEasing
                            (androidx.compose.animation.slideInVertically(tween(320, easing = ease)) { if (rising) it else -it } + androidx.compose.animation.fadeIn(tween(200))) togetherWith
                                (androidx.compose.animation.slideOutVertically(tween(320, easing = ease)) { if (rising) -it else it } + androidx.compose.animation.fadeOut(tween(140)))
                        }
                    }) { d ->
                    Text(d.toString(), color = color, fontSize = fontSize, fontWeight = weight, style = textStyle, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    }
}

/** Asks the window for the display's top refresh rate while [active] (Android 15+), and hands the choice back when it ends. */
@Composable
internal fun RequestFastFrames(active: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, active) {
        var asked = false
        if (active && android.os.Build.VERSION.SDK_INT >= 35) {
            val fastest = view.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 0f
            if (fastest > 0f) { setFrameRate(view, fastest); asked = true }
        }
        onDispose { if (asked && android.os.Build.VERSION.SDK_INT >= 35) setFrameRate(view, null) }
    }
}

@androidx.annotation.RequiresApi(35)
private fun setFrameRate(view: android.view.View, rate: Float?) {
    view.requestedFrameRate = rate ?: android.view.View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
}

/**
 * The ring's two slow motions, as states to be read while drawing (so nothing recomposes each frame): a few slow breaths when the battery
 * drops under 10% unplugged, and a comet that runs a couple of turns when charging starts. Either is null while it isn't playing or motion
 * is reduced. They play once and stop: left running, they redrew the whole screen 60 times a second for as long as the phone was plugged in
 * (all night on a charger, even at 100%) or low, which is when the battery can least spare it. Each ends where it starts, the comet faded
 * out and the breath at full, so stopping shows no jump.
 */
private class RingMotion(val breath: State<Float>?, val drift: State<Float>?)

private const val RING_DRIFT_TURNS = 2
private const val RING_DRIFT_TURN_MS = 5_000
private const val RING_BREATHS = 3
private const val RING_BREATH_MS = 1_600

private const val SEARCH_SWEEPS = 3
private const val SEARCH_SWEEP_MS = 2_400

/**
 * The fan's sweep while there's no connection: three slow passes when the connection goes, then the still fan with a slash that Reduce
 * Motion shows. Forever, it redrew the screen 60 times a second for as long as the phone was offline. Null while it isn't sweeping.
 */
@Composable
private fun rememberSearchSweep(active: Boolean): State<Float>? {
    val sweep = remember { androidx.compose.animation.core.Animatable(0f) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        on = active
        if (!active) return@LaunchedEffect
        repeat(SEARCH_SWEEPS) { sweep.snapTo(0f); sweep.animateTo(1f, tween(SEARCH_SWEEP_MS, easing = LinearEasing)) }
        on = false
    }
    return if (on) sweep.asState() else null
}

@Composable
private fun rememberRingMotion(charging: Boolean, level: Int?, reduced: Boolean): RingMotion {
    // Behind StandBy nobody sees the ring, so nothing plays there either.
    val still = reduced || LocalHomeHidden.current.value
    val low = !charging && (level ?: 100) < 10 && !still
    val drifting = charging && (level ?: 0) < 100 && !still
    val breath = remember { androidx.compose.animation.core.Animatable(1f) }
    val comet = remember { androidx.compose.animation.core.Animatable(0f) }
    var breathing by remember { mutableStateOf(false) }
    var cometOn by remember { mutableStateOf(false) }
    LaunchedEffect(low) {
        breathing = low
        if (!low) return@LaunchedEffect
        repeat(RING_BREATHS) {
            breath.animateTo(.5f, tween(RING_BREATH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            breath.animateTo(1f, tween(RING_BREATH_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
        breathing = false
    }
    LaunchedEffect(drifting) {
        cometOn = drifting
        if (!drifting) return@LaunchedEffect
        repeat(RING_DRIFT_TURNS) { comet.snapTo(0f); comet.animateTo(1f, tween(RING_DRIFT_TURN_MS, easing = LinearEasing)) }
        cometOn = false
    }
    return RingMotion(if (breathing) breath.asState() else null, if (cometOn) comet.asState() else null)
}

