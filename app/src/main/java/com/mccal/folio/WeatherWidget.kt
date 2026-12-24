package com.mccal.folio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.Locale

/** What the card shows: the forecast, or the one line that says why there is none yet. */
private sealed interface WeatherFace {
    data class Forecast(val weather: WeatherNow) : WeatherFace
    data object NeedsLocation : WeatherFace
    data object Locating : WeatherFace
    data object NoLocation : WeatherFace
    data object NoAnswer : WeatherFace
}

/** The face for what is known. With a saved answer the card keeps drawing it, however old and whatever has gone wrong since. */
private fun weatherFace(cache: WeatherCache?, permitted: Boolean, status: WeatherStatus): WeatherFace = when {
    cache != null -> WeatherFace.Forecast(cache.weather)
    !permitted -> WeatherFace.NeedsLocation
    status == WeatherStatus.LOCATING || status == WeatherStatus.LOADING -> WeatherFace.Locating
    status == WeatherStatus.NO_LOCATION -> WeatherFace.NoLocation
    else -> WeatherFace.NoAnswer
}

/** A fade between faces on Folio's own no-bounce spring; Reduce Motion snaps. Nothing on the card moves or repeats. */
@Composable
private fun weatherFade(): FiniteAnimationSpec<Float> = if (LocalReduceMotion.current) snap() else FolioMotion.spring(FolioMotion.Snap)

private fun dayName(date: String): String = runCatching { LocalDate.parse(date).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) }.getOrDefault("")

/**
 * The Weather widget. It asks for a forecast only while it is [live] (on Home, not editing, not the gallery's preview) and Folio is in
 * front, and a saved answer keeps showing when the phone is offline. See [WeatherRepository] for when a request is really made.
 */
@Composable
internal fun WeatherWidgetCard(live: Boolean, onTap: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    WeatherRepository.restore(context) // Reads the saved answer once (guarded inside), before the first frame collects it.
    val cache by WeatherRepository.answer.collectAsStateWithLifecycle()
    val status by WeatherRepository.status.collectAsStateWithLifecycle()
    val taps by WeatherRepository.refreshTaps.collectAsStateWithLifecycle()
    val foreground by FolioForeground.visible.collectAsStateWithLifecycle()
    // Read where the card decides "stale", so "Updated <time>" appears on the minute it applies, with no request needed.
    val tick by rememberMinuteTick()
    var permitted by remember { mutableStateOf(WeatherRepository.hasPermission(context)) }
    var refused by remember { mutableStateOf(WeatherRepository.refused(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted
        refused = !granted
        WeatherRepository.setRefused(context, !granted)
    }
    // After "Don't allow" twice Android stops asking, so the action opens Folio's page in Android Settings instead.
    val viaSettings = refused && !permitted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) == false
    val allow = {
        if (viaSettings) runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        Unit
    }
    // Returning from Settings with the permission given: the card notices when Folio comes back to the front.
    LaunchedEffect(foreground) { if (foreground) permitted = WeatherRepository.hasPermission(context) }
    // One loop per stretch on screen: a minute passing never cancels a request half way, as restarting the effect would.
    LaunchedEffect(live, permitted, foreground) {
        if (!(live && permitted && foreground)) return@LaunchedEffect
        while (true) { WeatherRepository.refresh(context); kotlinx.coroutines.delay(60_000) }
    }
    LaunchedEffect(taps) { if (taps > 0 && live && permitted && foreground) WeatherRepository.refresh(context, force = true) }

    val face = weatherFace(cache, permitted, status)
    GlassCard(onClick = onTap) {
        Crossfade(face, Modifier.fillMaxSize(), animationSpec = weatherFade(), label = "weather face") { shown ->
            when (shown) {
                is WeatherFace.Forecast -> ForecastFace(shown.weather, stale = tick.let { System.currentTimeMillis() } - shown.weather.fetchedAt > WEATHER_MAX_AGE_MS)
                WeatherFace.NeedsLocation -> MessageFace(R.string.weather_needs_location, if (live) (if (viaSettings) R.string.weather_open_settings else R.string.weather_allow_location) else null, allow)
                WeatherFace.Locating -> MessageFace(R.string.weather_locating)
                WeatherFace.NoLocation -> MessageFace(R.string.weather_no_location)
                WeatherFace.NoAnswer -> MessageFace(R.string.weather_no_answer)
            }
        }
    }
}

/** How a line of card text will measure at the current font size: the card picks what to show from these, never from fixed heights. */
private class CardText(private val measurer: TextMeasurer, private val base: TextStyle, private val density: Density) {
    fun size(text: String, sizeSp: Int, lineSp: Int? = null, weight: FontWeight = FontWeight.Normal): DpSize = with(density) {
        val style = base.merge(TextStyle(fontSize = sizeSp.sp, fontWeight = weight, lineHeight = lineSp?.sp ?: TextUnit.Unspecified))
        val r = measurer.measure(text, style, maxLines = 1, softWrap = false).size
        DpSize(r.width.toDp(), r.height.toDp())
    }
}

@Composable
private fun rememberCardText(): CardText {
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    val density = LocalDensity.current
    return remember(measurer, base, density) { CardText(measurer, base, density) }
}

/**
 * A line that says why there is no forecast, with its action when there is one. What is drawn is what fits: the title goes first when
 * room is short, then the message's extra lines; the action always stays, since it is the way forward. Nothing is cut.
 */
@Composable
private fun MessageFace(message: Int, action: Int? = null, onAction: () -> Unit = {}) {
    val ink = LocalHomeInk.current
    val measure = rememberCardText()
    val title = stringResource(R.string.weather)
    val text = stringResource(message)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val titleH = measure.size(title, FolioType.CAPTION, weight = FontWeight.Bold).height
        val lineH = measure.size(text, FolioType.FOOTNOTE).height
        val actionH = if (action != null) FolioTouch.MIN.dp else 0.dp
        val showTitle = maxHeight >= titleH + lineH + actionH
        val lines = ((maxHeight - actionH - (if (showTitle) titleH else 0.dp)) / lineH).toInt().coerceIn(if (action == null) 1 else 0, 3)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            if (showTitle) Text(title, color = ink.secondary, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, maxLines = 1)
            if (lines > 0) Text(text, color = ink.primary, fontSize = FolioType.FOOTNOTE.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("weather-message"))
            // Home's own ink, not the accent: an accent color over glass and a photo was too faint to read on the emulator.
            if (action != null) Text(stringResource(action), color = ink.primary, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onAction)
                    .wrapContentHeight(Alignment.CenterVertically).testTag("weather-allow"))
        }
    }
}

