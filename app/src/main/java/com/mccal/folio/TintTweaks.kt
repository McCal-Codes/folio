package com.mccal.folio

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.relocation.bringIntoViewRequester
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Date

// Palette and Afterglow: the two tweaks that color Folio, from an app's icon and from an album's cover. Their rules and their pages.

internal const val PALETTE_ID = "tintNotifications"
internal const val AFTERGLOW_ID = "tintMedia"

/** How much of an app's color a notification card takes, and a menu, a panel or the island, at Palette's middle strength. */
internal const val PALETTE_CARD = .32f
internal const val PALETTE_PANEL = .45f

/** Palette's strength as a multiple of [PALETTE_CARD] and [PALETTE_PANEL]. Words stay readable at each one ([paletteTint]). */
internal fun paletteStrength(options: Map<String, Map<String, String>>): Float = when (TweakOptions.value(options, PALETTE_ID, "strength")) {
    "subtle" -> .5f
    "rich" -> 1.75f
    else -> 1f
}

/** How Afterglow uses an album's color: as it is or [soft], a quieter one, and how much of it the music card takes. */
@Immutable
internal data class AlbumTint(val soft: Boolean = false, val strength: Float = 1f) {
    /** [accent] as this look shows it. Soft keeps the hue and loses half the color, at the same brightness. */
    fun of(accent: Color): Color = if (!soft) accent else {
        // The gray as bright as the color, so a dark cover stays dark.
        val gray = accent.luminance().let { Math.pow(it.toDouble(), 1 / 2.2).toFloat() }
        mixColor(accent, Color(gray, gray, gray), .5f)
    }
}

internal fun albumTint(options: Map<String, Map<String, String>>) =
    AlbumTint(TweakOptions.value(options, AFTERGLOW_ID, "look") == "soft", TweakOptions.value(options, AFTERGLOW_ID, "strength").toFloat() / 100f)

/** The color Palette gives an app: the one picked for it, else its [icon]'s, and null for an app it is asked to leave alone. */
@Composable
internal fun rememberAppTint(icon: Bitmap?, packageName: String?): Color? {
    val tint = LocalTintOptions.current
    if (packageName != null && packageName in tint.plain) return null
    return tint.own[packageName]?.let { Color(it) } ?: rememberAccent(icon)
}

/**
 * This phone with notifications from its own apps, colored as Palette is set. Apps with a color of their own come first. When an app is
 * left plain, one of those is the last card, so the picture shows what that does.
 */
