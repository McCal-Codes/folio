package com.mccal.folio

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Process
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.Calendar
import java.util.Locale

internal const val CABINET_ID = "appPanels"

/** What the panel over an app can have in it. The order here is the one it starts with. */
internal enum class CabinetPart(val id: String, @StringRes val label: Int, val icon: ImageVector, val shownAtFirst: Boolean = true) {
    MEDIA("media", R.string.now_playing, Icons.Rounded.MusicNote),
    NOTIFICATIONS("notifications", R.string.notifications_title, Icons.Rounded.Notifications),
    SHORTCUTS("shortcuts", R.string.cabinet_shortcuts, Icons.Rounded.TouchApp),
    SCREEN_TIME("screenTime", R.string.cabinet_screen_time, Icons.Rounded.HourglassEmpty, shownAtFirst = false),
}

/** Every part in the order it was put in, and the ones that are on. */
internal fun cabinetOrder(options: Map<String, Map<String, String>>): List<CabinetPart> =
    TweakOptions.value(options, CABINET_ID, "order").split(",").mapNotNull { id -> CabinetPart.entries.firstOrNull { it.id == id } }

internal fun cabinetParts(options: Map<String, Map<String, String>>): List<CabinetPart> =
    cabinetOrder(options).filter { TweakOptions.on(options, CABINET_ID, it.id) }

/**
 * Where the panel may go in a window [width] by [height], px. With [flat] on and the phone half folded, that is the half lying flat, near
 * your thumbs, when it stands like a laptop; and the half the icon is on ([iconX]) when it is held like a book. Otherwise all of it.
 */
internal fun cabinetRoom(width: Int, height: Int, hinge: Hinge?, iconX: Float, flat: Boolean): Rect {
    if (!flat || hinge == null || !hinge.active) return Rect(0f, 0f, width.toFloat(), height.toFloat())
    if (hinge.vertical) foldSafeSpan(hinge.spans, width, trailing = iconX > hinge.startPx).let { return Rect(it.first.toFloat(), 0f, it.last.toFloat(), height.toFloat()) }
    return foldSafeSpan(hinge.spans, height, trailing = true).let { Rect(0f, it.first.toFloat(), width.toFloat(), it.last.toFloat()) }
}

/** One of an app's screens coming to the front ([opens]) or leaving it, at [at]. */
internal data class ScreenUse(val screen: String, val opens: Boolean, val at: Long)

/** How long an app was in front between [start] and [now]. Its screens can overlap for a moment as one opens the next; that counts once. */
internal fun timeInFront(uses: List<ScreenUse>, start: Long, now: Long): Long {
    // An app that was already open at the start is only seen leaving.
    var since = if (uses.firstOrNull()?.opens == false) start else -1L
    val open = mutableSetOf<String>()
    if (since >= 0) open += uses.first().screen
    var total = 0L
    for (use in uses) {
        if (use.opens) { if (open.isEmpty()) since = use.at; open += use.screen }
        else if (open.remove(use.screen) && open.isEmpty()) total += use.at - since
    }
    return total + if (open.isEmpty()) 0 else now - since
}

/** Today's screen time for [app], or null where Android won't say: no Usage Access, or an app from the work profile. */
internal fun screenTimeToday(context: Context, app: AppEntry, now: Long = System.currentTimeMillis()): Long? {
    if (app.user != Process.myUserHandle() || !Suggestions.hasUsageAccess(context)) return null
    val start = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val events = runCatching { context.getSystemService(UsageStatsManager::class.java).queryEvents(start, now) }.getOrNull() ?: return null
    val uses = mutableListOf<ScreenUse>()
    val event = UsageEvents.Event()
    while (events.hasNextEvent()) {
        events.getNextEvent(event)
        if (event.packageName != app.packageName) continue
        val opens = when (event.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> true
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> false
            else -> continue
        }
        uses += ScreenUse(event.className.orEmpty(), opens, event.timeStamp)
    }
    return timeInFront(uses, start, now)
}

