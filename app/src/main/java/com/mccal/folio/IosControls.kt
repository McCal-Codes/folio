package com.mccal.folio

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** iOS switch: 51×31 green track with a white thumb that springs across. */
@Composable
internal fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    val reduce = LocalReduceMotion.current
    val track by animateColorAsState(if (checked) FolioColors.GreenLight else FolioColors.TrackOff, label = "switch track")
    val target = if (checked) 20.dp else 0.dp
    val offset by animateDpAsState(target, FolioMotion.spring(FolioMotion.calm(FolioMotion.Control, LocalReduceMotion.current)), label = "switch thumb")
    // The thumb widens a little while a finger is on it and while it travels (motion pass), anchored to the side it came from.
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val squished = FolioMotion.v2 && !reduce && enabled && (pressed || offset != target)
    val thumb by animateDpAsState(if (squished) 27.dp * SWITCH_SQUISH else 27.dp, FolioMotion.spring(FolioMotion.calm(FolioMotion.Quick, reduce)), label = "switch squish")
    Box(modifier.minimumInteractiveComponentSize()
        .toggleable(checked, interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current,
            enabled = enabled, role = Role.Switch, onValueChange = {
            haptic.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onCheckedChange(it)
        }), contentAlignment = Alignment.Center) {
        Box(Modifier.size(51.dp, 31.dp).clip(CircleShape).background(track).padding(FolioSpace.HAIR.dp)) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((offset - (thumb - 27.dp) * (offset / 20.dp)).roundToPx(), 0) }
                .size(thumb, 27.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

/** How much wider the switch thumb gets while pressed or moving. */
internal const val SWITCH_SQUISH = 1.15f

/** How tall a chip's pill is drawn; its touch target is [FolioTouch.MIN] around it (A11Y-1). */
internal const val CHIP_HEIGHT = 36
/** An unselected chip's fill and outline: the surface's ink at these strengths over the surface. */
internal const val CHIP_FILL_ALPHA = .08f
internal const val CHIP_RING_ALPHA = .5f

/**
 * Folio's choice chip: one of a group, read by TalkBack as a radio button. Drawn in the surface's text color [ink]
 * (LocalContentColor, which every Folio surface sets): a faint fill and outline of it, filled with it when selected.
 * A chip that runs an action instead is an [IosChipButton].
 */
@Composable
internal fun IosChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier,
    ink: Color = androidx.compose.material3.LocalContentColor.current) {
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    ChipPill(selected, ink, null, source, modifier.selectable(selected, interactionSource = source, indication = null, role = Role.RadioButton, onClick = onClick), label)
}

/** A chip that does something (Choose Picture, Done) rather than choosing: read as a button, never selected. [filled] marks the main action. */
@Composable
internal fun IosChipButton(onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, filled: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, ink: Color = androidx.compose.material3.LocalContentColor.current) {
    val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    ChipPill(filled, ink, icon, source, modifier.clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick), label)
}

/** The pill both chips draw, centered in a 48 dp target; the ripple stays on the pill. A weight or width given to the chip reaches the pill. */
@Composable
private fun ChipPill(filled: Boolean, ink: Color, icon: androidx.compose.ui.graphics.vector.ImageVector?,
    source: androidx.compose.foundation.interaction.MutableInteractionSource, modifier: Modifier, label: @Composable () -> Unit) {
    val text = if (ink.luminance() < .5f) Color.White else Color.Black
    val background by animateColorAsState(if (filled) ink else ink.copy(alpha = CHIP_FILL_ALPHA), label = "chip")
    val ring by animateColorAsState(if (filled) ink.copy(alpha = 0f) else ink.copy(alpha = CHIP_RING_ALPHA), label = "chip ring")
    val content by animateColorAsState(if (filled) text else ink, label = "chip text")
    val shape = RoundedCornerShape(FolioRadius.CONTROL.dp)
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center, propagateMinConstraints = true) {
        Row(Modifier.heightIn(min = CHIP_HEIGHT.dp).clip(shape).background(background).border(1.dp, ring, shape)
            .indication(source, androidx.compose.foundation.LocalIndication.current)
            .padding(horizontal = FolioSpace.COMFY.dp, vertical = FolioSpace.SMALL.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp, Alignment.CenterHorizontally)) {
            icon?.let { androidx.compose.material3.Icon(it, null, Modifier.size(16.dp), tint = content) }
            androidx.compose.material3.ProvideTextStyle(TextStyle(color = content, fontSize = FolioType.COMPACT.sp,
                fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal)) { label() }
        }
    }
}

