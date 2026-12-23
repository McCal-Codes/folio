package com.mccal.folio

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The posture's name, as StandBy 2's editor shows it. */
@get:StringRes
internal val StandByPosture.label: Int
    get() = when (this) {
        StandByPosture.BOOK -> R.string.standby2_posture_book
        StandByPosture.TABLETOP -> R.string.standby2_posture_tabletop
        StandByPosture.TENT -> R.string.standby2_posture_tent
        StandByPosture.LANDSCAPE -> R.string.standby2_posture_landscape
        StandByPosture.PORTRAIT -> R.string.standby2_posture_portrait
    }

private enum class EditTab(@StringRes val label: Int) {
    STYLE(R.string.style), FONT(R.string.clock_font), COLOR(R.string.color), SIZE(R.string.size)
}

/**
 * The controls for changing the clock on the StandBy screen itself. They take the half the cards were in, so nothing covers the
 * clock that is being changed. [onPick] gets one change at a time, to keep as a draft: only [onDone] saves, and [onCancel] forgets.
 *
 * [styleOf] is how another clock would look if it were picked: each keeps its own color and font. [sample] draws it for the rows to
 * show small. It is the real clock in its real style, so a sample can't differ from what you get.
 */
@Composable
internal fun StandByEditPanel(
    posture: StandByPosture,
    style: StandByStyle,
    styleOf: (StandByClockLook) -> StandByStyle,
    onPick: (Pair<String, String>) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    sample: @Composable (StandByStyle) -> Unit,
) {
    var tab by remember { mutableStateOf(EditTab.STYLE) }
    Column(
        modifier.padding(FolioSpace.MEDIUM.dp),
        verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.CenterVertically),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            EditButton(stringResource(R.string.cancel), primary = false, onCancel)
            Text(
                stringResource(R.string.standby2_editing, stringResource(posture.label)),
                Modifier.weight(1f).semantics { heading() },
                color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            EditButton(stringResource(R.string.standby2_done), primary = true, onDone)
        }
        // The names under the samples grow with the phone's text size, and the row grows with them.
        val label = with(LocalDensity.current) { (FolioType.FOOTNOTE * LABEL_LINE).sp.toDp() } + FolioSpace.TINY.dp
        BoxWithConstraints(
            Modifier.weight(1f, fill = false).fillMaxWidth().height(TILE_HEIGHT.dp + label),
            contentAlignment = Alignment.Center,
        ) {
            // A short window (a flip's cover screen) gets shorter samples rather than ones cut off at the bottom.
            val tileHeight = (maxHeight - label).coerceIn(MIN_TILE_HEIGHT.dp, TILE_HEIGHT.dp)
            // A new tab crossfades in place (the row keeps its height), instead of swapping in one frame.
            ContentSwap(tab, "standby-edit-tab") { shownTab -> when (shownTab) {
                EditTab.STYLE -> StandBySamples(STANDBY_CLOCK_STYLES, style.clock, tileHeight, { onPick(StandByProfiles.pickClock(posture, it)) }) {
                    sample(styleOf(it))
                }
                EditTab.FONT ->
                    if (style.clock in StandByProfiles.CLOCKS_WITH_FONTS) {
                        StandBySamples(StandByFont.entries.map { it to it.label }, style.font, tileHeight, { onPick(StandByProfiles.pickFont(posture, style.clock, it)) }) {
                            sample(style.copy(font = it))
                        }
                    } else {
                        Text(stringResource(R.string.standby2_own_digits), color = Color.White.copy(alpha = .8f), fontSize = FolioType.SUBHEAD.sp, textAlign = TextAlign.Center)
                    }
                EditTab.COLOR -> Colors(style.color) { onPick(StandByProfiles.pickColor(posture, style.clock, it)) }
                EditTab.SIZE -> Size(style.sizePercent) { onPick(StandByProfiles.pickSize(posture, style.clock, it)) }
            } }
        }
        IosSegmented(EditTab.entries.map { it to stringResource(it.label) }, tab, { tab = it }, tag = "standby-edit-tabs")
    }
}