/** "1 hr, 12 min", in the phone's language. */
internal fun screenTimeText(millis: Long, locale: Locale = Locale.getDefault()): String {
    val minutes = millis / 60_000
    val parts = listOfNotNull(Measure(minutes / 60, MeasureUnit.HOUR).takeIf { minutes >= 60 }, Measure(minutes % 60, MeasureUnit.MINUTE).takeIf { minutes < 60 || minutes % 60 > 0 })
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).formatMeasures(*parts.toTypedArray())
}

/** Cabinet's settings: your phone with the panel as set, its parts to switch and drag into order, and where it goes half folded. */
@Composable
internal fun CabinetSettings(state: LauncherState, scroll: ScrollState, wallpaper: Bitmap?, onSet: (String, String) -> Unit) {
    val context = LocalContext.current
    val options = state.tweakOptions
    KeptInView(scroll) { CabinetPreview(dockApps(state), cabinetParts(options), wallpaper) }
    var allowed by remember { mutableStateOf(Suggestions.hasUsageAccess(context)) }
    LifecycleResumeEffect(Unit) { allowed = Suggestions.hasUsageAccess(context); onPauseOrDispose { } }
    SettingsCard(stringResource(R.string.cabinet_parts)) {
        CardNote(stringResource(R.string.cabinet_parts_note))
        ReorderRows(cabinetOrder(options), { onSet("order", it.joinToString(",") { part -> part.id }) }) { part, handle ->
            val name = stringResource(part.label)
            Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).settingsFocus(name), verticalAlignment = Alignment.CenterVertically) {
                Box(handle.size(FolioTouch.MIN.dp).testTag("cabinet-handle-${part.id}"), contentAlignment = Alignment.CenterStart) {
                    Icon(Icons.Rounded.DragHandle, stringResource(R.string.cabinet_reorder, name), tint = Color.White.copy(alpha = .5f))
                }
                Text(name, Modifier.weight(1f).padding(end = FolioSpace.MEDIUM.dp), color = Color.White, fontSize = FolioType.BODY.sp)
                IosSwitch(TweakOptions.on(options, CABINET_ID, part.id), { onSet(part.id, if (it) TweakOptions.ON else TweakOptions.OFF) },
                    Modifier.semantics { contentDescription = name }.testTag("tweak-option-$CABINET_ID-${part.id}"))
            }
        }
        if (!allowed && TweakOptions.on(options, CABINET_ID, CabinetPart.SCREEN_TIME.id)) {
            CardNote(stringResource(R.string.cabinet_usage_access_note))
            CardAction(stringResource(R.string.cabinet_allow_usage_access), Modifier.testTag("cabinet-usage-access")) {
                runCatching { context.startActivity(Suggestions.usageAccessIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
    if (rememberPhoneFolds()) SettingsCard(stringResource(R.string.cabinet_half_folded)) {
        SettingsSwitch(stringResource(R.string.cabinet_flat_half), TweakOptions.on(options, CABINET_ID, "flatHalf"),
            { onSet("flatHalf", if (it) TweakOptions.ON else TweakOptions.OFF) }, "tweak-option-$CABINET_ID-flatHalf")
        CardNote(stringResource(R.string.cabinet_flat_half_note))
    }
}

/** The apps in the dock, for a picture of it; the first few apps there are while the dock is empty. */
internal fun dockApps(state: LauncherState): List<AppEntry> = state.dock.mapNotNull { id -> state.apps.firstOrNull { it.id == id } }.ifEmpty { state.apps.take(4) }

/**
 * Rows that are dragged into another order by their handles. [row] puts the handle it is given on the part to drag; for a screen reader,
 * the handle has Move Up and Move Down. [onOrder] hears the new order once the finger lets go.
 */
@Composable
internal fun <T> ReorderRows(items: List<T>, onOrder: (List<T>) -> Unit, row: @Composable (T, handle: Modifier) -> Unit) {
    var order by remember(items) { mutableStateOf(items) }
    var held by remember { mutableStateOf<T?>(null) }
    var lift by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableMapOf<T, Int>() }
    val haptic = LocalHapticFeedback.current
    val put by rememberUpdatedState(onOrder)
    val before by rememberUpdatedState(items)
    fun moved(item: T, by: Int): List<T> = order.toMutableList().apply { val at = indexOf(item); remove(item); add((at + by).coerceIn(0, size), item) }
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    order.forEach { item ->
        key(item) {
            val handle = Modifier.pointerInput(item) {
                fun settle() { held = null; lift = 0f; if (order != before) put(order) }
                detectVerticalDragGestures(onDragStart = { held = item; lift = 0f }, onDragEnd = ::settle, onDragCancel = ::settle) { change, by ->
                    change.consume()
                    lift += by
                    // Past the middle of the next row, the two change places and the held one stays under the finger.
                    while (true) {
                        val step = if (lift > 0) 1 else -1
                        val next = order.getOrNull(order.indexOf(item) + step) ?: break
                        val size = heights[next] ?: break
                        if (kotlin.math.abs(lift) < size / 2f) break
                        order = moved(item, step)
                        lift -= step * size
                        haptic.perform(FolioHaptic.Step)
                    }
                }
            }.semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(up) { put(moved(item, -1)); true }.takeIf { item != order.first() },
                    CustomAccessibilityAction(down) { put(moved(item, 1)); true }.takeIf { item != order.last() })
            }
            Box(Modifier.zIndex(if (held == item) 1f else 0f).onSizeChanged { heights[item] = it.height }
                .graphicsLayer { if (held == item) { translationY = lift; alpha = .85f } }) { row(item, handle) }
        }
    }
}