/**
 * The unfilled part of a slider's track. At .22 white it was about 2 to 1 against the dark settings card, under the 3 to 1 that
 * a control's edge needs to be seen (WCAG 1.4.11); .34 is about 3 to 1, still a quiet line beside the white thumb.
 */
internal const val SLIDER_TRACK_ALPHA = .34f

/** iOS slider: thin track filled in system blue with a round white thumb. */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun IosSlider(value: Float, onValueChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float>, label: String, modifier: Modifier = Modifier,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null, enabled: Boolean = true) {
    val interaction = interactionSource ?: androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Slider(value, onValueChange, modifier.semantics { contentDescription = label }, enabled = enabled, valueRange = valueRange, interactionSource = interaction,
        thumb = { Box(Modifier.size(28.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape)) },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = SLIDER_TRACK_ALPHA))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(LocalAccent.current.fill))
            }
        })
}

/** The field's wash of the ink, and the ink's strength for its magnifier, placeholder and clear button, as measured on the panel by LibraryLayoutTest. */
internal const val SEARCH_FIELD_ALPHA = .12f
internal const val SEARCH_HINT_ALPHA = .85f

/** iOS search field: frosted rounded capsule, magnifier, placeholder and a clear button. */
@Composable
internal fun IosSearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier, ink: Color = Color.White, onSearch: (() -> Unit)? = null) {
    // 40 dp at the normal text size, taller only when larger text needs it (A11Y-12). The row is as tall as its
    // content (IntrinsicSize.Min), so the clear button's fillMaxHeight fills the field, not the space around it.
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(ink.copy(alpha = SEARCH_FIELD_ALPHA))
        .heightIn(min = 40.dp).height(IntrinsicSize.Min).padding(start = FolioSpace.COMPACT.dp, end = FolioSpace.HAIR.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Search, null, tint = ink.copy(alpha = SEARCH_HINT_ALPHA), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            // The placeholder is drawn inside the field, so TalkBack takes it as the field's name. Beside the field it
            // lay under it, and Compose leaves a covered node out of what TalkBack sees: a nameless "Edit box".
            androidx.compose.foundation.text.BasicTextField(query, onQuery, fieldModifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(color = ink, fontSize = FolioType.BODY.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(ink),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() }),
                decorationBox = { field ->
                    Box {
                        // At large text sizes a long hint ends in "…" instead of stopping mid-word.
                        if (query.isEmpty()) androidx.compose.material3.Text(placeholder, color = ink.copy(alpha = SEARCH_HINT_ALPHA), fontSize = FolioType.BODY.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        field()
                    }
                })
        }
        // The row's height comes from its text, so this only widens the target: nothing drawn moves (A11Y-1).
        if (query.isNotEmpty()) Box(Modifier.width(FolioTouch.MIN.dp).fillMaxHeight().clip(androidx.compose.foundation.shape.CircleShape).clickable { onQuery("") },
            contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Cancel, stringResource(R.string.clear_search), tint = ink.copy(alpha = SEARCH_HINT_ALPHA), modifier = Modifier.size(20.dp))
        }
    }
}

