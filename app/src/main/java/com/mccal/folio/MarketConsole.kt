package com.mccal.folio

import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What a batch of Market changes is doing, line by line, the way Sileo shows an install. Every line is a step Folio
 * really took or the installer's own words: nothing is added for show, and nothing private (no file paths, no keys).
 *
 * Held by [MarketWork] until the next batch starts, so hiding the sheet, folding the phone or leaving the Market keeps
 * it, and Copy Log still works once the batch has finished.
 */
@Immutable
data class MarketConsole(
    val title: String,
    /** The step under way ("3 of 4: Glass Dock"), or, once it has stopped, why. */
    val now: String?,
    val stage: Stage,
    val state: State,
    val lines: List<Line>,
    /** How far through, 0 to 1. Downloading and checking is the first half, applying the second. */
    val progress: Float,
) {
    enum class Stage { DOWNLOAD, CHECK, APPLY, DONE }

    enum class State { RUNNING, DONE, STOPPED }

    enum class Kind { STEP, PLAIN, OK, WARN, ERROR }

    @Immutable
    data class Line(val text: String, val kind: Kind)

    val running: Boolean get() = state == State.RUNNING

    fun line(text: String, kind: Kind = Kind.PLAIN): MarketConsole = copy(lines = (lines + Line(text, kind)).takeLast(MAX_LINES))

    /**
     * A new step: it becomes [now] and its own line in the log. The strip and the bar only move forward, so a run of
     * small downloads, each downloaded then checked, never flicks the highlight back and forth.
     */
    fun step(stage: Stage, words: String, progress: Float): MarketConsole =
        copy(stage = forward(stage), now = words, progress = maxOf(this.progress, progress.coerceIn(0f, 1f))).line(words, Kind.STEP)

    /** [stage], unless the strip is already past it. */
    fun forward(stage: Stage): Stage = if (stage.ordinal > this.stage.ordinal) stage else this.stage

    fun finished(title: String): MarketConsole = copy(title = title, now = null, stage = Stage.DONE, state = State.DONE, progress = 1f)

    /** It stopped where it was: [stage] stays, so the strip shows which part it stopped in. */
    fun stopped(title: String, why: String?): MarketConsole = copy(title = title, now = why, state = State.STOPPED)

    /** The whole log as plain text, for Copy Log and a bug report. */
    fun text(): String = (listOf(title) + listOfNotNull(now) + lines.map { it.text }).joinToString("\n")

    companion object {
        /** Enough for the longest queue many times over; a log that grows without end would be a leak. */
        const val MAX_LINES = 300

        fun start(title: String): MarketConsole = MarketConsole(title, null, Stage.DOWNLOAD, State.RUNNING, emptyList(), 0f)
    }
}

/**
 * The console sheet. [onHide] closes it without stopping anything; the banner then shows the step and a Show button,
 * and keeps Show once the batch has finished. [onDone] is the Done button, which is finished with the log.
 * Nothing in it moves on its own except the log, which follows the newest line while the reader is at the bottom, and
 * under Reduce Motion it jumps there instead of scrolling. A reader who scrolls back keeps their place: new lines no
 * longer pull the log down, and a still Latest button (it appears, it never pulses) takes them back to the newest line
 * and starts following again. There is no cursor and nothing blinks or flashes.
 */
