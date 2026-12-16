package com.mccal.folio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The order to show [now] in while the row is being touched: what was there keeps its place, and a new app waits at the end. */
internal fun heldOrder(held: List<String>, now: List<String>): List<String> = held.filter { it in now } + now.filter { it !in held }

/**
 * Roll Call: All, then each app with notifications, newest first. [chosen] is the [appKey] of the only app shown, null for all. The
 * row keeps its order while a finger is on it, so a notification coming in can't put another app under the tap.
 */
@Composable
internal fun NotificationAppRow(groups: List<List<NotificationItem>>, chosen: String?, onChoose: (String?) -> Unit) {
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
            Box(
                Modifier.size(FolioTouch.MIN.dp).clip(RoundedCornerShape(13.dp))
                    .background(if (only) Color.White.copy(alpha = .3f) else Color.Transparent)
                    .clickable(onClickLabel = stringResource(R.string.show_notifications, first.appLabel), role = Role.Button) { onChoose(if (only) null else app) }
                    .semantics { selected = only }
                    .padding(5.dp),
            ) {
                first.icon?.let {
                    Image(it.asImageBitmap(), first.appLabel, Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                        .graphicsLayer { alpha = if (chosen == null || only) 1f else .45f })
                }
                if (group.size > 1) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).heightIn(min = 16.dp).widthIn(min = 16.dp)
                    .background(FolioColors.RedLight, CircleShape).padding(horizontal = FolioSpace.TINY.dp), contentAlignment = Alignment.Center) {
                    Text("${group.size}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 12.sp)
                }
            }
        }
    }
}
