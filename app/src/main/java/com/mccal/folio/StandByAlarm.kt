package com.mccal.folio

import android.app.Notification
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One of a ringing alarm's own buttons, with the clock app's own word on it, so it is already in the phone's language. */
internal data class AlarmButton(val index: Int, val label: String, val snooze: Boolean)

/** An alarm, or a timer that ran out, ringing now. [shownLocked] is whether its name may be read on a locked phone. */
internal data class RingingAlarm(val key: String, val packageName: String, val title: String, val buttons: List<AlarmButton>, val shownLocked: Boolean) {
    /** Samsung's buttons are requests to an app, which Android holds back on a locked phone. The Clock shows its own page there. */
    val needsUnlock: Boolean get() = buttons.any { it.index < 0 }
}

/**
 * Reads a clock app's ringing notification. Folio never stops an alarm itself: it presses the clock app's own button.
 *
 * Samsung's Clock is different (seen on a Fold, 16 Dec 2026): it rings in a window of its own, and its notification, there only while
 * the alarm rings, has no buttons and doesn't ask for the whole screen. Its text says "Select to cancel", but a tap only opens the
 * Clock's alarm page. The Clock does answer Android's own requests to snooze and to dismiss an alarm, so those stand in for the buttons.
 * A timer that ran out rings the same way, and answers the request to dismiss a timer.
 */
internal object AlarmControls {
    private const val SAMSUNG_CLOCK = "com.sec.android.app.clockpackage"
    /** What tells its alarms from its timers: a timer that ran out has no group, and this channel. */
    private const val SAMSUNG_ALARMS = "ALARM_GROUP_KEY"
    private const val SAMSUNG_FIRING = "notification_channel_firing_alarm_and_timer_in_dex"
    const val SAMSUNG_SNOOZE = -1
    const val SAMSUNG_STOP = -2
    const val SAMSUNG_TIMER_STOP = -3

    /** What Folio presses, and the words for an app that has none of its own. */
    fun ringing(packageName: String, n: Notification, snooze: String, stop: String): List<AlarmButton> = when {
        isRinging(n) -> buttons(n)
        isSamsungTimer(packageName, n) -> listOf(AlarmButton(SAMSUNG_TIMER_STOP, stop, false))
        isSamsungAlarm(packageName, n) -> listOf(AlarmButton(SAMSUNG_SNOOZE, snooze, true), AlarmButton(SAMSUNG_STOP, stop, false))
        else -> emptyList()
    }

    fun isRinging(packageName: String, n: Notification): Boolean = isRinging(n) || isSamsungAlarm(packageName, n) || isSamsungTimer(packageName, n)

    /** A snoozed or upcoming alarm isn't held up by a running service, and has a Dismiss button. */
    private fun isSamsungAlarm(packageName: String, n: Notification): Boolean = isSamsungFiring(packageName, n) && n.group == SAMSUNG_ALARMS

    /** A timer that ran out. While it only counts down, the Clock's notification is another one, with buttons and no category. */
    private fun isSamsungTimer(packageName: String, n: Notification): Boolean = isSamsungFiring(packageName, n) && n.group == null && n.channelId == SAMSUNG_FIRING

    private fun isSamsungFiring(packageName: String, n: Notification): Boolean = packageName == SAMSUNG_CLOCK && n.category == Notification.CATEGORY_ALARM &&
        n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 && n.actions.isNullOrEmpty()

    /**
     * Android's request for what rings now, or null when [n] no longer offers [button]. Without "skip", the Clock opens its own page over
     * StandBy. "Next" means the alarm ringing, or the next one when none is: sent for a timer, or too late, it would turn off tomorrow's alarm.
     */
    fun samsungRequest(packageName: String, n: Notification, button: AlarmButton): Intent? {
        if (ringing(packageName, n, "", "").none { it.index == button.index }) return null
        val request = when (button.index) {
            SAMSUNG_SNOOZE -> Intent(AlarmClock.ACTION_SNOOZE_ALARM)
            SAMSUNG_STOP -> Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
            SAMSUNG_TIMER_STOP -> Intent(AlarmClock.ACTION_DISMISS_TIMER)
            else -> return null
        }
        return request.setPackage(SAMSUNG_CLOCK).putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }

