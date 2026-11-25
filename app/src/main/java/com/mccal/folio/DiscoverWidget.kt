package com.mccal.folio

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** A Discover widget is the strip below this height; at or above it the card also shows an Open Discover button under the line about it. */
internal const val DISCOVER_WIDGET_CARD_MIN_HEIGHT_DP = 120

/** How the Discover card reads: ready, the Google app turning Folio away, or no Google app at all. */
internal enum class DiscoverCardState { READY, UNAVAILABLE, NO_GOOGLE }

internal fun discoverCardState(googleInstalled: Boolean, refused: Boolean): DiscoverCardState = when {
    !googleInstalled -> DiscoverCardState.NO_GOOGLE
    refused -> DiscoverCardState.UNAVAILABLE
    else -> DiscoverCardState.READY
}

/**
 * What a tap does. Ready (and with no Google app, where Home's own dialog explains it) opens Discover; when the Google app is
 * refusing Folio, Discover would only show an error, so the tap opens the Google app itself.
 */
internal enum class DiscoverCardTap { OPEN_DISCOVER, OPEN_GOOGLE }

internal fun discoverCardTap(state: DiscoverCardState): DiscoverCardTap =
    if (state == DiscoverCardState.UNAVAILABLE) DiscoverCardTap.OPEN_GOOGLE else DiscoverCardTap.OPEN_DISCOVER

/** True when the Google app was last asked [maxAgeMs] or more ago, or never: the card asks again as it appears, but not on every page swipe. */
internal fun discoverAnswerIsStale(lastAskedMs: Long?, nowMs: Long, maxAgeMs: Long = DISCOVER_ANSWER_MAX_AGE_MS): Boolean =
    lastAskedMs == null || nowMs - lastAskedMs >= maxAgeMs

internal const val DISCOVER_ANSWER_MAX_AGE_MS = 10 * 60_000L

/**
 * Opens Discover for the card, set by the launcher screen: the page left of Home when Discover is that page, the
 * full-screen Discover otherwise. Null (the gallery, a preview) leaves a tap to choose the widget instead.
 */
internal class DiscoverOpener { var open: () -> Unit = {} }

internal val LocalDiscoverOpener = androidx.compose.runtime.staticCompositionLocalOf<DiscoverOpener?> { null }

/** Does what [discoverCardTap] says for [state]; false when nothing could be opened. */
internal fun openDiscoverFromCard(context: Context, state: DiscoverCardState, opener: DiscoverOpener?): Boolean = when (discoverCardTap(state)) {
    DiscoverCardTap.OPEN_GOOGLE -> context.packageManager.getLaunchIntentForPackage(DiscoverClient.GOOGLE_PACKAGE)
        ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } == true
    DiscoverCardTap.OPEN_DISCOVER -> opener?.let { it.open(); true } == true
}

/**
 * Home's Discover widget, for people who would rather have a way into Google's feed on Home than a page left of it. Google draws
 * Discover in its own window, so the card does not show stories: it opens the feed, and says so when the Google app is not
 * serving Folio (then a tap opens the Google app). While Home is being edited a tap does [onOpen], which then edits.
 *
 * It does not move or animate, so Reduce Motion needs nothing from it. The whole card is one button for TalkBack, reading its
 * words (the name, what it opens, and when Discover is unavailable, that).
 */
@Composable
internal fun DiscoverWidgetCard(live: Boolean, onOpen: (DiscoverCardState) -> Unit) {
    val context = LocalContext.current
    val ink = LocalHomeInk.current
    val googleInstalled = remember { context.packageManager.getLaunchIntentForPackage(DiscoverClient.GOOGLE_PACKAGE) != null }
    val refused by DiscoverAvailability.refused.collectAsStateWithLifecycle()
    // The gallery shows the card as it starts, not as this phone's Google app answers.
    val state = if (live) discoverCardState(googleInstalled, refused) else DiscoverCardState.READY
    if (live) LaunchedEffect(Unit) { DiscoverAvailability.refreshIfStale(context) }
    val hint = stringResource(when (state) {
        DiscoverCardState.READY -> R.string.discover_widget_hint
        DiscoverCardState.UNAVAILABLE -> R.string.discover_widget_unavailable
        DiscoverCardState.NO_GOOGLE -> R.string.discover_widget_needs_google
    })
    val action = stringResource(if (state == DiscoverCardState.UNAVAILABLE) R.string.open_google else R.string.discover_widget_open)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val card = maxHeight >= DISCOVER_WIDGET_CARD_MIN_HEIGHT_DP.dp
        GlassCard(onClick = { onOpen(state) }) {
            // As a strip the name and line sit in the middle of the card's height; as a card they stay on top with the button below.
            Row(Modifier.fillMaxWidth().then(if (card) Modifier else Modifier.fillMaxHeight()), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Explore, null, tint = ink.primary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(FolioSpace.MEDIUM.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.discover), color = ink.primary, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // The strip is one line under the name; a card gives the line room for two.
                    Text(hint, color = ink.secondary, fontSize = FolioType.FOOTNOTE.sp, maxLines = if (card) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (card) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Color.White.copy(alpha = .16f), CircleShape)
                    .padding(horizontal = FolioSpace.SMALL.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center) {
                    Text(action, color = ink.primary, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