/** This phone with the panel open over one of its dock's apps. Each part is a line with its own name, so the picture matches the list. */
@Composable
private fun CabinetPreview(apps: List<AppEntry>, parts: List<CabinetPart>, wallpaper: Bitmap?) = PhonePicture(Modifier.fillMaxSize().testTag("cabinet-preview"), wallpaper) {
    val app = apps.firstOrNull() ?: return@PhonePicture
    BoxWithConstraints(Modifier.fillMaxSize().padding(FolioSpace.SMALL.dp)) {
        // One line of the panel. Too small for words, it is a bar.
        val line = ((maxHeight.value - (parts.size + 3) * FolioSpace.TINY) / (parts.size + 2.3f)).coerceIn(4f, 26f)
        val words = line >= 17f
        val wide = minOf(maxWidth.value * .62f, if (words) 190f else 120f)
        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
            Column(Modifier.width(wide.dp).background(FolioColors.PopoverSurface.copy(alpha = .97f), RoundedCornerShape((line * .7f).dp)).padding(FolioSpace.TINY.dp),
                verticalArrangement = Arrangement.spacedBy(FolioSpace.TINY.dp)) {
                Row(Modifier.fillMaxWidth().height(line.dp).padding(horizontal = FolioSpace.TINY.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (words) Text(app.label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.CAPTION.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Box(Modifier.weight(1f))
                    Box(Modifier.size((line * 1.6f).dp, (line * .62f).dp).background(Color.White, CircleShape))
                }
                parts.forEach { part ->
                    Row(Modifier.fillMaxWidth().height(line.dp).background(Color.White.copy(alpha = .1f), RoundedCornerShape((line * .35f).dp)).padding(horizontal = FolioSpace.SNUG.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp)) {
                        Icon(part.icon, null, Modifier.size((line * .62f).dp), tint = Color.White.copy(alpha = .8f))
                        if (words) Text(stringResource(part.label), color = Color.White.copy(alpha = .9f), fontSize = FolioType.CAPTION.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            AppIcon(app, null, Modifier.size((line * 1.3f).dp), shape = RoundedCornerShape((line * .33f).dp), badge = false)
        }
    }
}
