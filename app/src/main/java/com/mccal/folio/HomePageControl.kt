package com.mccal.folio

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Each page dot's share of the strip, in dp. */
internal const val PAGE_DOT_PITCH = 28
/** The widest the page control gets: about five 48 dp targets, as on iPhone. */
internal const val PAGE_CONTROL_MAX = 240

/**
 * Where a tap on the page control goes, as on iPhone: left of the current dot one page back, right of it one page on,
 * and on it nowhere (null). [x] is measured from the control's start edge; the dots are centered in [width].
 */
internal fun pageControlTap(x: Float, width: Float, pitch: Float, pages: Int, current: Int): Int? {
    val dot = (width - pages * pitch) / 2f + current * pitch
    val step = when { x < dot -> -1; x > dot + pitch -> 1; else -> return null }
    return (current + step).coerceIn(0, pages - 1).takeIf { it != current }
}

/**
 * Home's page control: the dots drawn by [dots], in one strip up to [PAGE_CONTROL_MAX] wide that takes the taps (A11Y-1).
 * TalkBack reads it once, "Page scrubber, Home page 2 of 4", and a swipe up or down changes the page (A11Y-5, A11Y-6).
 * [pages] counts the dots, the new page's plus included while editing; [homePages] the real ones.
 */
@Composable
internal fun HomePageControl(pages: Int, homePages: Int, current: Int, onPage: (Int) -> Unit, onLongPress: () -> Unit,
    modifier: Modifier = Modifier, dots: @Composable () -> Unit) {
    val now by rememberUpdatedState(current)
    val count by rememberUpdatedState(pages)
    val go by rememberUpdatedState(onPage)
    val hold by rememberUpdatedState(onLongPress)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val name = stringResource(R.string.page_scrubber)
    val overview = stringResource(R.string.page_overview)
    val where = when {
        current < homePages -> stringResource(R.string.home_page_1_d_of_2_d, current + 1, homePages)
        pages > homePages -> stringResource(R.string.new_home_page)
        else -> stringResource(R.string.all_apps_page)
    }
    val last = (pages - 1).coerceAtLeast(1)
    Box(modifier.height(FolioTouch.MIN.dp).widthIn(max = PAGE_CONTROL_MAX.dp).fillMaxWidth()
        .pointerInput(rtl) {
            detectTapGestures(onLongPress = { hold() }) { at ->
                val x = if (rtl) size.width - at.x else at.x
                pageControlTap(x, size.width.toFloat(), PAGE_DOT_PITCH.dp.toPx(), count, now)?.let(go)
            }
        }
        .semantics(mergeDescendants = true) {
            contentDescription = name
            stateDescription = where
            progressBarRangeInfo = ProgressBarRangeInfo(current.coerceIn(0, last).toFloat(), 0f..last.toFloat(), steps = (last - 1).coerceAtLeast(0))
            setProgress { target ->
                val page = target.roundToInt().coerceIn(0, pages - 1)
                if (page != current) go(page)
                true
            }
            onLongClick(overview) { hold(); true }
        }
        .testTag("home-page-control"), contentAlignment = Alignment.Center) { dots() }
}
