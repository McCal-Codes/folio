package com.mccal.folio

import android.app.Notification
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/*
 * StandBy left alone. After a while without a touch the cards go away and the clock stays, in thin lines and dim, with a small battery,
 * the next alarm and a mark for each type of app that has something waiting. A touch brings StandBy back. Nothing here moves by itself
 * except the small shift each minute that keeps the screen from burning in ([rememberBurnInOffset]).
 */

/** What StandBy does when nobody has touched it for a while. */
internal enum class StandByIdle { BRIGHT, DIM, DARK }

/** The types of app that get a mark of their own, always in this order, so a place means the same thing every time. */
internal enum class StandByAppType(val option: String, @StringRes val label: Int, val color: Color) {
    MESSAGES("dotMessages", R.string.standby2_dot_messages, FolioColors.Green),
    MAIL("dotMail", R.string.standby2_dot_mail, FolioColors.BlueOnDark),
    CALLS("dotCalls", R.string.standby2_dot_calls, FolioColors.Yellow),
    SOCIAL("dotSocial", R.string.social, FolioColors.Purple),
    CALENDAR("dotCalendar", R.string.standby2_preview_calendar, FolioColors.Orange),
    OTHER("dotOther", R.string.standby2_dot_other, FolioColors.StandByWhite);

    companion object {
        /** What the notification says it is comes first. An app that says nothing is sorted the way the App Library sorts it. */
        fun of(category: String?, conversation: Boolean, library: () -> LibraryCategory): StandByAppType = when (category) {
            Notification.CATEGORY_MESSAGE -> MESSAGES
            Notification.CATEGORY_EMAIL -> MAIL
            Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL, Notification.CATEGORY_VOICEMAIL -> CALLS
            Notification.CATEGORY_EVENT, Notification.CATEGORY_REMINDER -> CALENDAR
            Notification.CATEGORY_SOCIAL -> SOCIAL
            else -> if (conversation) MESSAGES else if (library() == LibraryCategory.SOCIAL) SOCIAL else OTHER
        }

        fun of(item: NotificationItem, pm: PackageManager) = of(item.category, item.conversation) { LibraryCategory.of(pm, item.packageName) }
    }
}

/** The times the night starts and ends, and whether it ends with an alarm. */
private val NIGHT_HOURS = setOf("nightStart", "nightEnd", "nightAlarm")

/** Whether a setting that only matters with another one has anything to do now. The rest always do. */
internal fun standByOptionApplies(options: Map<String, Map<String, String>>, id: String): Boolean {
    val idle = { TweakOptions.value(options, STANDBY2_ID, "idle") }
    return when {
        id == "idleAfter" -> idle() != "bright"
        id.startsWith("dim") -> idle() == "dim"
        id.startsWith("dot") -> TweakOptions.value(options, STANDBY2_ID, "notif") == "types"
        id in NIGHT_HOURS -> TweakOptions.value(options, STANDBY2_ID, "nightMode") == "schedule"
        // In any posture: each can have a clock of its own.
        id.startsWith("city") -> options[STANDBY2_ID].orEmpty().any { (name, value) -> value == "world" && (name == "clock" || name.endsWith(".clock")) }
        else -> true
    }
}

/** Counts touches, so waiting can start over at each one without redrawing anything. */
internal class StandByTouches {
    private val count = MutableStateFlow(0)
    fun touched() = count.update { it + 1 }

    /** Calls [onIdle] with true once [afterMs] go by without a touch, and with false at each touch. */
    suspend fun watch(afterMs: Long, onIdle: (Boolean) -> Unit) = count.collectLatest {
        onIdle(false)
        delay(afterMs)
        onIdle(true)
    }
}

/**
 * Whether StandBy has been left alone for long enough to change. Never while [busy] (something rings, the clock is being edited, the
 * sunrise is on), and the wait starts over when that ends, at each touch, and when the phone is put in another [posture].
 */