/** iOS blue (or red) text action row inside a grouped list. */
@Composable
internal fun IosActionRow(text: String, tag: String? = null, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (destructive) FolioColors.RedOnDark else LocalAccent.current.ink
    androidx.compose.material3.Text(text, color = if (enabled) color else Color.White.copy(alpha = .3f), fontSize = FolioType.BODY.sp,
        modifier = Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).settingsFocus(text).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = FolioSpace.LARGE.dp, vertical = 13.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier))
}

/**
 * One choice in an iOS selection list: its label, and a checkmark on the one in use. A radio button to TalkBack.
 * Tapping the chosen row does nothing, so a repeat tap doesn't rewrite what's saved (as [IosMenuRow] guards too),
 * unless [reselect] says the chosen one still has something to ask. [detail] is a line under the label, in
 * [detailColor]. No inset of its own: the card it sits in provides it.
 */
@Composable
internal fun IosCheckRow(
    text: String, selected: Boolean, onClick: () -> Unit, tag: String? = null,
    detail: String? = null, detailColor: Color = FolioColors.SecondaryLabel, reselect: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).selectable(selected, role = Role.RadioButton) { if (!selected || reselect) onClick() }
        .then(if (tag != null) Modifier.testTag(tag) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        if (detail == null) androidx.compose.material3.Text(text, color = Color.White, fontSize = FolioType.BODY.sp, modifier = Modifier.weight(1f))
        else Column(Modifier.weight(1f).padding(vertical = FolioSpace.SMALL.dp)) {
            androidx.compose.material3.Text(text, color = Color.White, fontSize = FolioType.BODY.sp)
            androidx.compose.material3.Text(detail, color = detailColor, fontSize = FolioType.FOOTNOTE.sp)
        }
        if (selected) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Check, null,
            tint = LocalAccent.current.ink, modifier = Modifier.size(20.dp))
    }
}

/** A row that opens another page, like iOS Settings: label, current value and a chevron. */
@Composable
internal fun IosNavRow(text: String, value: String?, onClick: () -> Unit, tag: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).settingsFocus(text).clickable(role = Role.Button, onClick = onClick)
        .then(if (tag != null) Modifier.testTag(tag) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        LabelValueLayout(Modifier.weight(1f),
            label = { androidx.compose.material3.Text(text, color = Color.White, fontSize = FolioType.BODY.sp) },
            value = { value?.let { androidx.compose.material3.Text(it, color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp) } })
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .3f), modifier = Modifier.mirroredForRtl())
    }
}

/** Used when haptic feedback is turned off in settings. */
/**
 * What a haptic means rather than which buzz it is, so the same moment always feels the same (INT-14). Call
 * `haptic.perform(FolioHaptic.Step)`; the Haptics switch still turns every one off, through [NoHaptics].
 */
internal enum class FolioHaptic(val type: HapticFeedbackType) {
    /** Picked something up, or a menu opened from a long press. */
    PickedUp(HapticFeedbackType.LongPress),
    /** Crossed one step: a page, a drop target, a picker value. */
    Step(HapticFeedbackType.SegmentTick),
    /** A continuous scrub, like the dock's magnification. */
    Scrub(HapticFeedbackType.SegmentFrequentTick),
    /** Something light opened from a swipe, like an app's panel. */
    Open(HapticFeedbackType.ContextClick),
    /** Committed: dropped, sent, done. */
    Commit(HapticFeedbackType.Confirm),
    /** Refused, or something removed: a full dock, a locked Focus, an app taken off Home. */
    Refuse(HapticFeedbackType.Reject),
    /** A gesture went past its threshold and did its thing. */
    GestureDone(HapticFeedbackType.GestureEnd),
    ToggleOn(HapticFeedbackType.ToggleOn),
    ToggleOff(HapticFeedbackType.ToggleOff),
}

internal fun androidx.compose.ui.hapticfeedback.HapticFeedback.perform(meaning: FolioHaptic) = performHapticFeedback(meaning.type)

