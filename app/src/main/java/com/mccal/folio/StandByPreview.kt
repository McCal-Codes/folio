package com.mccal.folio

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import kotlin.math.roundToInt

/*
 * StandBy in its own settings, on a drawing of the phone ([PhoneView]) standing the way you pick. The screens are StandBy's own clock
 * and cards, so a setting looks here as it will look there. What they show is made up (a song, a timer, an alarm): the preview reads no
 * notifications or sensors and presses nothing. [StandByFullScreen] is the real StandBy.
 */

internal enum class StandByPreviewTime(@StringRes val label: Int) {
    DAY(R.string.standby2_preview_day), NIGHT(R.string.standby2_preview_night), ALARM(R.string.standby2_preview_before_alarm),
    ALONE(R.string.standby2_preview_alone)
}

internal enum class StandByPreviewCard(@StringRes val label: Int) {
    NONE(R.string.standby2_preview_clock_only), MONTH(R.string.standby2_preview_calendar), MUSIC(R.string.music), TIMER(R.string.timer), ALARM(R.string.alarm)
}

internal data class StandByPreviewScene(
    val posture: StandByPosture,
    val time: StandByPreviewTime = StandByPreviewTime.DAY,
    val card: StandByPreviewCard = StandByPreviewCard.NONE,
    /** Show what waiting notifications look like. Only while their settings are being changed. */
    val notifs: Boolean = false,
)

/** This scene, turned to show the StandBy 2 options that just [changed]. A pose the phone can't make ([postures]) is never picked. */
internal fun StandByPreviewScene.showing(changed: Set<String>, postures: List<StandByPosture>): StandByPreviewScene {
    fun pose(want: StandByPosture) = if (want in postures) want else posture
    // Done in StandBy's editor saves several at once, all for one pose ("tent.clock").
    postures.firstOrNull { p -> changed.any { it.startsWith("${p.name.lowercase()}.") } }
        ?.let { return copy(posture = it, time = StandByPreviewTime.DAY) }
    val one = changed.singleOrNull()
    if (one == "notif" || one?.startsWith("dot") == true) return copy(notifs = true, card = if (card == StandByPreviewCard.NONE) StandByPreviewCard.MONTH else card)
    if (one == "idle" || one?.startsWith("dim") == true) return copy(time = StandByPreviewTime.ALONE)
    return when (one) {
        "clock", "clockColor" -> copy(time = StandByPreviewTime.DAY)
        "player" -> copy(card = StandByPreviewCard.MUSIC)
        "timers" -> copy(card = StandByPreviewCard.TIMER)
        "infoCards" -> copy(card = StandByPreviewCard.MONTH)
        "ambientLamp" -> copy(posture = pose(StandByPosture.TABLETOP), time = StandByPreviewTime.DAY)
        "tentLight", "tentColor", "tentBrightness" -> copy(posture = pose(StandByPosture.TENT), time = StandByPreviewTime.DAY)
        "nightMode", "nightColor", "nightBrightness" -> copy(time = StandByPreviewTime.NIGHT)
        "sunrise" -> copy(time = StandByPreviewTime.ALARM)
        else -> this
    }
}

/** The cards StandBy would show for [asked] with these settings: a card that is off leaves the calendar, if that is on. */
internal fun standByPreviewCards(asked: StandByPreviewCard, config: StandByEffectiveConfig): List<StandByPreviewCard> {
    val month = listOf(StandByPreviewCard.MONTH).filter { config.infoCards }
    return when (asked) {
        StandByPreviewCard.NONE -> emptyList()
        StandByPreviewCard.MUSIC -> if (config.playerStyle == StandByPlayerStyle.OFF) month else listOf(asked)
        StandByPreviewCard.TIMER -> if (config.timersBesideMedia) listOf(asked) + month else month
        else -> month
    }
}

/** How bright the face is drawn, from 0 to 1, as StandBy itself would have it. */
internal fun standByPreviewBrightness(night: Boolean, sunrise: Boolean, card: StandByPreviewCard, nightPercent: Int): Float = when {
    !night -> 1f
    card == StandByPreviewCard.ALARM -> ALARM_NIGHT_PERCENT / 100f
    sunrise -> maxOf(nightPercent, 70) / 100f
    else -> nightPercent.coerceIn(0, 100) / 100f
}