    private const val MOST_BUTTONS = 3
    private const val STAYS = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR or Notification.FLAG_FOREGROUND_SERVICE

    /** Only picks which button is larger. A word that isn't here leaves the buttons the same size, each still named by its app. */
    private val SNOOZE = listOf("snooze", "다시 울림", "다시 알림", "稍后提醒", "延后", "贪睡")

    /** Ringing now, not upcoming, snoozed or missed: those don't ask for the whole screen. */
    fun isRinging(n: Notification): Boolean =
        n.category == Notification.CATEGORY_ALARM && n.fullScreenIntent != null && n.flags and STAYS != 0 && buttons(n).isNotEmpty()

    /** The larger Snooze first, then the rest in the app's order. */
    fun buttons(n: Notification): List<AlarmButton> = n.actions.orEmpty().withIndex().mapNotNull { (index, action) ->
        val label = action.title?.toString()?.trim().orEmpty()
        if (label.isEmpty() || action.actionIntent == null || !action.remoteInputs.isNullOrEmpty()) null
        else AlarmButton(index, label, snooze = SNOOZE.any { label.startsWith(it, ignoreCase = true) })
    }.take(MOST_BUTTONS).sortedByDescending { it.snooze }

    /** The app may have changed its buttons since they were drawn: one is pressed only while it still says the same. */
    fun intent(n: Notification, button: AlarmButton): android.app.PendingIntent? =
        n.actions.orEmpty().getOrNull(button.index)?.takeIf { it.title?.toString()?.trim() == button.label }?.actionIntent
}

/** The sunrise comes up over the last quarter of an hour before an alarm. */
private const val SUNRISE_MS = 15 * 60_000L
/** How long it waits at full for the clock app to start ringing. After that the alarm was turned off, or rang somewhere Folio can't see. */
internal const val SUNRISE_HOLD_MS = 30_000L
internal const val SUNRISE_FADE_MS = 1_500

/** How far the sunrise is up now, 0 to 1, or 0 when it is [on] no longer. [tick] is the minute, which is as often as it moves. */
@androidx.compose.runtime.Composable
internal fun rememberStandBySunrise(on: Boolean, tick: Any?, alarm: Long?, ringing: RingingAlarm?): Float {
    // The alarm it is rising for, until it has rung: Android forgets it a moment before the clock app rings.
    val risingFor = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Long?>(null) }
    androidx.compose.runtime.LaunchedEffect(tick, alarm, ringing != null) {
        risingFor.value = standBySunriseFor(System.currentTimeMillis(), alarm, risingFor.value, ringing != null)
    }
    return if (on) standBySunrise(System.currentTimeMillis(), alarm, risingFor.value, ringing) else 0f
}

/**
 * The alarm the sunrise rises for: the next one, except just after [before]'s own time, when Android already names a later alarm
 * (tomorrow's) but this one hasn't started ringing yet. None once it rings.
 */
internal fun standBySunriseFor(now: Long, next: Long?, before: Long?, ringing: Boolean): Long? = when {
    ringing -> null
    before != null && now - before in 0 until SUNRISE_HOLD_MS -> before
    else -> next
}

/**
 * How far the sunrise is up, 0 to 1. It rises toward [next], holds from [risingFor]'s time until the clock app rings, and stays
 * while the alarm rings. Only an alarm can be snoozed, so a timer that ran out doesn't start one.
 */
internal fun standBySunrise(now: Long, next: Long?, risingFor: Long?, ringing: RingingAlarm?): Float = when {
    ringing != null -> if (ringing.buttons.any { it.snooze }) 1f else 0f
    risingFor != null && now - risingFor in 0 until SUNRISE_HOLD_MS -> 1f
    next != null && next - now in 0..SUNRISE_MS -> 1f - (next - now).toFloat() / SUNRISE_MS
    else -> 0f
}

/** The night brightness while an alarm rings, whatever was chosen, so its buttons can be found in the dark. The colors stay the night ones. */
internal const val ALARM_NIGHT_PERCENT = 100