internal object NoHaptics : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/**
 * iOS-style Reduce Motion: Folio's own switch (Settings › Accessibility) or Android's "Remove animations" (animator
 * duration scale 0). No wiggling, no sliding pages, no fold blur; surfaces fade in where they land ([rememberReducedFade])
 * and switches stop without overshoot ([FolioMotion.calm]). With Remove animations Compose also ends every animation at
 * once, so the fades show as cuts there, as Android asks. Read once per composition of the provider.
 */
internal val LocalReduceMotion = androidx.compose.runtime.staticCompositionLocalOf { false }

internal fun reduceMotionEnabled(context: android.content.Context): Boolean =
    runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
        .getOrDefault(1f) == 0f

/**
 * Folio's own Reduce Motion switch (the saved settings), or Android's Remove animations: what MainActivity gives every screen.
 * For a window that is its own activity and so outside that composition.
 */
internal fun reduceMotionPreferred(context: android.content.Context): Boolean =
    reduceMotionEnabled(context) || FolioSettingsBridge.reduceMotion(context)

/**
 * iOS pop-up button row (Settings' "Menu" style): the title on the left, the current choice on the right with ⌃⌄, and a
 * tap opens a compact menu of choices under it with a checkmark on the current one. Use for three or more choices.
 */
@Composable
internal fun <T> IosMenuRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier, tag: String? = null, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val current = options.firstOrNull { it.first == selected }?.second ?: ""
    Row(modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).settingsFocus(title).clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = stringResource(R.string.choose_1_s, title)) { open = true }
        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
        .androidxAlpha(if (enabled) 1f else .4f), verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        LabelValueLayout(Modifier.weight(1f), label = { androidx.compose.material3.Text(title, color = Color.White, fontSize = FolioType.BODY.sp) }) {
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text(current, color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.UnfoldMore, null, tint = Color.White.copy(alpha = .4f),
                    modifier = Modifier.padding(start = FolioSpace.HAIR.dp).size(18.dp))
            }
            FolioMenuPopup(open, onDismiss = { open = false }, tag = tag) {
                    options.forEachIndexed { index, (value, label) ->
                        if (index > 0) androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = .1f), thickness = .5.dp)
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable {
                            haptic.perform(FolioHaptic.Step); open = false; if (value != selected) onSelect(value)
                        }.padding(horizontal = FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
                            // iOS menus mark the choice with a leading checkmark and keep the labels lined up.
                            Box(Modifier.size(24.dp), contentAlignment = Alignment.CenterStart) {
                                if (value == selected) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Check, null,
                                    tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                            androidx.compose.material3.Text(label, color = Color.White, fontSize = FolioType.BODY.sp)
                        }
                    }
            }
        }
        }
    }
}

/**
 * Whether a row's trailing value goes on its own line under the label: when the label's widest word ([labelLongestWord])
 * and the value ([value]) cannot share a line [room] wide, so the label would have to break inside a word to keep the
 * value beside it. Every unit is the same (px).
 */
internal fun valueGoesUnder(labelLongestWord: Int, value: Int, room: Int): Boolean = value > 0 && labelLongestWord + value > room

/**
 * A Settings row's label and its trailing value. They share a line, the label taking the room the value leaves and
 * wrapping between words, until even the label's widest word does not fit beside the value ([valueGoesUnder]); then
 * the value moves under the label, at its start, so a label never breaks inside a word ("Searc" / "h with" at 200%).
 */