/** What the preview shows now, on this phone. */
@Stable
internal class StandByPreviewState(body: PhoneBody, scene: StandByPreviewScene) {
    var body by mutableStateOf(body)
    var scene by mutableStateOf(scene)
}

@Composable
internal fun rememberStandByPreviewState(): StandByPreviewState {
    val body = rememberPhoneBody()
    val first = if (StandByPosture.TENT in body.postures) StandByPosture.TENT else StandByPosture.LANDSCAPE
    return rememberSaveable(body.kind, saver = Saver<StandByPreviewState, ArrayList<String>>(
        save = { arrayListOf(it.scene.posture.name, it.scene.time.name, it.scene.card.name) },
        restore = { (pose, time, card) ->
            StandByPreviewState(body, StandByPreviewScene(StandByPosture.valueOf(pose), StandByPreviewTime.valueOf(time), StandByPreviewCard.valueOf(card)))
        },
    )) { StandByPreviewState(body, StandByPreviewScene(first)) }.also { it.body = body }
}

/**
 * The preview at the top of StandBy 2's page: pick a pose, and the phone folds into it. It stays in view, smaller, while [scroll] moves
 * the settings [under] it, and turns to show the one you change. [onPart] is told which part of StandBy was tapped on the phone. Emits
 * straight into the page's column, which is what it stays on top of.
 */
@Composable
internal fun StandByPreviewArea(config: StandByEffectiveConfig, scroll: ScrollState, state: StandByPreviewState = rememberStandByPreviewState(),
    onPart: ((StandByPart) -> Unit)? = null, under: @Composable () -> Unit = {}) {
    var shown by remember { mutableStateOf(config.saved) }
    LaunchedEffect(config.saved) {
        val changed = (shown.keys + config.saved.keys).filterTo(mutableSetOf()) { shown[it] != config.saved[it] }
        shown = config.saved
        if (changed.isNotEmpty()) state.scene = state.scene.showing(changed, state.body.postures)
    }
    var full by rememberSaveable { mutableStateOf(false) }
    StandByPoseTabs(state.body, state.scene.posture, { state.scene = state.scene.copy(posture = it) })
    KeptInView(scroll) { StandByPreview(state.body, state.scene, config, Modifier.fillMaxSize(), onPart) }
    under()
    SettingsCard(null) {
        IosMenuRow(stringResource(R.string.standby2_preview_time), StandByPreviewTime.entries.map { it to stringResource(it.label) }, state.scene.time,
            { state.scene = state.scene.copy(time = it) }, tag = "standby-preview-time")
        IosMenuRow(stringResource(R.string.showing), StandByPreviewCard.entries.map { it to stringResource(it.label) }, state.scene.card,
            { state.scene = state.scene.copy(card = it) }, tag = "standby-preview-card")
        if (onPart != null) CardNote(stringResource(R.string.standby2_tap_part))
        CardAction(stringResource(R.string.standby2_preview_full_screen), Modifier.testTag("standby-preview-full")) { full = true }
    }
    if (full) StandByFullScreen(state, config) { full = false }
}

/** The poses this phone can make, each with a small drawing of it. */
@Composable
internal fun StandByPoseTabs(body: PhoneBody, selected: StandByPosture, onSelect: (StandByPosture) -> Unit, modifier: Modifier = Modifier) =
    PictureTabs(body.postures, selected, onSelect, { stringResource(it.label) }, { "standby-pose-${it.name.lowercase()}" }, modifier) { posture, ink ->
        Canvas(Modifier.fillMaxWidth().height(34.dp)) { phoneGlyph(body, posture, ink, lerp(Color.Black, ink, .3f)) }
    }

