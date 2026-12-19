package com.mccal.folio

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import kotlin.math.roundToInt

/**
 * What you can change about StandBy 2, each with a button under the preview. [options] are the settings its panel holds, so every
 * setting has one place and a new one only has to be named here. Tapping the same part on the drawn phone opens it too.
 */
internal enum class StandByPart(@StringRes val label: Int, val icon: ImageVector, val options: List<String>) {
    CLOCK(R.string.standby2_clock, Icons.Rounded.Schedule, listOf("clock", "cityOne", "cityTwo", "amPm", "steady")),
    COLOR(R.string.color, Icons.Rounded.Palette, listOf("clockColor", "tentColor", "nightColor")),
    LIGHT(R.string.standby2_part_light, Icons.Rounded.Lightbulb, listOf("tentLight", "tentBrightness", "tentRoom", "tentOff", "ambientLamp")),
    NIGHT(R.string.standby2_preview_night, Icons.Rounded.Bedtime, listOf("nightMode", "nightStart", "nightEnd", "nightAlarm", "nightBrightness", "sunrise")),
    CARDS(R.string.standby2_cards, Icons.Rounded.ViewAgenda, listOf("player", "upNext", "infoCards", "timers", "notif"));

    companion object {
        /** The part [option] belongs to, or null for a setting that isn't about the look and has a card of its own. */
        fun of(option: String) = entries.firstOrNull { option in it.options }
    }
}

/** Whether this phone can do what [option] is about. StandBy sees a tent by the hinge's angle, so its light needs the sensor. */
internal fun standByOptionFits(context: android.content.Context, option: String): Boolean = when {
    option == "tentRoom" -> hasHinge(context) && hasLightSensor(context)
    option.startsWith("tent") -> hasHinge(context)
    option == "amPm" -> !android.text.format.DateFormat.is24HourFormat(context)
    else -> true
}

/** This scene, turned to where [part] can be seen on a phone that can make [postures]. */
internal fun StandByPreviewScene.facing(part: StandByPart, postures: List<StandByPosture>): StandByPreviewScene = when (part) {
    StandByPart.CLOCK, StandByPart.COLOR -> copy(time = StandByPreviewTime.DAY)
    StandByPart.LIGHT -> copy(time = StandByPreviewTime.DAY, posture = if (StandByPosture.TENT in postures) StandByPosture.TENT else posture)
    StandByPart.NIGHT -> copy(time = StandByPreviewTime.NIGHT)
    StandByPart.CARDS -> copy(time = StandByPreviewTime.DAY, card = if (card == StandByPreviewCard.NONE) StandByPreviewCard.MONTH else card)
}

/** StandBy 2's look: the phone, five buttons, and the few settings of the one you picked. [onSet] saves one setting. */
@Composable
internal fun StandBySettings(state: LauncherState, scroll: ScrollState, onSet: (option: String, value: String) -> Unit) {
    // A color being dragged shows on the phone at once and is saved when the finger lifts.
    var draft by remember { mutableStateOf<Pair<String, String>?>(null) }
    val options = draft?.let { (id, value) -> TweakOptions.set(state.tweakOptions, STANDBY2_ID, id, value) } ?: state.tweakOptions
    // On a screen StandBy 2 is turned off for, too.
    val config = resolveStandByConfig(state.copy(tweakOptions = options), gateOpen = true).copy(activePackage = true)
    val preview = rememberStandByPreviewState()
    var part by rememberSaveable { mutableStateOf(StandByPart.CLOCK) }
    // All of Light is about the second screen a phone that folds has.
    val context = LocalContext.current
    val parts = remember { StandByPart.entries.filter { it != StandByPart.LIGHT || hasHinge(context) } }
    val open = { next: StandByPart ->
        if (next in parts) {
            part = next
            preview.scene = preview.scene.facing(next, preview.body.postures)
        }
    }
    // Found with Settings search: open the part its row is on, so there is a row to scroll to.
    val resources = context.resources
    LaunchedEffect(SettingsFocus.label) {
        val label = SettingsFocus.label ?: return@LaunchedEffect
        TweakOptions.of(STANDBY2_ID).firstOrNull { resources.getString(it.label) == label }?.let { StandByPart.of(it.id) }?.let(open)
    }
    StandByPreviewArea(config, scroll, preview, onPart = open) {
        PictureTabs(parts, part, { open(it) }, { stringResource(it.label) }, { "standby-part-${it.name.lowercase()}" }) { item, ink ->
            Icon(item.icon, null, tint = ink)
        }
        val reduceMotion = LocalReduceMotion.current
        val fade = FolioMotion.fade(reduceMotion, 180)
        SettingsCard(null) {
            AnimatedContent(part, transitionSpec = {
                fadeIn(fade) togetherWith fadeOut(fade) using SizeTransform { _, _ -> if (reduceMotion) snap() else FolioMotion.spring(FolioMotion.Glide) }
            }, label = "standby part") { shown ->
                Column(Modifier.testTag("standby-panel-${shown.name.lowercase()}")) {
                    PartSettings(shown, preview.scene.posture, config, options, onSet) { draft = it }
                }
            }
        }
    }
}

