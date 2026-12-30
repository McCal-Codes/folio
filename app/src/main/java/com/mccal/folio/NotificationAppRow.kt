package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp

/** The order to show [now] in while the row is being touched: what was there keeps its place, and a new app waits at the end. */
internal fun heldOrder(held: List<String>, now: List<String>): List<String> = held.filter { it in now } + now.filter { it !in held }

/**
 * Roll Call: All, then each app with notifications, newest first. [chosen] is the [appKey] of the only app shown, null for all. The
 * row keeps its order while a finger is on it, so a notification coming in can't put another app under the tap. Holding an app opens its
 * [menu], where there is one.
 */
@Composable
internal fun NotificationAppRow(groups: List<List<NotificationItem>>, chosen: String?, menu: (@Composable ColumnScope.(List<NotificationItem>, () -> Unit) -> Unit)? = null,
    onChoose: (String?) -> Unit) {
    val row = rememberLazyListState()
    var touched by remember { mutableStateOf(false) }
    // Only read while the row is held, so it needs no redraw of its own.
    val held = remember { arrayOf(emptyList<String>()) }
    val byKey = groups.associateBy { it.first().appKey }
    val newest = byKey.keys.toList()
    val order = if (touched || row.isScrollInProgress) heldOrder(held[0], newest) else newest
    SideEffect { held[0] = order }
    LazyRow(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touched = true
                try {
                    do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.any { it.pressed })
                } finally { touched = false }
            }
        },
        state = row,
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = FolioSpace.TINY.dp),
    ) {
        item(key = "all") {
            Box(
                Modifier.heightIn(min = FolioTouch.MIN.dp).widthIn(min = FolioTouch.MIN.dp).clip(CircleShape)
                    .clickable(role = Role.Button) { onChoose(null) }.semantics { selected = chosen == null },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.all), Modifier.clip(CircleShape).background(Color.White.copy(alpha = if (chosen == null) .3f else .12f))
                    .padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp),
                    color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        items(order, key = { it }) { app ->
            val group = byKey.getValue(app)
            val first = group.first()
            val only = chosen == app
            var open by remember { mutableStateOf(false) }
            var place by remember { mutableStateOf<IntRect?>(null) }
            val haptic = LocalHapticFeedback.current
            val countText = pluralStringResource(R.plurals.text_1_d_notifications, group.size, group.size)
            Box(
                // An app whose notifications are cleared fades out and the rest slide over, instead of jumping.
                settle().size(FolioTouch.MIN.dp).onGloballyPositioned { place = it.boundsInWindow().roundToIntRect() }.clip(RoundedCornerShape(13.dp))
                    .background(if (only) Color.White.copy(alpha = .3f) else Color.Transparent)
                    .combinedClickable(onClickLabel = stringResource(R.string.show_notifications, first.appLabel), role = Role.Button,
                        onLongClickLabel = if (menu == null) null else stringResource(R.string.notification_options),
                        onLongClick = if (menu == null) null else ({ haptic.perform(FolioHaptic.PickedUp); open = true })) { onChoose(if (only) null else app) }
                    .semantics { selected = only; if (group.size > 1) stateDescription = countText }
                    .padding(5.dp),
            ) {
                // Its place is only read while open, or every icon would be redrawn as the row scrolls.
                if (menu != null && open) FolioAnchoredMenu(true, { open = false }, place, "roll-call") { menu(group) { open = false } }
                first.icon?.let {
                    Image(it.asImageBitmap(), first.appLabel, Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                        .graphicsLayer { alpha = if (chosen == null || only) 1f else .45f })
                }
                if (group.size > 1) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).heightIn(min = 16.dp).widthIn(min = 16.dp)
                    .background(FolioColors.RedLight, CircleShape).padding(horizontal = FolioSpace.TINY.dp), contentAlignment = Alignment.Center) {
                    // The count is read with the row (above), so the badge itself stays out of it.
                    Text(if (group.size > 99) "99+" else "${group.size}", Modifier.clearAndSetSemantics { }, color = Color.White, fontSize = FolioType.CAPTION.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** What holding an app in Roll Call offers: the app, its notification settings, and clearing what it has here. [onClose] closes the panel. */
@Composable
internal fun ColumnScope.NotificationAppMenu(group: List<NotificationItem>, onClose: () -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    val first = group.first()
    val main = remember(first.appKey) { mainActivityOf(context, first) }
    if (main != null) MenuRow(stringResource(R.string.open), Icons.Rounded.OpenInNew, tag = "roll-call-open") {
        dismiss(); onClose(); runCatching { context.getSystemService(LauncherApps::class.java).startMainActivity(main, first.user ?: Process.myUserHandle(), null, null) }
    }
    // Android's page knows an app by its package alone, so for a work or second copy it would open the wrong one.
    if (first.appKey == first.packageName) {
        if (main != null) MenuDivider()
        MenuRow(stringResource(R.string.notification_settings), Icons.Rounded.Tune) {
            dismiss(); onClose(); runCatching { context.startActivity(appNotificationSettings(first.packageName)) }
        }
    }
    val clearable = clearableShown(group, null)
    if (clearable.isNotEmpty()) {
        MenuDivider()
        MenuRow(stringResource(R.string.clear_n_notifications, clearable.size), Icons.Rounded.Close, destructive = true, tag = "roll-call-clear") {
            dismiss(); clearable.forEach { IslandListenerService.dismiss(it.key) }
        }
    }
}

/** The screen an app opens on, for the copy of it that posted [item]; null for a part of Android that has none. */
private fun mainActivityOf(context: Context, item: NotificationItem) = runCatching {
    context.getSystemService(LauncherApps::class.java).getActivityList(item.packageName, item.user ?: Process.myUserHandle()).firstOrNull()?.componentName
}.getOrNull()

/** Android's page for one app's notifications. */
internal fun appNotificationSettings(packageName: String): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