@Composable
internal fun rememberStandByIdle(config: StandByEffectiveConfig, busy: Boolean, posture: StandByPosture, touches: StandByTouches): Boolean {
    var idle by remember { mutableStateOf(false) }
    val watches = config.idle != StandByIdle.BRIGHT && !busy
    LaunchedEffect(watches, config.idleAfterMin, posture) {
        idle = false
        if (watches) touches.watch(config.idleAfterMin * 60_000L) { idle = it }
    }
    return idle && watches
}

/** True while something of Folio's own, like Settings, is open over StandBy: that time isn't time left alone. */
internal val LocalStandByCovered = staticCompositionLocalOf { false }

/** The clock in thin lines: filled shapes become outlines, so as little of the screen as possible is lit. */
internal val LocalStandByDim = staticCompositionLocalOf { false }

/** How much of the clock's own color is left. Every clock color still reaches the 3:1 that large text needs. */
internal const val DIM_CLOCK = .66f
/** Small text on the dim clock: 4.5:1 on black. */
internal const val DIM_TEXT = .5f
/** At night the colors are dim already, and Night brightness counts as well. */
internal const val DIM_NIGHT = .8f

internal fun standByDimColor(color: Color, share: Float): Color = Color(color.red * share, color.green * share, color.blue * share)

/** What the dim clock tells besides the time. Null or empty is left out. */
internal data class StandByDimFacts(
    val battery: Int? = null,
    val charging: Boolean = false,
    val alarm: String? = null,
    val song: String? = null,
    val notifs: StandByNotifSummary = StandByNotifSummary(),
)

/** At night only the next alarm: it is the one thing worth a light in a dark room. The marks for what is waiting stay. */
internal fun standByDimFacts(config: StandByEffectiveConfig, night: Boolean, status: DeviceStatus, alarm: String?, song: String?, notifs: StandByNotifSummary) =
    StandByDimFacts(
        battery = status.battery.takeIf { config.dimBattery && !night },
        charging = status.charging,
        alarm = alarm.takeIf { config.dimAlarm },
        song = song.takeIf { config.dimMusic && !night },
        notifs = notifs,
    )

/** The next alarm as StandBy writes it. */
@Composable
internal fun standByAlarmText(at: Long?): String? {
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    return at?.let { dayAndTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()), is24) }
}

/** The dim clock where the clock is in [posture]: a half-folded phone keeps it on one half, clear of the crease. */
@Composable
internal fun StandByDimLayout(posture: StandByPosture, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    when (posture) {
        StandByPosture.TABLETOP -> Column(modifier.fillMaxSize()) {
            content(Modifier.weight(1f).fillMaxWidth().padding(bottom = FolioSpace.LARGE.dp))
            Spacer(Modifier.weight(1f))
        }
        StandByPosture.BOOK -> Row(modifier.fillMaxSize()) {
            content(Modifier.weight(1f).fillMaxHeight().padding(end = FolioSpace.LARGE.dp))
            Spacer(Modifier.weight(1f))
        }
        else -> Box(modifier.fillMaxSize()) { content(Modifier.fillMaxSize()) }
    }
}

