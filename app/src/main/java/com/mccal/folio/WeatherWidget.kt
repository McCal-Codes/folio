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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.TextStyle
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

private fun dayName(date: String): String = runCatching { LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }.getOrDefault("")

/**
 * The Weather widget. It asks for a forecast only while it is [live] (on Home, not editing, not the gallery's preview) and Folio is in
 * front, and a saved answer keeps showing when the phone is offline. See [WeatherRepository] for when a request is really made.
 */
@Composable
internal fun WeatherWidgetCard(live: Boolean, onTap: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    remember { WeatherRepository.restore(context) }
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

@Composable
private fun MessageFace(message: Int, action: Int? = null, onAction: () -> Unit = {}) {
    val ink = LocalHomeInk.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.weather), color = ink.secondary, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, maxLines = 1)
        Text(stringResource(message), color = ink.primary, fontSize = FolioType.FOOTNOTE.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("weather-message"))
        // Home's own ink, not the accent: an accent color over glass and a photo was too faint to read on the emulator.
        if (action != null) Text(stringResource(action), color = ink.primary, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = FolioTouch.MIN.dp).clickable(role = Role.Button, onClick = onAction)
                .wrapContentHeight(Alignment.CenterVertically).testTag("weather-allow"))
    }
}

@Composable
private fun ForecastFace(w: WeatherNow, stale: Boolean) {
    val context = LocalContext.current
    val ink = LocalHomeInk.current
    val now = weatherCondition(w.code, w.isDay)
    val days = w.next.map { it to weatherCondition(it.code) }
    val nowName = stringResource(now.label)
    val highLow = stringResource(R.string.weather_high_low, w.today.high.toString(), w.today.low.toString())
    // TalkBack hears the next days too, whether or not the card is wide enough to draw them.
    val dayLines = days.map { (d, c) -> stringResource(R.string.weather_day_summary, dayName(d.date), stringResource(c.label), d.high.toString(), d.low.toString()) }
    val spoken = stringResource(R.string.weather_summary, nowName, w.temperature.toString(), w.today.high.toString(), w.today.low.toString()) +
        dayLines.joinToString("") { " $it" } +
        (if (stale) " " + stringResource(R.string.weather_updated, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(w.fetchedAt))) else "")
    BoxWithConstraints(Modifier.fillMaxSize().semantics(mergeDescendants = true) { contentDescription = spoken }.testTag("weather-forecast")) {
        val wide = maxWidth >= 200.dp && maxWidth >= maxHeight * 1.6f
        // The full face needs about 100 dp (label row, the big figure, high and low) at a large font; a one-row card (about 95 dp on a
        // Fold) did not fit it and cut the last line, so anything under 120 dp gets the one-row face.
        val short = maxHeight < 120.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.fillMaxHeight().weight(if (wide) .9f else 1f), verticalArrangement = Arrangement.SpaceBetween) {
                if (!short) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(now.icon, null, tint = ink.primary, modifier = Modifier.size(FolioSpace.XL.dp))
                    Spacer(Modifier.width(FolioSpace.TINY.dp))
                    Text(nowName, color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (short) {
                        Icon(now.icon, null, tint = ink.primary, modifier = Modifier.size(FolioSpace.XXL.dp))
                        Spacer(Modifier.width(FolioSpace.SMALL.dp))
                    }
                    // A one-row card has no room for the big figure and the line under it, so the figure takes the title size there.
                    Text("${w.temperature}°", color = ink.primary, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        fontSize = (if (short) FolioType.TITLE else FolioType.CARD_FIGURE).sp, lineHeight = (if (short) FolioType.TITLE else FolioType.CARD_FIGURE_LINE).sp)
                }
                Column {
                    Text(if (short) "$nowName  $highLow" else highLow, color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (stale && !short) Text(stringResource(R.string.weather_updated, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(w.fetchedAt))),
                        color = ink.secondary.copy(alpha = .7f), fontSize = FolioType.CAPTION.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (wide) days.forEach { (d, c) ->
                Column(Modifier.fillMaxHeight().weight(.7f), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dayName(d.date), color = ink.secondary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Icon(c.icon, null, tint = ink.primary, modifier = Modifier.size((if (short) FolioSpace.LARGE else FolioSpace.XXL).dp))
                    if (short) Text("${d.high}° ${d.low}°", color = ink.primary, fontSize = FolioType.GROUP_LABEL.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${d.high}°", color = ink.primary, fontSize = FolioType.COMPACT.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Text("${d.low}°", color = ink.secondary, fontSize = FolioType.COMPACT.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