/** A row of buttons to pick one of [items], each a small [picture] over its name. */
@Composable
internal fun <T> PictureTabs(items: List<T>, selected: T, onSelect: (T) -> Unit, name: @Composable (T) -> String, tag: (T) -> String,
    modifier: Modifier = Modifier, picture: @Composable (T, ink: Color) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).background(FolioColors.SecondaryBackground)
        .padding(FolioSpace.TINY.dp).selectableGroup()) {
        items.forEach { item ->
            val on = item == selected
            val ink = if (on) Color.White else lerp(FolioColors.SecondaryBackground, Color.White, .6f)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(FolioRadius.GROUP.dp))
                    .background(if (on) FolioColors.SegmentThumb.copy(alpha = .6f) else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) {
                        if (!on) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(item) }
                    }
                    .testTag(tag(item)).padding(horizontal = FolioSpace.HAIR.dp, vertical = FolioSpace.COMPACT.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
            ) {
                picture(item, ink)
                Text(name(item), color = ink, fontSize = FolioType.CAPTION.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

/**
 * A place in a scrolling page whose [content] shrinks to a smaller size at the top, instead of leaving, once the page scrolls past it.
 * On a screen too short to share, it scrolls away like everything else.
 */
@Composable
internal fun KeptInView(scroll: ScrollState, content: @Composable () -> Unit) {
    var top by remember { mutableIntStateOf(0) }
    // Inside a ContentSwap its parent is the swap, not the page: add how far down the page the swap is.
    val above = LocalSwapTop.current
    BoxWithConstraints(Modifier.fillMaxWidth().zIndex(1f).onPlaced { top = it.positionInParent().y.roundToInt() }) {
        Box(Modifier.fillMaxWidth().height(standByPreviewHeight(maxWidth, LocalConfiguration.current.screenHeightDp.dp)).layout { measurable, constraints ->
            val kept = standByPreviewKept(scroll.viewportSize.toDp())?.roundToPx()
            val past = if (kept == null) 0 else (scroll.value - top - above()).coerceAtLeast(0)
            val tall = if (kept == null) constraints.maxHeight else maxOf(constraints.maxHeight - past, minOf(kept, constraints.maxHeight))
            val stage = measurable.measure(Constraints.fixed(constraints.maxWidth, tall))
            layout(constraints.maxWidth, constraints.maxHeight) { stage.place(0, past) }
        }) { content() }
    }
}

/** How tall the preview is at first, on a page [width] wide: never so tall that a [screen] lying on its side can't show all of it. */
internal fun standByPreviewHeight(width: Dp, screen: Dp): Dp = minOf(width * .74f, screen * .45f).coerceIn(160.dp, 340.dp)

/** How tall it stays at the top of a page with [viewport] of height, or null where that would leave too little room for the settings. */
internal fun standByPreviewKept(viewport: Dp): Dp? = if (viewport < 480.dp) null else (viewport * .24f).coerceIn(124.dp, 190.dp)

/** The phone standing as [scene] says, with StandBy on it. Drag it sideways to look around it, or tap a part for [onPart]. */
@Composable
internal fun StandByPreview(body: PhoneBody, scene: StandByPreviewScene, config: StandByEffectiveConfig, modifier: Modifier = Modifier,
    onPart: ((StandByPart) -> Unit)? = null) {
    val reduceMotion = LocalReduceMotion.current
    val style = StandByProfiles.style(config.saved, scene.posture, config.clockLook, config.clockColor)
    val palette = standByNightPalette(config.nightColor)
    val alone = scene.time == StandByPreviewTime.ALONE
    val night = scene.time != StandByPreviewTime.DAY && !alone && config.nightMode != StandByNightMode.NEVER
    val rises = scene.time == StandByPreviewTime.ALARM && config.sunriseBeforeAlarm
    val fade = FolioMotion.fade(reduceMotion, PREVIEW_FADE_MS)
    val nightness by animateFloatAsState(if (night) 1f else 0f, fade, label = "preview night")
    val sunrise = animateFloatAsState(if (rises) 1f else 0f, fade, label = "preview sunrise")
    val dim = animateFloatAsState(if (alone && config.idle == StandByIdle.DARK) 0f else standByPreviewBrightness(night, rises, scene.card, config.nightBrightnessPercent), fade, label = "preview dim")
    val clockInk = lerp(lerp(standByClockColor(style.color), palette.clock, nightness), FolioColors.StandBySunrise, sunrise.value)

    // The light under a tent, and the glow StandBy has while the phone is half open.
    val lit = scene.posture == StandByPosture.TENT && tentLightOn(config)
    val album = rememberAlbumLight(lit && tentFollowsAlbum(config))
    val light = if (lit) tentLightShown(tentLampOf(config, album).copy(sunrise = if (rises) 1f else 0f), if (night) 1f else 0f, palette.clock) else Color.Black
    val glows = config.ambientLamp && (scene.posture == StandByPosture.TABLETOP || scene.posture == StandByPosture.BOOK)
    val colorFade = if (reduceMotion) snap<Color>() else tween(FolioMotion.fadeMs(PREVIEW_FADE_MS))
    val inside by animateColorAsState(light, colorFade, label = "preview light")
    val table = animateColorAsState(if (lit) onTable(light) else if (glows) clockInk.copy(alpha = .3f) else Color.White.copy(alpha = .1f), colorFade, label = "preview table")

    // Five springs, and the phone folds. Nothing recomposes for it: the angles are read while drawing.
    val pose = phonePose(body, scene.posture)
    val spring = if (reduceMotion) snap<Float>() else FolioMotion.spring(FolioMotion.Glide)
    val roll = animateFloatAsState(pose.roll, spring, label = "preview roll")
    val cover = animateFloatAsState(pose.cover, spring, label = "preview cover")
    val back = animateFloatAsState(pose.back, spring, label = "preview back")
    val yaw = animateFloatAsState(pose.yaw, spring, label = "preview yaw")
    val pitch = animateFloatAsState(pose.pitch, spring, label = "preview pitch")
    var turn by remember { mutableFloatStateOf(0f) }
    var stage by remember { mutableStateOf(IntSize.Zero) }
    val view = remember(body) {
        derivedStateOf {
            val room = Size(stage.width.toFloat(), stage.height.toFloat())
            PhoneView(body, PhonePose(roll.value, cover.value, back.value, yaw.value + turn, pitch.value), room, room.minDimension * PREVIEW_MARGIN)
        }
    }

    val says = listOf(R.string.standby2_preview, scene.posture.label, scene.time.label, scene.card.label).map { stringResource(it) }.joinToString(", ")
    Box(
        modifier.onSizeChanged { stage = it }.clip(RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).background(FolioColors.StandByBg)
            .testTag("standby-preview").clearAndSetSemantics { contentDescription = says },
    ) {
        Box(Modifier.matchParentSize().drawBehind {
            drawRect(Brush.radialGradient(listOf(FolioColors.SecondaryBackground, Color.Transparent), Offset(center.x, size.height * .4f), size.maxDimension * .6f))
            tablePool(view.value, body.long * 1.15f, table.value)
        })
        CompositionLocalProvider(LocalReduceMotion provides true, LocalStandBySteady provides true, LocalStandBySized provides true,
            LocalStandByClockWords provides config.clockWords, LocalDensity provides Density(LocalDensity.current.density, 1f)) {
            val inks = PreviewInks(clockInk, lerp(Color.White, palette.text, nightness), lerp(Color.White.copy(alpha = .6f), palette.soft, nightness),
                lerp(FolioColors.SecondaryBackground, palette.card, nightness), inside)
            // The far half first. Only one is ever in front of the other, and it is the one with the outside screen.
            for (half in listOf(1, 0)) {
                Box(Modifier.matchParentSize().drawBehind { phoneHalf(view.value, body, half) })
                PhoneScreen.entries.filter { it.half == half }.forEach { screen ->
                    OnScreen(body, screen, { view.value }) {
                        Crossfade(Triple(scene.posture, scene.card, alone && config.idle == StandByIdle.DIM), animationSpec = fade, label = "preview face") { (posture, card, dims) ->
                            PreviewScreen(body, screen, posture, if (dims) StandByPreviewCard.NONE else card, config, inks, night, dims, scene.notifs, { sunrise.value }, { dim.value })
                        }
                    }
                }
            }
        }
        val haptic = LocalHapticFeedback.current
        val tapped by rememberUpdatedState(onPart)
        var held by remember { mutableStateOf<Pair<PhoneScreen, Rect>?>(null) }
        val outline by animateFloatAsState(if (held == null) 0f else 1f, FolioMotion.fade(reduceMotion, 160), label = "preview outline")
        // Kept while the outline fades, or it would have nothing left to fade.
        val outlined = remember { mutableStateOf(held) }.also { last -> held?.let { last.value = it } }.value
        // Over the picture, so its buttons can't be pressed. Up and down still scroll the page. For a screen reader, the buttons under
        // the picture do the same as a tap on it.
        Box(Modifier.matchParentSize().then(if (onPart == null) Modifier else Modifier.pointerInput(body, scene.posture, scene.card) {
            detectTapGestures(
                onPress = { at ->
                    held = view.value.partAt(at, body, scene.posture, scene.card)?.let { it.screen to it.area }
                    tryAwaitRelease()
                    held = null
                },
                onTap = { at -> view.value.partAt(at, body, scene.posture, scene.card)?.let { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); tapped?.invoke(it.part) } },
            )
        }).drawBehind {
            val (screen, area) = outlined ?: return@drawBehind
            val now = view.value
            if (outline <= 0f || !now.seen(screen) || now.unit <= 0f) return@drawBehind
            drawIntoCanvas { canvas ->
                canvas.within(now.onScreen(screen)) {
                    val line = 2.dp.toPx() / now.unit
                    val ring = area.deflate(BEZEL + line)
                    drawRoundRect(Color.White.copy(alpha = outline), ring.topLeft, ring.size, CornerRadius(body.corner * .6f), Stroke(line))
                }
            }
        }.draggable(
            rememberDraggableState { turn = (turn + it * .12f).coerceIn(-PREVIEW_TURN, PREVIEW_TURN) }, Orientation.Horizontal,
            onDragStopped = { animate(turn, 0f, animationSpec = spring) { value, _ -> turn = value } },
        ))
    }
}

/** [light] as it falls on the table: as bright as it is, but see-through rather than dark, since the table isn't black. */
private fun onTable(light: Color): Color {
    val peak = maxOf(light.red, light.green, light.blue)
    return if (peak <= 0f) Color.Transparent else Color(light.red / peak, light.green / peak, light.blue / peak, peak * .85f)
}

private const val PREVIEW_FADE_MS = 350
/** The room left around the phone, as a share of the stage's shorter side. */
private const val PREVIEW_MARGIN = .1f
/** How far a drag turns the phone, in degrees. */
private const val PREVIEW_TURN = 34f

/** Lays [content] out at the screen's own size and draws it where [screen] is in the picture, unless that screen faces away. */
@Composable
private fun OnScreen(body: PhoneBody, screen: PhoneScreen, view: () -> PhoneView, content: @Composable () -> Unit) {
    val shape = remember(body, screen) { phoneScreenShape(body, screen) }
    Box(
        Modifier.layout { measurable, constraints ->
            val face = measurable.measure(Constraints.fixed(body.long.dp.roundToPx(), body.half.dp.roundToPx()))
            layout(constraints.maxWidth, constraints.maxHeight) { face.place(0, 0) }
        }.drawWithContent {
            val now = view()
            if (!now.seen(screen) || now.unit <= 0f) return@drawWithContent
            drawIntoCanvas { canvas ->
                canvas.within(now.onScreen(screen)) {
                    canvas.clipPath(shape)
                    canvas.save()
                    canvas.scale(1f / density, 1f / density)
                    drawContent()
                    canvas.restore()
                    canvas.phoneCameras(body, screen)
                }
            }
        },
    ) { content() }
}

private class PreviewInks(val clock: Color, val ink: Color, val soft: Color, val card: Color, val light: Color)

/**
 * What [screen] shows in [posture]. A phone that is closed, or open flat, has one whole face, which on a flat phone runs across both
 * halves of the drawing. Half folded, the clock has one half and everything else the other.
 */
@Composable
private fun PreviewScreen(body: PhoneBody, screen: PhoneScreen, posture: StandByPosture, card: StandByPreviewCard, config: StandByEffectiveConfig, inks: PreviewInks,
    night: Boolean, dims: Boolean, notifs: Boolean, sunrise: () -> Float, dim: () -> Float) {
    val (closed, standing, whole, wide, tall) = faceOf(body, posture)
    if (closed != (screen == PhoneScreen.OUTSIDE)) {
        Box(Modifier.fillMaxSize().background(if (posture == StandByPosture.TENT) inks.light else Color.Black))
        return
    }
    val style = StandByProfiles.style(config.saved, posture, config.clockLook, config.clockColor)
    val tick by rememberMinuteTick()
    val now = displayNow(tick)
    val flat = posture == StandByPosture.TABLETOP
    // Made up, like everything the preview shows.
    val waiting = previewNotifs(config)
    val clock = @Composable { room: Modifier ->
        if (dims) StandByDimFace(now, style, standByDimColor(inks.clock, DIM_CLOCK), standByDimColor(Color.White, DIM_TEXT), false, config.markShapes,
            standByDimFacts(config, false, DeviceStatus(battery = 83, charging = true), standByAlarmText(nextMorning(now)), listOf(R.string.standby2_sample_song, R.string.standby2_sample_artist).map { stringResource(it) }.joinToString(" · "), waiting), null, room)
        else Box(room.padding(FolioSpace.LARGE.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.clockSize(style.sizePercent, true)) { StandByClockDrawing(style, now, inks.clock, inks.soft, night, inks.card) }
        }
    }
    val rest = @Composable { room: Modifier ->
        when (card) {
            StandByPreviewCard.NONE -> Unit
            StandByPreviewCard.ALARM -> {
                val buttons = listOf(AlarmButton(0, stringResource(R.string.alarm_snooze), true), AlarmButton(1, stringResource(R.string.alarm_stop), false))
                StandByAlarmPanel(RingingAlarm("preview", "", "", buttons, true), false, night, inks.ink, inks.soft, inks.card,
                    room.focusProperties { canFocus = false }) { }
            }
            else -> StandByRoom(room, FolioSpace.COMFY) {
                if (!flat) InfoChip(Icons.Rounded.BatteryChargingFull, "83%", inks.ink, inks.soft) // english-only
                PreviewCards(card, now, config, inks, night, flat)
                if (notifs && waiting.totalCount > 0) StandByNotifRow(waiting, inks.soft, night, config.markShapes)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize((if (standing) body.half else body.long).dp, (if (standing) body.long else body.half).dp)
            .graphicsLayer { rotationZ = if (standing) 90f else 0f }
            .wrapContentSize(if (screen == PhoneScreen.INSIDE_BACK) AbsoluteAlignment.BottomRight else AbsoluteAlignment.TopLeft, unbounded = true)
            .size(wide.dp, tall.dp)) {
            if (sunrise() > 0f && (whole || screen != PhoneScreen.INSIDE_BACK)) StandBySunriseOverlay(sunrise())
            Box(Modifier.fillMaxSize().padding(clearOfCamera(body, screen, standing, whole, wide, tall)).graphicsLayer { alpha = dim() }) {
                when {
                    !whole && screen == PhoneScreen.INSIDE_BACK -> rest(Modifier.fillMaxSize())
                    !whole || card == StandByPreviewCard.NONE -> clock(Modifier.fillMaxSize())
                    // A ringing alarm goes under the clock, and so does everything on a screen that isn't wide.
                    stacked(card, wide, tall) -> Column(Modifier.fillMaxSize()) {
                        clock(Modifier.weight(1f).fillMaxWidth())
                        rest(Modifier.weight(1f).fillMaxWidth())
                    }
                    else -> Row(Modifier.fillMaxSize()) {
                        clock(Modifier.weight(1f).fillMaxHeight())
                        rest(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

/** Seven in the morning, for the preview's alarm. */
private fun nextMorning(now: LocalDateTime): Long =
    now.toLocalDate().plusDays(1).atTime(7, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

/** What StandBy would show of three notifications: a message, a mail and a missed call, or every type that has a mark. */
internal fun previewNotifs(config: StandByEffectiveConfig): StandByNotifSummary = when (config.notifMode) {
    StandByNotifMode.OFF -> StandByNotifSummary()
    StandByNotifMode.COUNT_ONLY -> StandByNotifSummary(totalCount = 3)
    StandByNotifMode.COLORS -> StandByNotifSummary(totalCount = 3, dotColors = listOf(FolioColors.Green, FolioColors.Blue, FolioColors.Orange).map { it.toArgb() })
    StandByNotifMode.TYPES -> StandByAppType.entries.filter { it in config.markTypes }.let { StandByNotifSummary(totalCount = it.size, types = it) }
}

/** StandBy's face on a phone: [closed] is on the outside screen, [whole] is one face rather than one half each for the clock and the rest. */
internal data class StandByFaceShape(val closed: Boolean, val standing: Boolean, val whole: Boolean, val wide: Float, val tall: Float)

internal fun faceOf(body: PhoneBody, posture: StandByPosture): StandByFaceShape {
    val flat = posture == StandByPosture.LANDSCAPE || posture == StandByPosture.PORTRAIT
    val closed = posture == StandByPosture.TENT || (body.kind == PhoneKind.FOLD && flat)
    val deep = if (flat && !closed) body.half * 2 else body.half
    // With the hinge standing up, a screen is drawn on its side.
    val standing = phonePose(body, posture).roll != 0f
    return StandByFaceShape(closed, standing, closed || flat, if (standing) deep else body.long, if (standing) body.long else deep)
}

private fun stacked(card: StandByPreviewCard, wide: Float, tall: Float) = card == StandByPreviewCard.ALARM || wide < tall * SIDE_BY_SIDE_RATIO

/** A part of StandBy as it is in the picture: on [screen], in [area] of it, in the space of [PhoneView.onScreen]. */
internal data class PartInPicture(val part: StandByPart, val screen: PhoneScreen, val area: Rect)

/** Every part that shows in [posture] with [card], nearest screens first. */
internal fun standByPartsShown(body: PhoneBody, posture: StandByPosture, card: StandByPreviewCard): List<PartInPicture> {
    val face = faceOf(body, posture)
    val all = Rect(0f, 0f, body.long, body.half)
    val screens = if (face.closed) listOf(PhoneScreen.OUTSIDE) else listOf(PhoneScreen.INSIDE_COVER, PhoneScreen.INSIDE_BACK)
    val parts = when {
        !face.whole -> listOf(PartInPicture(StandByPart.CLOCK, PhoneScreen.INSIDE_COVER, all), PartInPicture(StandByPart.CARDS, PhoneScreen.INSIDE_BACK, all))
            .filter { it.part == StandByPart.CLOCK || card != StandByPreviewCard.NONE }
        card == StandByPreviewCard.NONE -> screens.map { PartInPicture(StandByPart.CLOCK, it, all) }
        else -> {
            val over = stacked(card, face.wide, face.tall)
            val first = if (over) Rect(0f, 0f, face.wide, face.tall / 2) else Rect(0f, 0f, face.wide / 2, face.tall)
            val second = if (over) first.translate(0f, face.tall / 2) else first.translate(face.wide / 2, 0f)
            listOf(StandByPart.CLOCK to first, StandByPart.CARDS to second).flatMap { (part, upright) ->
                screens.map { screen ->
                    val past = if (screen == PhoneScreen.INSIDE_BACK) body.half else 0f
                    // A face on its side: down the face is back along the hinge, and across it is away from the hinge.
                    val area = if (face.standing) Rect(body.long - upright.bottom, upright.left - past, body.long - upright.top, upright.right - past)
                        else upright.translate(0f, -past)
                    PartInPicture(part, screen, area.intersect(all))
                }.filter { it.area.width > 0f && it.area.height > 0f }
            }
        }
    }
    val light = if (posture != StandByPosture.TENT) emptyList() else listOf(PhoneScreen.INSIDE_COVER, PhoneScreen.INSIDE_BACK).map { PartInPicture(StandByPart.LIGHT, it, all) }
    return parts + light
}

/** The part of StandBy at [at] (px) in this picture of [body], or null for the table and the phone's edges. */
internal fun PhoneView.partAt(at: Offset, body: PhoneBody, posture: StandByPosture, card: StandByPreviewCard): PartInPicture? =
    standByPartsShown(body, posture, card).firstOrNull { shown ->
        seen(shown.screen) && shown.area.run { floatArrayOf(left, top, right, top, right, bottom, left, bottom) }.also(onScreen(shown.screen)::mapPoints).let { c ->
            // Inside when the point is on the same side of all four edges. (Mapping the point back instead also finds places behind the viewer.)
            (0..3).map { i -> val n = (i + 1) % 4; (c[n * 2] - c[i * 2]) * (at.y - c[i * 2 + 1]) - (c[n * 2 + 1] - c[i * 2 + 1]) * (at.x - c[i * 2]) }
                .let { sides -> sides.all { it > 0f } || sides.all { it < 0f } }
        }
    }

/** The strip beside the camera that StandBy leaves free, on a face [wide] by [tall] with the hinge [standing] up or lying down. */
private fun clearOfCamera(body: PhoneBody, screen: PhoneScreen, standing: Boolean, whole: Boolean, wide: Float, tall: Float): PaddingValues {
    val camera = body.cameras.firstOrNull { it.screen == screen || (whole && screen != PhoneScreen.OUTSIDE && it.screen != PhoneScreen.OUTSIDE) }
        ?: return PaddingValues()
    val deep = camera.y + if (whole && camera.screen == PhoneScreen.INSIDE_BACK) body.half else 0f
    val x = if (standing) deep else camera.x
    val y = if (standing) body.long - camera.x else deep
    val room = listOf(x, y, wide - x, tall - y)
    val strip = (room.min() + camera.radius).dp
    return when (room.indexOf(room.min())) {
        0 -> PaddingValues.Absolute(left = strip)
        1 -> PaddingValues.Absolute(top = strip)
        2 -> PaddingValues.Absolute(right = strip)
        else -> PaddingValues.Absolute(bottom = strip)
    }
}

@Composable
private fun ColumnScope.PreviewCards(asked: StandByPreviewCard, now: LocalDateTime, config: StandByEffectiveConfig, inks: PreviewInks, night: Boolean, flat: Boolean) {
    for (card in standByPreviewCards(asked, config)) Box(Modifier.align(Alignment.CenterHorizontally).focusProperties { canFocus = false }) {
        when (card) {
            StandByPreviewCard.MUSIC -> {
                val song = IslandActivity.Media("", stringResource(R.string.standby2_sample_song), stringResource(R.string.standby2_sample_artist), null,
                    playing = true, token = null, durationMs = 214_000, positionMs = 80_000)
                if (config.playerStyle == StandByPlayerStyle.COMPACT) StandByCompactPlayerRow(song, inks.ink, inks.soft, inks.card, night, config.nightColor)
                else StandByCleanPlayerCard(song, inks.ink, inks.soft, inks.card, night, config.nightColor, large = flat)
            }
            StandByPreviewCard.TIMER -> StandByTimerRow("", "4:32", inks.ink, inks.soft, inks.card) // english-only
            else -> StandByMonthWidget(now, inks.ink, inks.soft, inks.card, if (night) inks.soft else standByClockColor(config.clockColor), night)
        }
    }
}

/**
 * StandBy itself on the whole screen, in the pose you pick, without standing the phone up. The clock can be held to change it here too.
 * The controls leave after a few seconds, and any touch brings them back.
 */
@Composable
private fun StandByFullScreen(state: StandByPreviewState, config: StandByEffectiveConfig, onClose: () -> Unit) {
    FolioDialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FolioDialogWindow(0f)
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val monitor = remember { DeviceStatusMonitor(context) }
        DisposableEffect(owner) { monitor.onStart(owner); onDispose { monitor.onStop(owner) } }
        val status by monitor.state.collectAsStateWithLifecycle()
        val reduceMotion = LocalReduceMotion.current
        val arrived = remember { Animatable(if (reduceMotion) 1f else 0f) }
        LaunchedEffect(Unit) { arrived.animateTo(1f, FolioMotion.fade(reduceMotion)) }
        var touches by remember { mutableIntStateOf(0) }
        var controls by remember { mutableStateOf(true) }
        // While the clock is edited its own panel (Cancel, Done and the Style, Font, Color and Size tabs) fills the bottom, so the pose
        // tabs step aside instead of sitting on top of it; Cancel or Done brings them back.
        var editing by remember { mutableStateOf(false) }
        // A screen reader can't find what has left, so for one they stay.
        val stays = remember { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
        LaunchedEffect(touches) { controls = true; if (!stays) { delay(FULL_CONTROLS_MS); controls = false } }
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = arrived.value }.background(Color.Black).testTag("standby-full-screen")
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); touches++ } },
        ) {
            StandByFace(status, state.scene.posture, Modifier.fillMaxSize().safeDrawingPadding(), config, onEditing = { editing = it })
            val fade = FolioMotion.fade(reduceMotion, 200)
            AnimatedVisibility(controls, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(FolioSpace.MEDIUM.dp), fadeIn(fade), fadeOut(fade)) {
                IconButton(onClose, Modifier.size(FolioTouch.MIN.dp).clip(CircleShape).background(FolioColors.SecondaryBackground).testTag("standby-full-close")) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.close), tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            AnimatedVisibility(controls && !editing, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(FolioSpace.MEDIUM.dp), fadeIn(fade), fadeOut(fade)) {
                StandByPoseTabs(state.body, state.scene.posture, { state.scene = state.scene.copy(posture = it) }, Modifier.widthIn(max = 440.dp))
            }
        }
    }
}

private const val FULL_CONTROLS_MS = 4_000L