/** The clock in its own [style], in outline, and one line of [facts] under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StandByDimFace(now: LocalDateTime, style: StandByStyle, clock: Color, text: Color, night: Boolean, shapes: Boolean, facts: StandByDimFacts,
    spoken: String?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.testTag("standby-dim"), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val scale = if (LocalStandBySized.current) standByRoomScale(maxWidth.value, maxHeight.value) else 1f
        val wide = maxWidth
        // Drawn the way it is at night, whatever the hour: one color, no second hand, nothing that glows or turns over.
        CompositionLocalProvider(LocalStandByDim provides true, LocalStandBySteady provides true) {
        Column(Modifier.fillMaxSize().padding(FolioSpace.LARGE.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.Center) {
                MorphingClock(onDim = true) { Box(Modifier.then(if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken })
                    .clockSize(style.sizePercent, LocalStandBySized.current)) {
                    StandByClockDrawing(style, now, clock, text, night = true, cardBg = Color.Transparent)
                } }
            }
            // Last to come, once the clock is past the cards that were here.
            val morph = LocalClockMorph.current
            Column(Modifier.graphicsLayer { alpha = morph?.factsShown ?: 1f }, horizontalAlignment = Alignment.CenterHorizontally) {
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
                val line = facts.battery != null || facts.alarm != null || facts.song != null
                if (line) Spacer(Modifier.height(FolioSpace.LARGE.dp))
                if (line) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FolioSpace.XXL.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    facts.battery?.let { DimFact(if (facts.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, "$it%", text) }
                    facts.alarm?.let { DimFact(Icons.Rounded.Alarm, it, text) }
                    facts.song?.let { DimFact(Icons.Rounded.MusicNote, it, text, clock, Modifier.widthIn(max = wide / scale * .7f)) }
                }
                // Always a line of their own, so they are in the same place whatever else is there.
                if (facts.notifs.totalCount > 0) {
                    Spacer(Modifier.height(FolioSpace.LARGE.dp))
                    StandByNotifRow(facts.notifs, text, night, shapes)
                }
            }
            }
        }
        }
    }
}

@Composable
private fun DimFact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, ink: Color, iconInk: Color = ink, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(FolioSpace.SMALL.dp), Alignment.CenterVertically) {
        Icon(icon, null, tint = iconInk, modifier = Modifier.size(18.dp))
        Text(text, color = ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One mark for each type of app with something waiting. Dots by day, in the type's color. At night every color is the night color, so each
 * type has a shape of its own instead; [shapes] uses those by day too, for anyone who can't tell the colors apart.
 */
@Composable
internal fun StandByTypeMarks(types: List<StandByAppType>, ink: Color, night: Boolean, shapes: Boolean, size: Dp = FolioSpace.MEDIUM.dp) {
    val names = types.map { stringResource(it.label) }.joinToString(", ")
    val share = if (LocalStandByDim.current) DIM_MARK else 1f
    Row(Modifier.testTag("standby-types").clearAndSetSemantics { contentDescription = names }, verticalAlignment = Alignment.CenterVertically) {
        types.forEach { type ->
            val color = if (night) ink else standByDimColor(type.color, share)
            key(type) { NewMark(type, FolioSpace.COMFY.dp) { Canvas(Modifier.size(size)) { if (night || shapes) typeShape(type, color) else drawCircle(color) } } }
        }
    }
}

/** The marks keep more of their color than the clock, being so small. */
internal const val DIM_MARK = .7f

private fun DrawScope.typeShape(type: StandByAppType, color: Color) {
    val w = size.width
    val h = size.height
    val line = w * .2f
    fun shape(points: List<Offset>) = drawPath(Path().apply {
        points.forEachIndexed { i, at -> if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y) }
        close()
    }, color)
    when (type) {
        StandByAppType.MESSAGES -> drawCircle(color)
        StandByAppType.MAIL -> drawRoundRect(color, Offset(w * .06f, h * .06f), Size(w * .88f, h * .88f), CornerRadius(w * .12f))
        StandByAppType.CALLS -> shape(listOf(Offset(w / 2, 0f), Offset(w, h * .94f), Offset(0f, h * .94f)))
        StandByAppType.SOCIAL -> shape(listOf(Offset(w / 2, 0f), Offset(w, h / 2), Offset(w / 2, h), Offset(0f, h / 2)))
        StandByAppType.CALENDAR -> drawCircle(color, (w - line) / 2, style = Stroke(line))
        StandByAppType.OTHER -> drawRoundRect(color, Offset(0f, h * .38f), Size(w, h * .24f), CornerRadius(h * .12f))
    }
}