@Composable
internal fun PalettePreview(state: LauncherState, wallpaper: Bitmap?) = PhonePicture(Modifier.fillMaxSize().testTag("palette-preview"), wallpaper) {
    val options = state.tweakOptions
    val plain = TweakOptions.apps(options, PALETTE_ID, "plain")
    val cards = TweakOptions.on(options, PALETTE_ID, "cards")
    val strength = paletteStrength(options)
    val own = TweakOptions.appColors(TweakOptions.value(options, PALETTE_ID, "colors"))
    val shown = remember(state.dock, state.apps, plain, own.keys) {
        val (left, colored) = (dockApps(state) + state.apps).distinctBy { it.packageName }.partition { it.packageName in plain }
        colored.sortedByDescending { it.packageName in own }.take(if (left.isEmpty()) 3 else 2) + left.take(1)
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(FolioSpace.SMALL.dp), contentAlignment = Alignment.Center) {
        val gap = if (maxHeight < 90.dp) FolioSpace.TINY else FolioSpace.SNUG
        val line = ((maxHeight.value - 2 * gap) / 3).coerceIn(8f, 44f)
        val words = line >= 24f
        Column(Modifier.width(minOf(maxWidth.value * .78f, 280f).dp), verticalArrangement = Arrangement.spacedBy(gap.dp)) {
            shown.forEach { app ->
                val accent = if (cards && app.packageName !in plain) own[app.packageName]?.let { Color(it) } ?: rememberAccent(app.icon) else null
                Row(Modifier.fillMaxWidth().height(line.dp).background(paletteTint(FolioGlass.card, accent, PALETTE_CARD * strength), RoundedCornerShape((line * .36f).dp))
                    .padding(horizontal = (line * .22f).dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app, null, Modifier.size((line * .58f).dp), shape = RoundedCornerShape((line * .15f).dp), badge = false)
                    Spacer(Modifier.width((line * .22f).dp))
                    if (words) Text(app.label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.FOOTNOTE.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Bar(Modifier.weight(1f).height((line * .18f).dp), .8f)
                }
            }
        }
    }
}

/** A line of words too small to read. */
@Composable
private fun Bar(modifier: Modifier, alpha: Float) = Box(modifier.background(Color.White.copy(alpha = alpha), CircleShape))

/**
 * This phone with the music card, the island and StandBy's clock in the color Afterglow gives them: from the song that is playing, or from
 * a warm stand-in cover while nothing is.
 */
@Composable
internal fun AfterglowPreview(state: LauncherState, wallpaper: Bitmap?) {
    val options = state.tweakOptions
    val art = IslandListenerService.media.collectAsStateWithLifecycle().value?.art
    // A cover in black and white has no color to give, and the card stays gray as it would on Home.
    val accent = if (art == null) FolioColors.StandByCoral else rememberAccent(art)
    val look = albumTint(options)
    fun shows(place: String) = TweakOptions.on(options, AFTERGLOW_ID, place)
    val card = mediaCardColor(FolioGlass.card, accent.takeIf { shows("card") }, look)
    val bars = accent?.takeIf { shows("island") }?.let { mixColor(look.of(it), Color.White, .25f) } ?: IslandGreen
    val clockInk = rememberAlbumLight(true).let { if (art == null) FolioColors.StandByCoral else it }.takeIf { shows("standby") } ?: Color.White
    val context = LocalContext.current
    val tick by rememberMinuteTick()
    val time = remember(tick) { DateFormat.getTimeFormat(context).format(Date()) }
    PhonePicture(Modifier.fillMaxSize().testTag("afterglow-preview"), wallpaper) {
        // Wider at the sides, where a sideways cover has its camera.
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = FolioSpace.XXL.dp, vertical = FolioSpace.SMALL.dp)) {
            // A tenth of the picture's height. Across, it is 13 of them for the card, 8.4 for the island and clock, and the gap.
            val unit = minOf(maxHeight.value / 10f, 15f, (maxWidth.value - FolioSpace.SMALL) / (13f + 8.4f))
            val tall = unit * 10f
            Row(Modifier.align(Alignment.Center).height(tall.dp), horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width((unit * 13).dp).fillMaxHeight().background(card, RoundedCornerShape((unit * 1.4f).dp)).padding(unit.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(unit.dp)) {
                        Cover(art, (unit * 3.6f))
                        Column(verticalArrangement = Arrangement.spacedBy((unit * .6f).dp)) {
                            Bar(Modifier.size((unit * 5.6f).dp, (unit * .7f).dp), .9f)
                            Bar(Modifier.size((unit * 3.8f).dp, (unit * .6f).dp), .6f)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height((unit * .5f).dp).background(Color.White.copy(alpha = .3f), CircleShape)) {
                        Bar(Modifier.fillMaxHeight().fillMaxWidth(.42f), .9f)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf(Icons.Rounded.FastRewind, Icons.Rounded.Pause, Icons.Rounded.FastForward).forEach { Icon(it, null, Modifier.size((unit * 2).dp), tint = Color.White) }
                    }
                }
                Column(Modifier.width((unit * 8.4f).dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                    Row(Modifier.fillMaxWidth().height((unit * 2.8f).dp).background(Color.Black, CircleShape).padding(horizontal = (unit * .7f).dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(art, unit * 1.6f)
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy((unit * .28f).dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(.8f, 1.5f, 1.1f, .7f).forEach { Box(Modifier.size((unit * .34f).dp, (unit * it).dp).background(bars, CircleShape)) }
                        }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).background(FolioColors.StandByBg, RoundedCornerShape((unit * 1.2f).dp)), contentAlignment = Alignment.Center) {
                        Text(time, color = clockInk, fontSize = with(LocalDensity.current) { (unit * if (time.length > 5) 1.5f else 2.4f).dp.toSp() }, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover(art: Bitmap?, side: Float) {
    val shape = RoundedCornerShape((side * .2f).dp)
    if (art != null) Image(art.asImageBitmap(), null, Modifier.size(side.dp).clip(shape), contentScale = ContentScale.Crop)
    else Box(Modifier.size(side.dp).background(FolioColors.StandByCoral, shape), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.size((side * .6f).dp), tint = Color.White)
    }
}

/** A tweak's list of apps: their icons on the row, and every app with a check on the sheet it opens. Each check counts at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TweakAppsRow(label: String, apps: List<AppEntry>, picked: Set<String>, tag: String, enabled: Boolean, onSet: (Set<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // One row for an app that has two icons, or a copy in the work profile: the color goes by package.
    val each = remember(apps) { apps.distinctBy { it.packageName } }
    val chosen = each.filter { it.packageName in picked }
    PickedAppsRow(label, chosen, tag, enabled) { open = true }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        var query by remember { mutableStateOf("") }
        // The ones already picked lead the list, as they were when it opened, so nothing moves under the finger.
        val sorted = remember(each) { each.sortedByDescending { it.packageName in picked } }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = FolioSpace.LARGE.dp).testTag("$tag-sheet")) {
            PickedAppsTitle(label, tag) { open = false }
            AppCheckList(sorted.filter { appMatches(it, query.trim()) }, query, { query = it }, checked = { it.packageName in picked }, enabled = { true },
                checkedLabel = stringResource(R.string.app_selected), uncheckedLabel = stringResource(R.string.app_not_selected),
                onToggle = { onSet(if (it.packageName in picked) picked - it.packageName else picked + it.packageName) }, modifier = Modifier.weight(1f))
        }
    }
}

/** How many app icons fit on the row before the rest are a number. */
private const val ROW_ICONS = 3

/** The row that opens a list of apps: the icons of the ones picked, or None. */
@Composable
private fun PickedAppsRow(label: String, chosen: List<AppEntry>, tag: String, enabled: Boolean, onClick: () -> Unit) {
    // The icons carry no names, so the row says which apps are chosen.
    val value = if (chosen.isEmpty()) stringResource(R.string.none) else chosen.joinToString { it.label }
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).settingsFocus(label).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { stateDescription = value }.testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = FolioSpace.MEDIUM.dp), color = Color.White, fontSize = FolioType.BODY.sp)
        if (chosen.isEmpty()) Text(stringResource(R.string.none), color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
        else Row(horizontalArrangement = Arrangement.spacedBy(FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
            chosen.take(ROW_ICONS).forEach { AppIcon(it, null, Modifier.size(28.dp), shape = RoundedCornerShape(FolioRadius.SEGMENT.dp), badge = false) }
            if (chosen.size > ROW_ICONS) Text("+${chosen.size - ROW_ICONS}", color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .3f), modifier = Modifier.mirroredForRtl())
    }
}

@Composable
private fun PickedAppsTitle(label: String, tag: String, onDone: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), color = Color.White, fontSize = FolioType.TITLE.sp, fontWeight = FontWeight.Bold)
    Text(stringResource(R.string.done), color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).clickable(role = Role.Button, onClick = onDone).heightIn(min = FolioTouch.MIN.dp)
            .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.MEDIUM.dp).testTag("$tag-done"))
}