@Composable
private fun PartSettings(part: StandByPart, posture: StandByPosture, config: StandByEffectiveConfig, options: Map<String, Map<String, String>>,
    onSet: (String, String) -> Unit, onDraft: (Pair<String, String>?) -> Unit) {
    val context = LocalContext.current
    val hinge = remember { hasHinge(context) }
    val style = StandByProfiles.style(config.saved, posture, config.clockLook, config.clockColor)
    for (option in TweakOptions.of(STANDBY2_ID).filter { it.id in part.options && standByOptionFits(context, it.id) && standByOptionApplies(options, it.id) }) {
        val value = TweakOptions.value(options, STANDBY2_ID, option.id)
        val set = { next: String -> onSet(option.id, next) }
        val label = stringResource(option.label)
        val tag = "tweak-option-$STANDBY2_ID-${option.id}"
        when {
            option is TweakOption.Toggle -> SettingsSwitch(label, value == TweakOptions.ON, { set(if (it) TweakOptions.ON else TweakOptions.OFF) }, tag)
            option is TweakOption.Own && option.kind == OwnKind.TIME -> TweakTimeRow(label, value, tag, onSet = set)
            option is TweakOption.Own && option.kind == OwnKind.CITY ->
                TweakCityRow(label, value, stringResource(R.string.automatic).takeIf { option.default.isEmpty() }, tag, onSet = set)
            option !is TweakOption.Choice -> Unit
            option.id == "clock" -> ClockRow(posture, style, config, set)
            part == StandByPart.COLOR -> ColorRow(option, if (option.id == "clockColor") style.color else value, style.color, tag, set) { next ->
                onDraft(next?.let { option.id to it })
            }
            option.id == "tentBrightness" || option.id == "nightBrightness" -> StepRow(option, value, tag, set)
            else -> IosMenuRow(label, option.choices.map { (stored, text) -> stored to stringResource(text) }, value, set, tag = tag)
        }
    }
    when (part) {
        StandByPart.CLOCK -> CardNote(stringResource(R.string.standby2_every_posture))
        StandByPart.LIGHT -> if (hinge) {
            CardNote(stringResource(R.string.standby2_tent_slide_note))
            if (tentFollowsRoom(config) && standByOptionFits(context, "tentRoom")) CardNote(stringResource(R.string.standby2_tent_room_note))
            CardNote(stringResource(R.string.standby2_tent_light_note))
            if (TweakOptions.value(options, STANDBY2_ID, "tentOff") == "0") CardNote(stringResource(R.string.standby2_tent_never_note))
        }
        StandByPart.NIGHT -> {
            if (standByOptionApplies(options, "nightAlarm") && TweakOptions.on(options, STANDBY2_ID, "nightAlarm")) CardNote(stringResource(R.string.standby2_night_alarm_note))
            CardNote(stringResource(R.string.standby2_night_brightness_note))
        }
        StandByPart.COLOR -> if (hinge && tentFollowsAlbum(config)) CardNote(stringResource(R.string.standby2_tent_album_note))
        StandByPart.CARDS -> Unit
    }
}

/** Every clock, drawn by StandBy in the color and font it would have in [posture]. */
@Composable
private fun ClockRow(posture: StandByPosture, style: StandByStyle, config: StandByEffectiveConfig, onSet: (String) -> Unit) {
    val tick by rememberMinuteTick()
    val now = displayNow(tick)
    Column(Modifier.padding(vertical = FolioSpace.SNUG.dp).testTag("tweak-option-$STANDBY2_ID-clock")) {
        StandBySamples(STANDBY_CLOCK_STYLES, style.clock, onPick = { onSet(it.name.lowercase()) }) { look ->
            val worn = StandByProfiles.style(config.saved + StandByProfiles.pickClock(posture, look), posture, config.clockLook, config.clockColor)
            StandByClockDrawing(worn, now, standByClockColor(worn.color), Color.White.copy(alpha = .6f), false, FolioColors.SecondaryBackground)
        }
    }
}