@Composable
internal fun LabelValueLayout(modifier: Modifier = Modifier, label: @Composable () -> Unit, value: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(contents = listOf(label, value), modifier = modifier) { (labels, values), constraints ->
        val room = constraints.maxWidth
        val valueNeed = values.maxOfOrNull { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) } ?: 0
        val longestWord = labels.maxOfOrNull { it.minIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) } ?: 0
        val under = constraints.hasBoundedWidth && valueGoesUnder(longestWord, valueNeed, room)
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val valuePlaced = values.map { it.measure(loose) }
        val valueW = valuePlaced.maxOfOrNull { it.width } ?: 0
        val labelRoom = if (under || !constraints.hasBoundedWidth) loose else loose.copy(maxWidth = (room - valueW).coerceAtLeast(0))
        // Beside the value the label fills the rest of the line, as a weighted Text did, so the value sits at the end.
        val labelPlaced = labels.map { it.measure(if (under || !constraints.hasBoundedWidth) labelRoom else labelRoom.copy(minWidth = labelRoom.maxWidth)) }
        val labelW = labelPlaced.maxOfOrNull { it.width } ?: 0
        val labelH = labelPlaced.maxOfOrNull { it.height } ?: 0
        val valueH = valuePlaced.maxOfOrNull { it.height } ?: 0
        val width = if (constraints.hasBoundedWidth) room else labelW + valueW
        val height = (if (under) labelH + valueH else maxOf(labelH, valueH)).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            if (under) {
                labelPlaced.forEach { it.placeRelative(0, 0) }
                valuePlaced.forEach { it.placeRelative(0, labelH) }
            } else {
                val line = maxOf(labelH, valueH)
                labelPlaced.forEach { it.placeRelative(0, (line - it.height) / 2) }
                valuePlaced.forEach { it.placeRelative(width - it.width, (line - it.height) / 2) }
            }
        }
    }
}

/**
 * The shell every Folio pop-up menu shares: Android's anchored menu doing the placing and the dismissing, wearing
 * Folio's dark iOS surface. It hangs under the control that opened it, flips above it near the bottom of the window,
 * stays inside the window, sizes itself to its rows from 200 dp up to the window less its margins, scrolls when there are more rows than
 * there's room for (a folder on a page of twelve offers a row per page), grows from the corner it was opened at the
 * way iOS's menus do, and closes on a tap outside it or on Back. Use it with [MenuRow] items for a menu of actions,
 * as the folder panel does.
 *
 * It was hand-placed until 0.6.7 (#117): a `Popup` aligned to the window's top end whose content filled the window
 * and then centered itself in it, so the menu appeared in the middle of the screen instead of on its row, and its
 * window, as big as the screen and transparent everywhere the menu wasn't, swallowed every tap meant to close it.
 *
 * ADP-12: a menu anchored to its control is clear of a half-open hinge because the control is. Settings puts its
 * divider on the crease and the folder panel steps off it, and a menu hangs from the control's edge into the panel
 * the control is already on. Displacing the menu away from its control instead is what caused #117.
 */
@Composable
internal fun FolioMenuPopup(expanded: Boolean, onDismiss: () -> Unit, tag: String? = null, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.material3.DropdownMenu(expanded, onDismiss,
        // As wide as its longest choice needs, from 200 dp up to the window less a margin each side; longer wraps between words.
        modifier = Modifier.widthIn(min = 200.dp, max = maxOf(200f, menuWidthRange(200f, androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat(), 12f).endInclusive).dp).then(if (tag != null) Modifier.testTag("$tag-menu") else Modifier),
        shape = RoundedCornerShape(FolioRadius.CARD.dp), containerColor = FolioColors.MenuSurface,
        tonalElevation = 0.dp, shadowElevation = 24.dp,
        border = androidx.compose.foundation.BorderStroke(.5.dp, Color.White.copy(alpha = .12f)),
        content = content)
}

/**
 * Flips a directional glyph (a back chevron, a row's disclosure chevron) in a right-to-left layout, the way iOS
 * mirrors its own. Only for glyphs that mean "back" or "into": an arrow tied to a physical edge or to Folio's fixed
 * page order stays as it is (A11Y-17).
 */
internal fun Modifier.mirroredForRtl(): Modifier = composed {
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl)
        graphicsLayer { scaleX = -1f } else this
}

/** How much weight a [FolioButton] carries, the way iOS's filled, tinted and plain buttons do. */
internal enum class FolioButtonStyle { FILLED, TONAL, PLAIN }