@Composable
private fun EditButton(text: String, primary: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = FolioTouch.MIN.dp)
            .clip(CircleShape)
            .background(if (primary) FolioColors.BlueDeep else Color.White.copy(alpha = .16f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = FolioSpace.LARGE.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A row of choices, each drawn as the clock would look with it, scrolled so the chosen one is in view. */
@Composable
internal fun <T> StandBySamples(choices: List<Pair<T, Int>>, selected: T, height: Dp = TILE_HEIGHT.dp, onPick: (T) -> Unit, content: @Composable (T) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current
    val at = choices.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val row = rememberLazyListState(initialFirstVisibleItemIndex = (at - 1).coerceAtLeast(0))
    LaunchedEffect(at) {
        val target = (at - 1).coerceAtLeast(0)
        if (reduceMotion) row.scrollToItem(target) else row.animateScrollToItem(target)
    }
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), row, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp, Alignment.CenterHorizontally)) {
        itemsIndexed(choices) { _, (choice, label) ->
            val on = choice == selected
            val shape = RoundedCornerShape(FolioRadius.CARD.dp)
            Column(
                Modifier.width(TILE_WIDTH.dp).clip(shape).selectable(on, role = Role.RadioButton) {
                    if (!on) { haptic.perform(FolioHaptic.Step); onPick(choice) }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth().height(height).clip(shape).background(Color.Black)
                        .border(if (on) 2.dp else 1.dp, if (on) FolioColors.Blue else Color.White.copy(alpha = .28f), shape)
                        .padding(FolioSpace.SMALL.dp)
                        .clearAndSetSemantics { }, // the label below already names it
                    contentAlignment = Alignment.Center,
                ) {
                    // Still samples: twelve sweeping second hands and pulsing colons in a row would be noise, and a battery cost.
                    CompositionLocalProvider(LocalReduceMotion provides true, LocalStandBySteady provides true, LocalStandBySample provides true) {
                        Box(Modifier.scaledToFit()) { content(choice) }
                    }
                }
                Text(
                    stringResource(label), Modifier.padding(top = FolioSpace.TINY.dp),
                    color = if (on) Color.White else Color.White.copy(alpha = .8f), fontSize = FolioType.FOOTNOTE.sp,
                    lineHeight = (FolioType.FOOTNOTE * LABEL_LINE).sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Colors(selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
        STANDBY_CLOCK_COLORS.forEach { swatch -> StandByColorDot(swatch.color, stringResource(swatch.nameRes), swatch.id == selected) { onPick(swatch.id) } }
    }
}

/** One color to choose, ringed while it is [on]. [icon] marks a dot that isn't one fixed color, and [again] is for tapping it when it's chosen. */
@Composable
internal fun StandByColorDot(color: Color, name: String, on: Boolean, icon: ImageVector? = null, again: () -> Unit = {}, onPick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier
            .size(FolioTouch.MIN.dp).clip(CircleShape)
            .selectable(on, role = Role.RadioButton) { if (on) again() else { haptic.perform(FolioHaptic.Step); onPick() } }
            .semantics { contentDescription = name }
            .padding(FolioSpace.TINY.dp)
            .then(if (on) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .padding(FolioSpace.SNUG.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = if (color.alpha > .5f && color.luminance() > .18f) Color.Black else Color.White)
    }
}

@Composable
private fun Size(percent: Int, onPick: (Int) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            NumberFormat.getPercentInstance().format(percent / 100.0),
            color = Color.White, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold,
        )
        IosSlider(
            percent.toFloat(),
            { value ->
                val step = (value / StandByProfiles.SIZE_STEP).roundToInt() * StandByProfiles.SIZE_STEP
                if (step != percent) { haptic.perform(FolioHaptic.Step); onPick(step) }
            },
            StandByProfiles.SIZES.first.toFloat()..StandByProfiles.SIZES.last.toFloat(),
            stringResource(R.string.size),
            Modifier.testTag("standby-edit-size"),
        )
    }
}

/** Measures its content at full size, then draws it as small as it has to be to fit. Never larger. */
private fun Modifier.scaledToFit() = layout { measurable, constraints ->
    val full = measurable.measure(Constraints())
    val fit = minOf(1f, constraints.maxWidth / full.width.coerceAtLeast(1).toFloat(), constraints.maxHeight / full.height.coerceAtLeast(1).toFloat())
    val width = (full.width * fit).roundToInt()
    val height = (full.height * fit).roundToInt()
    layout(width, height) { full.placeWithLayer((width - full.width) / 2, (height - full.height) / 2) { scaleX = fit; scaleY = fit } }
}

private const val TILE_WIDTH = 104
private const val TILE_HEIGHT = 76
private const val MIN_TILE_HEIGHT = 36
/** A line of the name under a sample, in text sizes: room for letters that hang below the line. */
private const val LABEL_LINE = 1.5f