/** The card's corner is its buttons' corner plus the space between them, so the two curves run together. */
private const val ALARM_CARD_RADIUS = FolioRadius.CARD + FolioSpace.LARGE

/** Below this height the buttons sit side by side: any phone on its side, and a Flip's cover. */
private const val ALARM_ROW_BELOW = 260

/**
 * A ringing alarm, in the half under the clock: what rings, a large Snooze, and Stop after it. It fills the half, because it is
 * pressed half asleep and without looking. Touches between the buttons do nothing, so a miss doesn't close StandBy. The card is
 * solid, so the sunrise behind it can't wash out the words.
 */
@Composable
internal fun StandByAlarmPanel(alarm: RingingAlarm, locked: Boolean, night: Boolean, ink: Color, soft: Color, cardBg: Color, modifier: Modifier,
    onPress: (AlarmButton) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val press = { button: AlarmButton -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); onPress(button) }
    val title = alarm.title.takeIf { it.isNotBlank() && (!locked || alarm.shownLocked) } ?: stringResource(R.string.alarm)
    BoxWithConstraints(
        // A pane, so TalkBack says the alarm's name when the panel comes up over the clock. It is read on its own (merged), as StandBy
        // around it is one big button, and a pane inside another thing's words crashes Compose.
        modifier.semantics(mergeDescendants = true) { paneTitle = title }.pointerInput(Unit) { detectTapGestures { } }.padding(FolioSpace.LARGE.dp).testTag("standby-alarm"),
        contentAlignment = Alignment.Center,
    ) {
        val low = maxHeight < ALARM_ROW_BELOW.dp
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(RoundedCornerShape(ALARM_CARD_RADIUS.dp)).background(cardBg).padding(FolioSpace.LARGE.dp),
            verticalArrangement = Arrangement.spacedBy(FolioSpace.COMFY.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Alarm, null, tint = soft, modifier = Modifier.size(22.dp))
                Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, color = ink, fontSize = FolioType.TITLE3.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val first = alarm.buttons.firstOrNull()?.takeIf { it.snooze }
            val rest = if (first == null) alarm.buttons else alarm.buttons.drop(1)
            val between = Arrangement.spacedBy(FolioSpace.MEDIUM.dp)
            if (low) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = between) {
                    first?.let { AlarmKey(it, night, ink, Modifier.weight(2f).fillMaxHeight(), press) }
                    rest.forEach { AlarmKey(it, night, ink, Modifier.weight(1f).fillMaxHeight(), press) }
                }
            } else {
                first?.let { AlarmKey(it, night, ink, Modifier.weight(2f, fill = false).heightIn(max = 220.dp).fillMaxSize(), press) }
                if (rest.isNotEmpty()) Row(Modifier.weight(1f, fill = false).heightIn(max = 110.dp).fillMaxWidth(), horizontalArrangement = between) {
                    rest.forEach { AlarmKey(it, night, ink, Modifier.weight(1f).fillMaxHeight(), press) }
                }
            }
        }
    }
}

/** How much of the text color fills a button at night: Snooze a little more than the rest. Low, so its words stay readable on it. */
internal fun alarmKeyNightFill(snooze: Boolean): Float = if (snooze) .18f else .1f

@Composable
private fun AlarmKey(button: AlarmButton, night: Boolean, ink: Color, modifier: Modifier, onPress: (AlarmButton) -> Unit) {
    val fill = when {
        night -> ink.copy(alpha = alarmKeyNightFill(button.snooze))
        button.snooze -> FolioColors.BlueDeep
        else -> Color.White.copy(alpha = .16f)
    }
    Box(
        modifier
            .heightIn(min = FolioTouch.MIN.dp)
            .clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .background(fill)
            .clickable(role = Role.Button) { onPress(button) }
            .testTag(if (button.snooze) "standby-alarm-snooze" else "standby-alarm-button")
            .padding(horizontal = FolioSpace.MEDIUM.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(button.label, color = ink, fontSize = (if (button.snooze) FolioType.LARGE_TITLE else FolioType.TITLE3).sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