/**
 * Folio's button: a rounded iOS button instead of Material's. Use this rather than `Button`, `OutlinedButton` or
 * `FilledTonalButton` (docs/standards/design.md, DES-10). [FolioButtonStyle.FILLED] is the one thing a screen most
 * wants you to do, TONAL sits beside it, and PLAIN is a link-weight action.
 */
@Composable
internal fun FolioButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: FolioButtonStyle = FolioButtonStyle.FILLED,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    tag: String? = null,
    enabled: Boolean = true,
) {
    val accent = LocalAccent.current
    val ink = if (style == FolioButtonStyle.FILLED) Color.White else accent.ink
    val background = when (style) {
        FolioButtonStyle.FILLED -> accent.fill
        FolioButtonStyle.TONAL -> Color.White.copy(alpha = .12f)
        FolioButtonStyle.PLAIN -> Color.Transparent
    }
    Row(
        modifier
            .clip(RoundedCornerShape(FolioRadius.CARD.dp))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            // 48 dp tall, so a finger has the whole button rather than just its text (A11Y-1).
            .heightIn(min = FolioRow.ACTION.dp)
            .padding(horizontal = 18.dp, vertical = FolioSpace.MEDIUM.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .androidxAlpha(if (enabled) 1f else .4f),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            androidx.compose.material3.Icon(it, null, tint = ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(FolioSpace.SNUG.dp))
        }
        // No maxLines: at 200% text, or in a language with longer words, the label wraps and the button grows
        // rather than losing its end to an ellipsis (A11Y-12).
        androidx.compose.material3.Text(
            text, color = ink, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/**
 * iOS segmented control: one rounded track with a sliding thumb behind the chosen option. Use for two or three short choices.
 * The track is 36 dp at the default text size and grows with the labels: at 200% text a label wraps between words to a second
 * line and every segment takes the taller height (A11Y-12), instead of a fixed 36 dp cutting the second line off.
 */
@Composable
internal fun <T> IosSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tag: String? = null) {
    val haptic = LocalHapticFeedback.current
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = SEGMENT_HEIGHT.dp).clip(RoundedCornerShape(FolioRadius.SEGMENT.dp))
        .background(Color.White.copy(alpha = .12f)).padding(FolioSpace.HAIR.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier)) {
        val segment = maxWidth / options.size
        val x by animateDpAsState(segment * index, FolioMotion.spring(FolioMotion.calm(FolioMotion.Control, LocalReduceMotion.current)), label = "segment")
        // matchParentSize: the thumb is as tall as the track, whatever height the labels gave it. It sizes the box around the thumb, not
        // the thumb: on the thumb itself it also took the track's width, so the highlight ran from the chosen option to the end.
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.roundToPx(), 0) }.width(segment).fillMaxHeight().testTag(SEGMENT_THUMB_TAG)
                .shadow(2.dp, RoundedCornerShape(FolioRadius.SEGMENT_THUMB.dp)).clip(RoundedCornerShape(FolioRadius.SEGMENT_THUMB.dp)).background(FolioColors.SegmentThumb))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = SEGMENT_HEIGHT.dp - FolioSpace.HAIR.dp * 2).height(IntrinsicSize.Min)) {
            options.forEach { (value, label) ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(FolioRadius.SEGMENT_THUMB.dp))
                    .selectable(value == selected, role = Role.RadioButton) {
                        if (value != selected) { haptic.perform(FolioHaptic.Step); onSelect(value) }
                    }.padding(horizontal = FolioSpace.TINY.dp, vertical = FolioSpace.TINY.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Text(label, color = Color.White, fontSize = FolioType.FOOTNOTE.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = if (value == selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

/** The highlight behind the chosen option, for tests. */
internal const val SEGMENT_THUMB_TAG = "segmented-thumb"

/** The segmented control's height at the default text size, in dp. */
private const val SEGMENT_HEIGHT = 36

private fun Modifier.androidxAlpha(alpha: Float) = graphicsLayer { this.alpha = alpha }