/** A setting's colors as dots, with the chosen one named beside the title. A setting that takes any color ends with a + for one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorRow(option: TweakOption.Choice, value: String, clock: String, tag: String, onSet: (String) -> Unit, onDraft: (String?) -> Unit) {
    val label = stringResource(option.label)
    val own = parseHex(value)
    var picking by rememberSaveable(option.id) { mutableStateOf(false) }
    val album = rememberAlbumLight(option.choices.any { it.first == TENT_ALBUM })
    val colorOf = { id: String ->
        when (option.id) {
            "nightColor" -> standByNightPalette(id).text
            "tentColor" -> if (id == TENT_ALBUM && album == null) NO_COLOR_YET else tentLightColor(id, clock, album)
            else -> standByClockColor(id)
        }
    }
    Column(Modifier.fillMaxWidth().settingsFocus(label).padding(vertical = FolioSpace.SNUG.dp).testTag(tag)) {
        Row {
            Text(label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.BODY.sp)
            Text(option.choices.firstOrNull { it.first == value }?.let { stringResource(it.second) } ?: own?.let(::hexOf).orEmpty(),
                color = Color.White.copy(alpha = .6f), fontSize = FolioType.BODY.sp)
        }
        FlowRow(Modifier.fillMaxWidth().selectableGroup()) {
            option.choices.forEach { (id, name) ->
                // Two dots aren't a fixed color, so they wear what they follow: the clock or the music.
                val follows = when (id) { "clock" -> Icons.Rounded.Schedule; TENT_ALBUM -> Icons.Rounded.MusicNote; else -> null }
                StandByColorDot(colorOf(id), stringResource(name), id == value, follows) { picking = false; onSet(id) }
            }
            if (option.anyColor) StandByColorDot(if (own != null) colorOf(value) else NO_COLOR_YET, stringResource(R.string.standby2_any_color),
                own != null, Icons.Rounded.Add, again = { picking = !picking }) { picking = true; onSet(hexOf(colorOf(value).toArgb())) }
        }
        if (picking && own != null) FolioColorPicker(own, { onDraft(hexOf(it)) }, { onDraft(null); onSet(hexOf(it)) },
            suggestions = emptyList(), saved = emptyList(), recent = emptyList(), onSave = null, onDropper = null, readable = null)
    }
}

/** A dot that has no color to show: no song is playing, or none was mixed. */
private val NO_COLOR_YET = Color.White.copy(alpha = .14f)

/** A brightness on a slider that stops at the values [option] has, so a save stays one that an older Folio knows. */
@Composable
private fun StepRow(option: TweakOption.Choice, value: String, tag: String, onSet: (String) -> Unit) {
    val percent = remember { NumberFormat.getPercentInstance() }
    TweakSliderRow(stringResource(option.label), option.choices.mapNotNull { (stored, _) -> stored.toIntOrNull()?.let { stored to percent.format(it / 100.0) } }, value, tag, onSet = onSet)
}

/** A setting on a slider that stops at each of [stops]: the value that is stored, and the words for it. */
@Composable
internal fun TweakSliderRow(label: String, stops: List<Pair<String, String>>, value: String, tag: String, enabled: Boolean = true, onSet: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val now = stops.indexOfFirst { it.first == value }.let { if (it < 0) stops.lastIndex else it }
    Column(Modifier.settingsFocus(label).padding(top = FolioSpace.COMPACT.dp, bottom = FolioSpace.HAIR.dp)) {
        Row {
            Text(label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.BODY.sp)
            Text(stops[now].second, color = Color.White.copy(alpha = .6f), fontSize = FolioType.BODY.sp)
        }
        IosSlider(now.toFloat(), { at ->
            val next = at.roundToInt().coerceIn(stops.indices)
            if (next != now) { haptic.perform(FolioHaptic.Step); onSet(stops[next].first) }
        }, 0f..stops.lastIndex.toFloat(), label, Modifier.testTag(tag), enabled = enabled)
    }
}