/** How much of the forecast a card has room for, largest first. */
private enum class ForecastFit { FULL, COMPACT, MINI }

@Composable
private fun ForecastFace(w: WeatherNow, stale: Boolean) {
    val context = LocalContext.current
    val ink = LocalHomeInk.current
    val measure = rememberCardText()
    val now = weatherCondition(w.code, w.isDay)
    val days = w.next.map { it to weatherCondition(it.code) }
    val nowName = stringResource(now.label)
    val highLow = stringResource(R.string.weather_high_low, w.today.high.toString(), w.today.low.toString())
    val updated = stringResource(R.string.weather_updated, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(w.fetchedAt)))
    val figure = "${w.temperature}°"
    // TalkBack hears the next days too, whether or not the card has room to draw them.
    val dayLines = days.map { (d, c) -> stringResource(R.string.weather_day_summary, dayName(d.date), stringResource(c.label), d.high.toString(), d.low.toString()) }
    val spoken = stringResource(R.string.weather_summary, nowName, w.temperature.toString(), w.today.high.toString(), w.today.low.toString()) +
        dayLines.joinToString("") { " $it" } + (if (stale) " $updated" else "")
    BoxWithConstraints(Modifier.fillMaxSize().semantics(mergeDescendants = true) { contentDescription = spoken }.testTag("weather-forecast")) {
        // Everything here is measured at the font size in use, so the card chooses a face that fits instead of cutting a line off.
        val label = maxOf(FolioSpace.XL.dp, measure.size(nowName, FolioType.GROUP_LABEL, weight = FontWeight.Medium).height)
        val bigFigure = measure.size(figure, FolioType.CARD_FIGURE, FolioType.CARD_FIGURE_LINE, FontWeight.SemiBold)
        val smallFigure = measure.size(figure, FolioType.TITLE, FolioType.TITLE, FontWeight.SemiBold)
        val hlSize = measure.size(highLow, FolioType.GROUP_LABEL, weight = FontWeight.Medium)
        val hl = hlSize.height
        val upd = measure.size(updated, FolioType.CAPTION)
        val fullH = label + bigFigure.height + hl
        // High and low are never cut: a card too narrow for the whole line drops it and shows the temperature alone.
        val fit = when {
            maxWidth < hlSize.width -> ForecastFit.MINI
            maxHeight >= fullH -> ForecastFit.FULL
            maxHeight >= maxOf(FolioSpace.XXL.dp, smallFigure.height) + hl -> ForecastFit.COMPACT
            else -> ForecastFit.MINI
        }
        // The next days: two lines of numbers when the card is tall, one when it is not, none when even that would be cut.
        val names = days.map { measure.size(dayName(it.first.date), FolioType.GROUP_LABEL, weight = FontWeight.SemiBold) }
        val tallTemps = days.map { (d, _) -> measure.size("${d.high}°", FolioType.COMPACT, weight = FontWeight.Medium) to measure.size("${d.low}°", FolioType.COMPACT) }
        val oneTemps = days.map { (d, _) -> measure.size("${d.high}° ${d.low}°", FolioType.GROUP_LABEL, weight = FontWeight.Medium) }
        val nameH = names.maxOfOrNull { it.height } ?: 0.dp
        val tallDays = fit == ForecastFit.FULL && days.isNotEmpty() &&
            maxHeight >= nameH + FolioSpace.XXL.dp + tallTemps.maxOf { it.first.height + it.second.height }
        val oneDays = !tallDays && days.isNotEmpty() && maxHeight >= nameH + FolioSpace.LARGE.dp + oneTemps.maxOf { it.height }
        val dayW = days.indices.maxOfOrNull { i ->
            maxOf(names[i].width, FolioSpace.XXL.dp, if (tallDays) maxOf(tallTemps[i].first.width, tallTemps[i].second.width) else oneTemps[i].width)
        } ?: 0.dp
        val figureW = if (fit == ForecastFit.FULL) bigFigure.width else FolioSpace.XXL.dp + FolioSpace.SMALL.dp + smallFigure.width
        val leftW = if (fit == ForecastFit.MINI) figureW else maxOf(figureW, hlSize.width)
        // The left column and each day share the width by weight: days are drawn only when every column holds its widest line.
        val share = maxWidth / (LEFT_WEIGHT + DAY_WEIGHT * days.size)
        val showDays = (tallDays || oneDays) && maxWidth >= maxHeight * 1.6f && share * LEFT_WEIGHT >= leftW && share * DAY_WEIGHT >= dayW
        val columnW = if (showDays) share * LEFT_WEIGHT else maxWidth
        // The compact face puts the condition before high and low when the whole line fits the column; otherwise the
        // condition goes, since TalkBack and the icon still give it, and the numbers stay whole.
        val withName = "$nowName  $highLow"
        val bottomLine = if (fit == ForecastFit.COMPACT && measure.size(withName, FolioType.GROUP_LABEL, weight = FontWeight.Medium).width <= columnW)
            withName else highLow
        val showUpdated = stale && fit == ForecastFit.FULL && maxHeight >= fullH + upd.height && upd.width <= columnW
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.fillMaxHeight().weight(if (showDays) LEFT_WEIGHT else 1f),
                verticalArrangement = if (fit == ForecastFit.MINI) Arrangement.Center else Arrangement.SpaceBetween) {
                if (fit == ForecastFit.FULL) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(now.icon, null, tint = ink.primary, modifier = Modifier.size(FolioSpace.XL.dp))
                    Spacer(Modifier.width(FolioSpace.TINY.dp))
                    Text(nowName, color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (fit != ForecastFit.FULL) {
                        Icon(now.icon, null, tint = ink.primary, modifier = Modifier.size(FolioSpace.XXL.dp))
                        Spacer(Modifier.width(FolioSpace.SMALL.dp))
                    }
                    val big = fit == ForecastFit.FULL
                    Text(figure, color = ink.primary, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        fontSize = (if (big) FolioType.CARD_FIGURE else FolioType.TITLE).sp, lineHeight = (if (big) FolioType.CARD_FIGURE_LINE else FolioType.TITLE).sp)
                }
                if (fit != ForecastFit.MINI) Column {
                    Text(bottomLine, color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showUpdated) Text(updated, color = ink.secondary.copy(alpha = .7f), fontSize = FolioType.CAPTION.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (showDays) days.forEach { (d, c) ->
                Column(Modifier.fillMaxHeight().weight(DAY_WEIGHT), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dayName(d.date), color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Icon(c.icon, null, tint = ink.primary, modifier = Modifier.size((if (tallDays) FolioSpace.XXL else FolioSpace.LARGE).dp))
                    if (!tallDays) Text("${d.high}° ${d.low}°", color = ink.primary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${d.high}°", color = ink.primary, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Text("${d.low}°", color = ink.secondary, fontSize = FolioType.COMPACT.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

private const val LEFT_WEIGHT = .9f
private const val DAY_WEIGHT = .7f