/**
 * Palette's colors for single apps: the apps that have one on the row, and every app on the sheet it opens, each on a card in the color its
 * notifications get. Tap one to change it under its name. [onSet] takes the app's package, and null to go back to the icon's color.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppColorsRow(label: String, apps: List<AppEntry>, colors: Map<String, Int>, plain: Set<String>, strength: Float, tag: String, enabled: Boolean,
    onSet: (String, Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val each = remember(apps) { apps.distinctBy { it.packageName } }
    PickedAppsRow(label, each.filter { it.packageName in colors }, tag, enabled) { open = true }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        AppColorsSheet(label, each, colors, plain, strength, tag, { open = false }, onSet)
    }
}

@Composable
internal fun AppColorsSheet(label: String, apps: List<AppEntry>, colors: Map<String, Int>, plain: Set<String>, strength: Float, tag: String,
    onDone: () -> Unit, onSet: (String, Int?) -> Unit) {
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    // The color under the finger, kept once it is let go.
    var draft by remember(editing) { mutableStateOf<Int?>(null) }
    val sorted = remember(apps) { apps.sortedByDescending { it.packageName in colors } }
    Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = FolioSpace.LARGE.dp).testTag("$tag-sheet")) {
        PickedAppsTitle(label, tag, onDone)
        IosSearchField(query, { query = it }, stringResource(R.string.search_apps), Modifier.padding(vertical = FolioSpace.MEDIUM.dp))
        val list = rememberLazyListState()
        val matching = sorted.filter { appMatches(it, query.trim()) }
        // The app whose card the list follows while its picker grows. Any touch on the list lets go, so it never pulls the list back from
        // a scroll, and the row that appears once a color is picked doesn't move it either.
        var following by remember { mutableStateOf<String?>(null) }
        LazyColumn(Modifier.weight(1f).edgeFade(list).pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); following = null }
        }, state = list, verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
            if (matching.isEmpty() && query.isNotBlank()) item("no-match") {
                FolioEmptyState(stringResource(R.string.no_apps_found), Modifier.padding(vertical = FolioSpace.XL.dp),
                    action = { FolioButton(stringResource(R.string.clear_search), { query = "" }, tag = "$tag-search-clear") })
            }
            items(matching, key = { it.packageName }) { app ->
                val id = app.packageName
                val opened = editing == id
                val own = draft?.takeIf { opened } ?: colors[id]
                val icons = rememberAccent(app.icon)
                val shown = if (own != null) Color(own) else icons.takeIf { id !in plain }
                // While its picker grows the list keeps the whole card in view, step by step with it, so it ends where it can be used.
                val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                val follow = rememberCoroutineScope()
                Column(Modifier.fillMaxWidth().bringIntoViewRequester(inView).onSizeChanged { if (opened && following == id) follow.launch { inView.bringIntoView() } }
                    .background(paletteTint(FolioGlass.card, shown, PALETTE_CARD * strength), RoundedCornerShape(FolioRadius.CARD.dp))) {
                    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).clip(RoundedCornerShape(FolioRadius.CARD.dp))
                        .clickable(role = Role.Button) { editing = if (opened) null else id; following = editing }.testTag("$tag-app-$id")
                        .padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app, null, Modifier.size(32.dp), shape = RoundedCornerShape(FolioRadius.SEGMENT.dp), badge = false)
                        Text(app.label, Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp), color = Color.White, fontSize = FolioType.BODY.sp)
                        if (own != null) Text(hexOf(own), color = Color.White.copy(alpha = .75f), fontSize = FolioType.FOOTNOTE.sp)
                    }
                    // The picker grows open under its app, and the one left closes, instead of the list jumping. Near the bottom the list
                    // follows it up, so it never opens out of sight.
                    SettingsReveal(opened) {
                        Column(Modifier.padding(start = FolioSpace.MEDIUM.dp, end = FolioSpace.MEDIUM.dp, bottom = FolioSpace.SMALL.dp)) {
                            FolioColorPicker(own ?: (icons ?: FolioColors.Blue).toArgb(), { draft = it }, { draft = null; onSet(id, it) },
                                suggestions = emptyList(), saved = emptyList(), recent = emptyList(), onSave = null, onDropper = null, readable = null)
                            if (id in colors) IosActionRow(stringResource(R.string.tweak_icon_color), "$tag-icon-color") { draft = null; onSet(id, null) }
                        }
                    }
                }
            }
        }
    }
}