@Composable
internal fun MarketConsoleSheet(
    console: MarketConsole,
    canUndo: Boolean,
    backToReview: Boolean,
    onHide: () -> Unit,
    onDone: () -> Unit = onHide,
    onCopy: () -> Unit,
    onUndo: () -> Unit,
    onBackToReview: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = FolioSpace.XL.dp).testTag("market-console")) {
        // The title and the step under it are one polite announcement, so TalkBack hears each step once rather than
        // every log line. The log itself can still be read line by line.
        Column(
            Modifier.padding(top = FolioSpace.LARGE.dp).semantics(mergeDescendants = true) {
                heading()
                liveRegion = LiveRegionMode.Polite
            }.testTag("market-console-title"),
        ) {
            Text(console.title, color = Color.White, fontSize = FolioType.TITLE3.sp, fontWeight = FontWeight.SemiBold)
            console.now?.let { Text(it, color = Color.White.copy(alpha = .6f), fontSize = FolioType.COMPACT.sp) }
        }
        StageStrip(console, Modifier.padding(top = FolioSpace.MEDIUM.dp))
        // A plain bar set to where it is: no easing, no shimmer.
        Box(
            Modifier.padding(vertical = FolioSpace.MEDIUM.dp).fillMaxWidth().height(6.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = .12f))
                .clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo(console.progress, 0f..1f) },
        ) {
            Box(Modifier.fillMaxWidth(console.progress).fillMaxHeight().background(if (console.state == MarketConsole.State.STOPPED) FolioColors.RedOnDark else LocalAccent.current.fill))
        }
        val list = rememberLazyListState()
        // Following the newest line until the reader scrolls away from the bottom, and again once they come back to it.
        // Only their own drag decides: the log's scroll to a new line is not the reader moving.
        var following by remember { mutableStateOf(true) }
        val dragged by list.interactionSource.collectIsDraggedAsState()
        var readerMoved by remember { mutableStateOf(false) }
        // Following stops the moment they take hold of the log, not when their scroll settles: a line arriving while
        // they drag or while their fling runs would otherwise pull them back down to it.
        LaunchedEffect(dragged) {
            if (dragged) {
                readerMoved = true
                following = consoleFollows(atBottom = !list.canScrollForward, readerDragging = true)
            }
        }
        LaunchedEffect(list) {
            snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
                if (!scrolling && readerMoved) {
                    following = consoleFollows(atBottom = !list.canScrollForward, readerDragging = false)
                    readerMoved = false
                }
            }
        }
        val scope = rememberCoroutineScope()
        fun toLatest() {
            val last = console.lines.lastIndex
            if (last < 0) return
            scope.launch { if (reduceMotion) list.scrollToItem(last) else list.animateScrollToItem(last) }
        }
        // Keyed on the lines themselves, not their count: the log keeps the newest [MarketConsole.MAX_LINES], so once full
        // its count stops changing while lines still arrive.
        LaunchedEffect(console.lines) { if (following) toLatest() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(FolioRadius.CARD.dp))
                .background(FolioColors.SurfaceLowest).padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.MEDIUM.dp)
                .testTag("market-console-log"),
        ) {
            itemsIndexed(console.lines) { _, line ->
                Text(
                    line.text,
                    color = when (line.kind) {
                        MarketConsole.Kind.STEP -> FolioColors.LabelVariant
                        MarketConsole.Kind.PLAIN -> Color.White.copy(alpha = .85f)
                        MarketConsole.Kind.OK -> FolioColors.Green
                        MarketConsole.Kind.WARN -> FolioColors.Warning
                        MarketConsole.Kind.ERROR -> FolioColors.RedOnDark
                    },
                    fontSize = FolioType.FOOTNOTE.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
            }
        }
        // Shown only while the reader is away from the newest line and there is more below. It appears and goes; it
        // never slides, pulses or blinks.
        if (!following && list.canScrollForward) {
            val latest = stringResource(R.string.market_console_latest)
            Text(
                latest,
                color = Color.White, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = FolioSpace.SMALL.dp)
                    .clip(CircleShape).background(LocalAccent.current.fill)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.market_console_latest_action)) { following = true; toLatest() }
                    .heightIn(min = FolioTouch.MIN.dp).wrapContentHeight()
                    .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.SMALL.dp)
                    .testTag("market-console-latest"),
            )
        }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = FolioSpace.MEDIUM.dp),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) {
            when (console.state) {
                MarketConsole.State.RUNNING -> {
                    ConsoleButton(stringResource(R.string.market_console_hide), filled = false, tag = "market-console-hide", onClick = onHide)
                    ConsoleButton(stringResource(R.string.market_console_working), filled = true, enabled = false, tag = "market-console-working") {}
                }
                MarketConsole.State.DONE -> {
                    ConsoleButton(stringResource(R.string.market_console_copy_log), filled = false, tag = "market-console-copy", onClick = onCopy)
                    if (canUndo) ConsoleButton(stringResource(R.string.undo), filled = false, tag = "market-console-undo", onClick = onUndo)
                    ConsoleButton(stringResource(R.string.done), filled = true, tag = "market-console-done", onClick = onDone)
                }
                MarketConsole.State.STOPPED -> {
                    ConsoleButton(stringResource(R.string.market_console_copy_log), filled = false, tag = "market-console-copy", onClick = onCopy)
                    if (backToReview) ConsoleButton(stringResource(R.string.market_console_back_to_review), filled = true, tag = "market-console-review", onClick = onBackToReview)
                    else ConsoleButton(stringResource(R.string.done), filled = true, tag = "market-console-done", onClick = onDone)
                }
            }
        }
    }
}

/** Download, Check, Apply, Done: where the batch is, read by TalkBack as one sentence. */
@Composable
private fun StageStrip(console: MarketConsole, modifier: Modifier = Modifier) {
    val names = listOf(
        stringResource(R.string.market_console_stage_download),
        stringResource(R.string.market_console_stage_check),
        stringResource(R.string.market_console_stage_apply),
        stringResource(R.string.done),
    )
    val doneWord = stringResource(R.string.market_console_stage_finished)
    val nowWord = stringResource(R.string.market_console_stage_now)
    val stoppedWord = stringResource(R.string.market_console_stage_stopped)
    val laterWord = stringResource(R.string.market_console_stage_later)
    val at = console.stage.ordinal
    val states = MarketConsole.Stage.entries.map { stage ->
        when {
            console.state == MarketConsole.State.DONE || stage.ordinal < at -> doneWord
            stage.ordinal == at -> if (console.state == MarketConsole.State.STOPPED) stoppedWord else nowWord
            else -> laterWord
        }
    }
    val said = names.zip(states).joinToString { (name, state) -> "$name, $state" }
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said }.testTag("market-console-stages"), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        names.forEachIndexed { i, name ->
            val state = states[i]
            val (ink, ring) = when (state) {
                doneWord -> FolioColors.Green to null
                nowWord -> Color.White to LocalAccent.current.fill
                stoppedWord -> FolioColors.RedOnDark to FolioColors.RedOnDark
                else -> Color.White.copy(alpha = .42f) to null
            }
            Text(
                name, color = ink, fontSize = FolioType.CAPTION.sp, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                    .background(ring?.copy(alpha = .22f) ?: FolioColors.SurfaceCard)
                    .padding(vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ConsoleButton(label: String, filled: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = when {
            !enabled -> Color.White.copy(alpha = .4f)
            filled -> Color.White
            else -> LocalAccent.current.ink
        },
        fontSize = FolioType.CALLOUT.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .then(if (filled) Modifier.background(if (enabled) LocalAccent.current.fill else Color.White.copy(alpha = .12f)) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = FolioRow.ACTION.dp).wrapContentHeight().padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.MEDIUM.dp)
            .testTag(tag),
    )
}

/**
 * Whether the log follows new lines: never while the reader has hold of it, and once their own scroll settles only
 * at the bottom. Anywhere else their place is kept until they come back down or press Latest.
 */
internal fun consoleFollows(atBottom: Boolean, readerDragging: Boolean): Boolean = atBottom && !readerDragging

/** The title of a batch that stopped: "Nothing changed" only when everything it changed came back. */
internal fun stoppedTitle(notBack: List<String>): Int =
    if (notBack.isEmpty()) R.string.market_console_nothing_changed else R.string.market_console_not_all_back
