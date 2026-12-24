package com.mccal.folio

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Which installed apps get a live icon: the phone's calendar apps and clock apps. */
internal object LiveIcons {
    /** Calendar and clock packages, published together so a thread never sees one set without the other. */
    @Volatile private var sets: Pair<Set<String>, Set<String>>? = null

    enum class Kind { CALENDAR, CLOCK }

    fun kind(context: Context, packageName: String): Kind? {
        val (calendar, clock) = sets ?: load(context)
        return when (packageName) {
            in calendar -> Kind.CALENDAR
            in clock -> Kind.CLOCK
            else -> null
        }
    }

    @Synchronized private fun load(context: Context): Pair<Set<String>, Set<String>> {
        sets?.let { return it }
        val pm = context.packageManager
        fun packages(intent: Intent) = runCatching {
            pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        val calendar = packages(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)) +
            setOf("com.samsung.android.calendar", "com.google.android.calendar")
        val clock = packages(Intent(AlarmClock.ACTION_SHOW_ALARMS)) +
            setOf("com.sec.android.app.clockpackage", "com.google.android.deskclock")
        return (calendar to clock).also { sets = it }
    }
}

enum class IconStyle(@androidx.annotation.StringRes val label: Int) { DEFAULT(R.string.default_choice), DARK(R.string.dark), TINTED(R.string.tinted), CLEAR(R.string.clear) }

enum class IconShape(@androidx.annotation.StringRes val label: Int) { DEFAULT(R.string.default_choice), SQUIRCLE(R.string.squircle), CIRCLE(R.string.circle), ROUNDED(R.string.rounded_square) }
/**
 * One app's own icon look, over the launcher's: a null part follows it. Applied when the icon is drawn, never in the
 * saved or cached icon pictures, so changing or clearing it can't leave a stale icon behind.
 */
data class AppIconOverride(val style: IconStyle? = null, val shape: IconShape? = null, val picture: Long = 0L) {
    val isDefault: Boolean get() = style == null && shape == null && picture == 0L

    /** Whether the app has a picture of its own ([picture] is the time it was set, so a new one redraws). */
    val hasPicture: Boolean get() = picture > 0L

    internal fun applyTo(look: IconLook): IconLook = look.copy(style = style ?: look.style, shape = shape ?: look.shape)

    fun toJson(): org.json.JSONObject = org.json.JSONObject().also { o ->
        style?.let { o.put("style", it.name) }; shape?.let { o.put("shape", it.name) }; if (hasPicture) o.put("picture", picture)
    }

    companion object {
        fun fromJson(o: org.json.JSONObject?): AppIconOverride = AppIconOverride(
            style = o?.optString("style")?.let { n -> IconStyle.entries.firstOrNull { it.name == n } },
            shape = o?.optString("shape")?.let { n -> IconShape.entries.firstOrNull { it.name == n } },
            picture = o?.optLong("picture", 0L)?.coerceAtLeast(0L) ?: 0L)
    }
}

/** Backups carry the style and shape choices but not the pictures, which stay on this phone, so no stamp is left pointing at nothing. */
fun withoutPictures(map: Map<String, AppIconOverride>): Map<String, AppIconOverride> =
    map.mapValues { it.value.copy(picture = 0L) }.filterValues { !it.isDefault }

/** [override] for [id] in [map], or no entry at all when it follows the launcher, so the map holds only real choices. */
fun editAppIcon(map: Map<String, AppIconOverride>, id: String, override: AppIconOverride): Map<String, AppIconOverride> =
    if (override.isDefault) map - id else map + (id to override)

fun appIconStylesToJson(map: Map<String, AppIconOverride>): org.json.JSONObject =
    org.json.JSONObject().also { o -> map.forEach { (id, override) -> if (!override.isDefault) o.put(id, override.toJson()) } }

/** Saved choices back into a map; a damaged entry, an unknown name or a choice that follows the launcher is dropped. */
fun appIconStylesFromJson(o: org.json.JSONObject?): Map<String, AppIconOverride> =
    o?.keys()?.asSequence()?.mapNotNull { id -> AppIconOverride.fromJson(o.optJSONObject(id)).takeUnless { it.isDefault }?.let { id to it } }?.toMap().orEmpty()

// Not static: an icon edit changes this while Home is open, and a static local would rebuild all of Home for it (CMP-23).
internal val LocalAppIconStyles = androidx.compose.runtime.compositionLocalOf { emptyMap<String, AppIconOverride>() }

enum class BadgeStyle(@androidx.annotation.StringRes val label: Int) { OFF(R.string.off), DOT(R.string.dot), COUNT(R.string.count) }
enum class BadgeColor(@androidx.annotation.StringRes val label: Int, val fixed: Long? = null) {
    RED(R.string.red), APP(R.string.match_icon), SOFT(R.string.soft),
    BLUE(R.string.blue, FolioColors.Value.Blue), GREEN(R.string.green, FolioColors.Value.Green), ORANGE(R.string.orange, FolioColors.Value.Orange), PURPLE(R.string.purple, FolioColors.Value.Purple)
}
/** iOS: today's flat pill. Classic: the older white-outlined, glossy badge. Glass: frosted dark with a light count. */
enum class BadgeLook(@androidx.annotation.StringRes val label: Int) { IOS(R.string.ios), CLASSIC(R.string.classic), GLASS(R.string.glass) }
enum class BadgeSize(@androidx.annotation.StringRes val label: Int, val scale: Float) { SMALL(R.string.small, .82f), STANDARD(R.string.standard, 1f), LARGE(R.string.large, 1.2f) }

/** Icon look for the whole launcher, provided from the saved settings. */
internal data class IconLook(val style: IconStyle = IconStyle.DEFAULT, val tint: Color = FolioColors.Warning,
    val shape: IconShape = IconShape.DEFAULT, val pack: String? = null, val badges: BadgeStyle = BadgeStyle.DOT,
    val badgeColor: BadgeColor = BadgeColor.RED, val liveIcons: Boolean = true, val liveLook: String = "AUTO",
    val badgeLook: BadgeLook = BadgeLook.IOS, val badgeSize: BadgeSize = BadgeSize.STANDARD)

/**
 * Unread notification counts per badge key, for icon badges. Handed out as one State that never changes, read through
 * [badgeCountOf] and [badgeTotalOf]: each icon then rebuilds only when its own count changes, not when any app's does
 * (a badge change rebuilt every icon on Home, one ~40 ms frame).
 */
internal val LocalBadgeCounts = androidx.compose.runtime.compositionLocalOf<androidx.compose.runtime.State<Map<String, Int>>> {
    androidx.compose.runtime.mutableStateOf(emptyMap())
}
/** Badge keys whose count is not reliable, drawn as a dot even when the badge style is a number ([BadgeClears.dots]). */
internal val LocalBadgeDots = androidx.compose.runtime.compositionLocalOf<androidx.compose.runtime.State<Set<String>>> {
    androidx.compose.runtime.mutableStateOf(emptySet())
}

/** [key]'s unread count (0 for none), read so only a change to this count rebuilds the caller. */
@Composable
internal fun badgeCountOf(key: String): Int {
    val all = LocalBadgeCounts.current
    return remember(all, key) { derivedStateOf { all.value[key] ?: 0 } }.value
}

/** Whether [key]'s count is unsure and draws as a dot, read so only a change to this key rebuilds the caller. */
@Composable
internal fun badgeIsDot(key: String): Boolean {
    val all = LocalBadgeDots.current
    return remember(all, key) { derivedStateOf { key in all.value } }.value
}

/** The total of [keys]' counts, and whether any counted one is unsure (a folder's badge, like iOS: each app once). */
@Composable
internal fun badgeTotalOf(keys: List<String>): Pair<Int, Boolean> {
    val counts = LocalBadgeCounts.current
    val dots = LocalBadgeDots.current
    return remember(counts, dots, keys) {
        derivedStateOf { keys.sumOf { counts.value[it] ?: 0 } to keys.any { it in dots.value && (counts.value[it] ?: 0) > 0 } }
    }.value
}

private val SquircleShape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    // Superellipse (n = 4), the iOS-style continuous-corner icon shape.
    val a = size.width / 2; val b = size.height / 2
    val steps = 64
    for (i in 0..steps) {
        val t = 2 * Math.PI * i / steps
        val c = kotlin.math.cos(t); val s = kotlin.math.sin(t)
        val x = a + a * Math.signum(c) * Math.pow(kotlin.math.abs(c), 0.5)
        val y = b + b * Math.signum(s) * Math.pow(kotlin.math.abs(s), 0.5)
        if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
    }
    close()
}

private fun IconShape.toShape(): androidx.compose.ui.graphics.Shape? = when (this) {
    IconShape.DEFAULT -> null
    IconShape.SQUIRCLE -> SquircleShape
    IconShape.CIRCLE -> androidx.compose.foundation.shape.CircleShape
    IconShape.ROUNDED -> RoundedCornerShape(22)
}
internal val LocalIconLook = androidx.compose.runtime.staticCompositionLocalOf { IconLook() }
/**
 * Whether most app icons are dark (null until measured), for Automatic live Clock and Calendar icons. Measured after each
 * change to the app list. Not a static local: it changes while Home is open, and a static local's change rebuilds all of Home (see LocalHomeCovered).
 */
internal val LocalIconsAreDark = androidx.compose.runtime.compositionLocalOf<Boolean?> { null }

private fun filterFor(look: IconLook): androidx.compose.ui.graphics.ColorFilter? = when (look.style) {
    IconStyle.DEFAULT -> null
    // Dimmer and a little less saturated, so bright icons sit calmly on a dark Home.
    IconStyle.DARK -> androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        .62f, .08f, .05f, 0f, -6f,
        .05f, .65f, .05f, 0f, -6f,
        .05f, .08f, .62f, 0f, -6f,
        0f, 0f, 0f, 1f, 0f)))
    // Luminance mapped onto one tint color, like iOS tinted icons.
    // Clear, for apps without their own one-color symbol: a light, colorless version of the icon.
    IconStyle.CLEAR -> androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        .17f, .34f, .07f, 0f, 125f,
        .17f, .34f, .07f, 0f, 125f,
        .17f, .34f, .07f, 0f, 125f,
        0f, 0f, 0f, .88f, 0f)))
    IconStyle.TINTED -> {
        val r = look.tint.red; val g = look.tint.green; val b = look.tint.blue
        androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
            .299f * r, .587f * r, .114f * r, 0f, 0f,
            .299f * g, .587f * g, .114f * g, 0f, 0f,
            .299f * b, .587f * b, .114f * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
    }
}

/**
 * Drop-in replacement for an app's icon Image: live Clock and Calendar icons, like iPhone.
 * Pass [shape] instead of clipping the modifier so the notification badge can sit over the corner;
 * badges only show where a shape is passed (Home, dock, folders, App Library).
 */
@Composable
internal fun AppIcon(app: AppEntry, contentDescription: String?, modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape? = null, badge: Boolean = shape != null,
    badgePlacement: BadgePlacement = BadgePlacement.DEFAULT) {
    val context = LocalContext.current
    val launcherLook = LocalIconLook.current
    // While Screenshot Mode swaps this app, every lookup below is the stand-in's, so none of the real app's picture,
    // pack icon, live face or glyph shows under the stand-in's name.
    val src = app.iconFrom ?: app
    // This app's own look, if it has one, over the launcher's.
    val override = LocalAppIconStyles.current[src.id]
    val look = remember(launcherLook, override) { override?.applyTo(launcherLook) ?: launcherLook }
    val kind = remember(src.component.packageName, look.liveIcons) { if (look.liveIcons) LiveIcons.kind(context, src.component.packageName) else null }
    val accent = if (look.style == IconStyle.TINTED) look.tint else null
    val lookShape = remember(look.shape) { look.shape.toShape() }
    val clipShape = lookShape ?: shape
    // Pack lookup: null until it finishes, then the pack's icon or none. An icon pack's own Clock or Calendar icon wins
    // over the live one, so a pack keeps one consistent look; live icons fill in where the pack has nothing.
    val packLookup by androidx.compose.runtime.produceState<PackLookup?>(if (look.pack == null) PackLookup(null) else null, look.pack, src.id) {
        value = PackLookup(look.pack?.let { pack ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { IconPacks.icon(context, pack, src.component, 192) }
        })
    }
    val packIcon = packLookup?.icon
    // Your own picture for this app wins over every other look. Until it loads, the last one drawn at this stamp is used, so it doesn't flash.
    val stamp = override?.picture ?: 0L
    val picture by androidx.compose.runtime.produceState(if (stamp > 0L) AppIconPictures.cached(src.id, stamp) else null, src.id, stamp) {
        value = if (stamp > 0L) AppIconPictures.load(context, src.id, stamp) else null
    }
    val liveKind = kind.takeIf { packLookup != null && packIcon == null && picture == null }
    // Default style follows the app's real icon: a dark system icon theme (like iDark through Theme Park) gets the dark
    // live icon, so Clock and Calendar match the icons around them.
    // Automatic follows the other icons on Home (an icon theme often leaves Calendar and Clock alone), falling back
    // to this app's own icon before those have been measured.
    val iconsAreDark = LocalIconsAreDark.current
    val darkSource = iconsAreDark ?: remember(src.icon) { kind != null && isDarkIcon(src.icon) }
    val palette = when {
        look.style == IconStyle.TINTED -> LivePalette.of(IconStyle.TINTED, accent)
        look.style == IconStyle.CLEAR -> LivePalette.of(IconStyle.CLEAR, null, onLight = LocalWallpaperTone.current.prefersDarkText)
        look.liveLook == "LIGHT" -> LivePalette.of(IconStyle.DEFAULT, null)
        look.liveLook == "DARK" -> LivePalette.of(IconStyle.DARK, null)
        else -> LivePalette.of(if (look.style == IconStyle.DEFAULT && darkSource) IconStyle.DARK else look.style, accent)
    }
    val badgeKey = BadgeKey.of(src.component.packageName, app.user)
    val badgeCount = if (!badge || look.badges == BadgeStyle.OFF || app.iconFrom != null) 0 else badgeCountOf(badgeKey)
    val badgeStyle = badgeShape(look.badges, badgeIsDot(badgeKey))
    Box(modifier.semantics { contentDescription?.let { this.contentDescription = it } }) {
        val fill = Modifier.fillMaxSize().then(if (clipShape != null) Modifier.clip(clipShape) else Modifier)
        // The live icon takes the place of the app's own, so it is drawn as big as that icon looks: a Samsung icon comes with a
        // small transparent margin, an adaptive one Folio draws edge to edge (Pixel, #811: a fixed 3.5% made them look smaller).
        val liveInset = remember(src.icon) { visibleInset(src.icon) }
        when {
            // Real icons come masked; a picture is a plain square, so with no shape to clip to it gets the usual rounded corners.
            picture != null -> { val shown = remember(picture) { picture!!.asImageBitmap() }; Image(shown, null, if (clipShape != null) fill else Modifier.fillMaxSize().clip(RoundedCornerShape(22))) }
            liveKind == LiveIcons.Kind.CALENDAR -> BoxWithConstraints(Modifier.fillMaxSize()) { CalendarIcon(Modifier.fillMaxSize().padding(maxWidth * liveInset).then(if (clipShape != null) Modifier.clip(clipShape) else Modifier), palette) }
            liveKind == LiveIcons.Kind.CLOCK -> BoxWithConstraints(Modifier.fillMaxSize()) { ClockIcon(Modifier.fillMaxSize().padding(maxWidth * liveInset).then(if (clipShape != null) Modifier.clip(clipShape) else Modifier), palette) }
            look.style == IconStyle.CLEAR -> ClearIcon(src, packIcon, fill)
            else -> {
                val source = packIcon ?: src.icon
                val bitmap = remember(source) { source.asImageBitmap() }
                val filter = remember(look.style, look.tint) { filterFor(look) }
                Image(bitmap, null, fill, colorFilter = filter)
            }
        }
        val pop = rememberBadgeAppeared(badgeCount)
        if (badgeCount > 0) {
            val color = when {
                look.badgeColor == BadgeColor.RED -> BadgeRed
                look.badgeColor.fixed != null -> Color(look.badgeColor.fixed)
                look.style == IconStyle.TINTED -> if (look.badgeColor == BadgeColor.SOFT) Color(softened(look.tint.toArgb())) else look.tint
                liveKind == LiveIcons.Kind.CALENDAR -> if (look.badgeColor == BadgeColor.SOFT) Color(softened(IconRed.toArgb())) else IconRed
                liveKind == LiveIcons.Kind.CLOCK -> if (look.badgeColor == BadgeColor.SOFT) Color(softened(IconOrange.toArgb())) else IconOrange
                else -> {
                    val source = packIcon ?: src.icon
                    val soft = look.badgeColor == BadgeColor.SOFT
                    val accent by produceState(BadgeAccents.cached(source, soft), source, soft) {
                        if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BadgeAccents.of(source, soft) }
                    }
                    accent?.let { Color(it) } ?: if (soft) SoftNeutral else BadgeRed
                }
            }
            IconBadge(badgeCount, badgeStyle, color, look.badgeLook, look.badgeSize.scale, badgePlacement, pop)
        }
        // Updating: the icon dims under an iOS-style progress ring until the installer finishes.
        if (app.iconFrom == null) installProgressFor(app.component.packageName)?.let { progress -> InstallRing(progress, fill) }
    }
}

/**
 * iOS-style Clear icon: a frosted tile with the app's own one-color symbol in white. That symbol is the monochrome
 * layer apps provide for Android 13's themed icons; apps (and icon packs) without one get a light, colorless icon.
 */
@Composable
private fun ClearIcon(app: AppEntry, packIcon: android.graphics.Bitmap?, modifier: Modifier) {
    val context = LocalContext.current
    // Kept by the app, not by the row: a recycled row starts from this app's own glyph (cached or none) on its first frame. A state
    // that outlived the key change drew the last app's glyph for a frame, or for good when nothing reloaded it.
    val shown = remember(app.id, packIcon) { androidx.compose.runtime.mutableStateOf(if (packIcon == null) ClearGlyphs.cached(app.id) else null) }
    androidx.compose.runtime.LaunchedEffect(app.id, packIcon) {
        if (packIcon == null && shown.value == null)
            shown.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ClearGlyphs.load(context, app) }
    }
    val glyph = shown.value
    val onLight = LocalWallpaperTone.current.prefersDarkText
    Box(modifier.background(if (onLight) ClearTileOnLight else ClearTile)
        .border(1.dp, (if (onLight) Color.Black else Color.White).copy(alpha = .3f), RoundedCornerShape(22)), contentAlignment = Alignment.Center) {
        val symbol = glyph
        if (symbol != null) Image(remember(symbol) { symbol.asImageBitmap() }, null, Modifier.fillMaxSize(),
            colorFilter = if (onLight) androidx.compose.ui.graphics.ColorFilter.tint(ClearInkOnLight) else null)
        else {
            val source = packIcon ?: app.icon
            val bitmap = remember(source) { source.asImageBitmap() }
            Image(bitmap, null, Modifier.fillMaxSize(.78f), colorFilter = remember(onLight) { if (onLight) clearOnLightFilter else filterFor(IconLook(style = IconStyle.CLEAR)) })
        }
    }
}

/** Clear for apps without their own symbol, on a light Home: the icon as a dark, colorless version of itself. */
private val clearOnLightFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
    -.17f, -.34f, -.07f, 0f, 175f,
    -.17f, -.34f, -.07f, 0f, 175f,
    -.17f, -.34f, -.07f, 0f, 175f,
    0f, 0f, 0f, .88f, 0f)))

/** White symbols for Clear icons, from the monochrome layer of adaptive icons (Android 13+), cached per app. */
internal object ClearGlyphs {
    private val cache = android.util.LruCache<String, android.graphics.Bitmap>(96)
    private val missing = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    fun cached(id: String): android.graphics.Bitmap? = cache.get(id)

    fun load(context: android.content.Context, app: AppEntry, size: Int = 192): android.graphics.Bitmap? {
        cache.get(app.id)?.let { return it }
        if (android.os.Build.VERSION.SDK_INT < 33 || app.id in missing || app.isShortcut) return null
        val icon = runCatching {
            context.getSystemService(android.content.pm.LauncherApps::class.java)
                .getActivityList(app.packageName, app.user).firstOrNull { it.componentName == app.component }?.getIcon(0)
        }.getOrNull() as? android.graphics.drawable.AdaptiveIconDrawable
        val mono = icon?.monochrome ?: run { missing.add(app.id); return null }
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        // The layer is 108dp with the symbol inside the middle 72dp, the same framing as the icon itself.
        val bleed = (size * .25f).toInt()
        mono.mutate().setBounds(-bleed, -bleed, size + bleed, size + bleed)
        mono.setTint(android.graphics.Color.WHITE)
        mono.draw(canvas)
        cache.put(app.id, bitmap)
        return bitmap
    }
}

/** iOS download progress over an icon: a dark veil with a white pie filling clockwise inside a thin ring. */
@Composable
internal fun InstallRing(progress: Float, modifier: Modifier) {
    val shown by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), label = "install progress")
    val installingText = androidx.compose.ui.res.stringResource(R.string.installing_percent, (progress * 100).toInt())
    Canvas(modifier.semantics { contentDescription = installingText }) {
        drawRect(Color.Black.copy(alpha = .45f))
        val r = size.minDimension * .22f
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Color.White.copy(alpha = .9f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * .14f))
        drawArc(Color.White, -90f, 360f * shown, true, Offset(c.x - r * .78f, c.y - r * .78f), androidx.compose.ui.geometry.Size(r * 1.56f, r * 1.56f))
    }
}

@Composable
private fun CalendarIcon(modifier: Modifier, palette: LivePalette) {
    val tick by rememberMinuteTick()
    val today = remember(tick) { LocalDate.now() }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(22)).background(palette.calendarBackground), contentAlignment = Alignment.Center) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val small = with(density) { (maxWidth * .17f).toSp() }
        val big = with(density) { (maxWidth * .46f).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(),
                color = palette.accent, fontSize = small, fontWeight = FontWeight.SemiBold, lineHeight = small * 1.15f)
            Text(today.dayOfMonth.toString(), color = palette.calendarNumber, fontSize = big,
                fontWeight = FontWeight.Light, lineHeight = big * 1.08f)
        }
    }
}

@Composable
private fun ClockIcon(modifier: Modifier, palette: LivePalette) {
    // The tick is read while drawing, so a second redraws the hands without recomposing the icon.
    val tick = rememberSecondTick()
    val screenshot by ScreenshotMode.on.collectAsStateWithLifecycle()
    Box(modifier.clip(RoundedCornerShape(22)).background(palette.clockBackground)) {
        Canvas(Modifier.fillMaxSize()) {
            tick.value // subscribes this draw to the second tick
            val now = ScreenshotMode.now(screenshot).toLocalTime()
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension * .42f
            drawCircle(palette.clockFace, r, c)
            for (i in 0 until 12) {
                val a = Math.toRadians(i * 30.0 - 90).toFloat()
                val inner = if (i % 3 == 0) r * .78f else r * .84f
                drawLine(palette.clockHands.copy(alpha = if (i % 3 == 0) 1f else .6f),
                    Offset(c.x + inner * cos(a), c.y + inner * sin(a)), Offset(c.x + r * .93f * cos(a), c.y + r * .93f * sin(a)),
                    strokeWidth = r * (if (i % 3 == 0) .05f else .03f), cap = StrokeCap.Round)
            }
            fun hand(fraction: Float, length: Float, width: Float, color: Color, tail: Float = .12f) {
                val a = (fraction * 2 * Math.PI - Math.PI / 2).toFloat()
                drawLine(color, Offset(c.x - r * tail * cos(a), c.y - r * tail * sin(a)),
                    Offset(c.x + r * length * cos(a), c.y + r * length * sin(a)), strokeWidth = r * width, cap = StrokeCap.Round)
            }
            val seconds = now.second.toFloat()
            val minutes = now.minute + seconds / 60f
            val hours = (now.hour % 12) + minutes / 60f
            hand(hours / 12f, .5f, .085f, palette.clockHands)
            hand(minutes / 60f, .74f, .06f, palette.clockHands)
            hand(seconds / 60f, .82f, .025f, palette.secondHand, tail = .2f)
            drawCircle(palette.secondHand, r * .06f, c)
        }
    }
}

private class PackLookup(val icon: android.graphics.Bitmap?)

/** The live icons' inset before the app's own icon is read, and when it can't be: what Samsung's icons measured (2026). */
internal const val LIVE_ICON_INSET = .035f

/** The most a live icon is inset, so a small or oddly shaped icon can't shrink it to nothing. */
internal const val LIVE_ICON_MAX_INSET = .12f

/**
 * How far in from its edges an icon's visible part starts, as a share of its width: 0 for an icon drawn edge to edge, about
 * 0.035 for one with Samsung's margin. Measured on the side with the least margin, so a round or tall icon counts by its
 * widest part, and capped at [LIVE_ICON_MAX_INSET].
 */
internal fun visibleInset(bitmap: android.graphics.Bitmap): Float = runCatching {
    val w = bitmap.width; val h = bitmap.height
    val pixels = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
    visibleInsetOf(pixels, w, h)
}.getOrDefault(LIVE_ICON_INSET)

/** [visibleInset] on raw ARGB pixels, row by row. Pure, for tests. */
internal fun visibleInsetOf(pixels: IntArray, width: Int, height: Int): Float {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return LIVE_ICON_INSET
    fun seen(x: Int, y: Int) = (pixels[y * width + x] ushr 24) > 40
    val left = (0 until width).firstOrNull { x -> (0 until height).any { y -> seen(x, y) } } ?: return LIVE_ICON_INSET
    val right = width - 1 - (width - 1 downTo 0).first { x -> (0 until height).any { y -> seen(x, y) } }
    val top = (0 until height).first { y -> (0 until width).any { x -> seen(x, y) } }
    val bottom = height - 1 - (height - 1 downTo 0).first { y -> (0 until width).any { x -> seen(x, y) } }
    val margin = minOf(left.toFloat() / width, right.toFloat() / width, top.toFloat() / height, bottom.toFloat() / height)
    return margin.coerceIn(0f, LIVE_ICON_MAX_INSET)
}

/** Whether an icon is mostly dark: average luminance of its visible pixels, sampled on a coarse grid. */
internal fun isDarkIcon(bitmap: android.graphics.Bitmap): Boolean = runCatching {
    val step = maxOf(1, bitmap.width / 24)
    var sum = 0.0; var count = 0
    for (y in 0 until bitmap.height step step) for (x in 0 until bitmap.width step step) {
        val c = bitmap.getPixel(x, y)
        if (android.graphics.Color.alpha(c) < 200) continue
        sum += (.2126 * android.graphics.Color.red(c) + .7152 * android.graphics.Color.green(c) + .0722 * android.graphics.Color.blue(c)) / 255.0
        count++
    }
    count > 0 && sum / count < .4
}.getOrDefault(false)

/**
 * Live Clock and Calendar colors for each icon style, like iOS 18: Default is the classic light Calendar and Clock,
 * Dark is the dark-mode versions, Tinted draws the details in the tint color on dark.
 */
internal data class LivePalette(val calendarBackground: Color, val calendarNumber: Color, val accent: Color,
    val clockBackground: Color, val clockFace: Color, val clockHands: Color, val secondHand: Color) {
    companion object {
        /** [onLight]: Home's background is light, so Clear draws dark on a dark-tinted tile instead of white on a white one. */
        fun of(style: IconStyle, tint: Color?, onLight: Boolean = false): LivePalette = when {
            style == IconStyle.TINTED && tint != null -> LivePalette(IconDark, tint, tint, IconDark, IconFace, tint, tint.copy(alpha = .7f))
            style == IconStyle.DARK -> LivePalette(IconDark, Color.White, IconRed, IconDark, IconFace, Color.White, IconOrange)
            style == IconStyle.CLEAR && onLight -> LivePalette(ClearTileOnLight, ClearInkOnLight, ClearInkOnLight.copy(alpha = .85f), ClearTileOnLight,
                Color.Black.copy(alpha = .06f), ClearInkOnLight, ClearInkOnLight.copy(alpha = .7f))
            style == IconStyle.CLEAR -> LivePalette(ClearTile, Color.White, Color.White.copy(alpha = .85f), ClearTile,
                Color.White.copy(alpha = .1f), Color.White, Color.White.copy(alpha = .7f))
            else -> LivePalette(Color.White, Color.Black, IconRedLight, Color.Black, Color.White, Color.Black, IconOrange)
        }
    }
}

private val IconRedLight = FolioColors.RedLight
/** The frosted tile behind Clear icons. */
internal val ClearTile = Color.White.copy(alpha = .2f)
/** The same tile and symbol color on a light Home, where white on white would vanish (iOS adapts Clear the same way). */
internal val ClearTileOnLight = Color.Black.copy(alpha = .1f)
internal val ClearInkOnLight = Color.Black.copy(alpha = .72f)
private val IconDark = FolioColors.SecondaryBackground
private val IconFace = FolioColors.SheetSurface
private val IconRed = FolioColors.Red
private val IconOrange = FolioColors.Orange

internal val BadgeRed = FolioColors.RedLight
private val SoftNeutral = Color(0xFFE5E5EA)

/** iOS-style badge: sits over the icon's top-right corner (or where [placement] says), a dot or a pill that widens for 2+ digits. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.IconBadge(count: Int, style: BadgeStyle, color: Color,
    badgeLook: BadgeLook = BadgeLook.IOS, scale: Float = 1f, placement: BadgePlacement = BadgePlacement.DEFAULT, pop: Boolean = false) {
    val popScale = rememberBadgePop(pop)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val h = (if (style == BadgeStyle.COUNT) maxWidth * .34f else maxWidth * .22f) * scale
        val pill = androidx.compose.foundation.shape.CircleShape
        val fill = when (badgeLook) {
            BadgeLook.GLASS -> FolioColors.SecondaryBackground.copy(alpha = .78f)
            else -> color
        }
        val readable = when {
            badgeLook == BadgeLook.GLASS -> color.takeIf { it.luminance() > .2f } ?: Color.White
            color.luminance() > .62f -> Color.Black.copy(alpha = .85f)
            else -> Color.White
        }
        val look = when (badgeLook) {
            // iOS 7 and later: a flat pill, no shadow or outline.
            BadgeLook.IOS -> Modifier.background(fill, pill)
            // Classic (iOS 6): a white ring, a soft shadow and a glossy top half.
            BadgeLook.CLASSIC -> Modifier.shadow(with(density) { 2.dp }, pill, ambientColor = Color.Black, spotColor = Color.Black)
                .background(fill, pill).border(h * .09f, Color.White, pill)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.White.copy(alpha = .35f), .5f to Color.Transparent), pill)
            BadgeLook.GLASS -> Modifier.background(fill, pill).border(1.dp, Color.White.copy(alpha = .25f), pill)
        }
        Box(Modifier.align(placement.corner.alignment).offset(placement.offsetX(maxWidth.value, h.value).dp, placement.offsetY(h.value).dp)
            .graphicsLayer { scaleX = popScale.value; scaleY = popScale.value }
            .heightIn(min = h).widthIn(min = h)
            .then(look)
            .padding(horizontal = if (style == BadgeStyle.COUNT && count > 9) h * .22f else 0.dp),
            contentAlignment = Alignment.Center) {
            if (style == BadgeStyle.COUNT) {
                val size = with(density) { (h * .6f).toSp() }
                // The count rolls when it changes (motion pass); otherwise it is the plain text it always was.
                RollingCount(count, { if (it > 99) "99+" else it.toString() }, readable, size,
                    androidx.compose.ui.text.TextStyle(lineHeight = size,
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                            androidx.compose.ui.text.style.LineHeightStyle.Trim.Both)))
            }
        }
    }
}

/** Main color of an icon for "Match icon" badges, cached per bitmap. */
internal object BadgeAccents {
    private val cache = android.util.LruCache<android.graphics.Bitmap, Int>(256)
    private val softCache = android.util.LruCache<android.graphics.Bitmap, Int>(256)
    private const val NONE = 0 // grayscale icons fall back to red (or a soft neutral)

    fun cached(bitmap: android.graphics.Bitmap, soft: Boolean = false): Int? =
        (if (soft) softCache else cache).get(bitmap)?.takeIf { it != NONE }

    fun of(bitmap: android.graphics.Bitmap, soft: Boolean = false): Int? {
        if (soft) {
            softCache.get(bitmap)?.let { return it.takeIf { c -> c != NONE } }
            val color = pixels(bitmap)?.let(::softBadgeColor)
            softCache.put(bitmap, color ?: NONE)
            return color
        }
        cache.get(bitmap)?.let { return it.takeIf { c -> c != NONE } }
        val accent = pixels(bitmap)?.let(::dominantAccent)
        cache.put(bitmap, accent ?: NONE)
        return accent
    }

    /** A 24×24 sample of the icon: enough to find its main colors without reading every pixel. */
    private fun pixels(bitmap: android.graphics.Bitmap): IntArray? = runCatching {
        val readable = if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else bitmap
        val small = android.graphics.Bitmap.createScaledBitmap(readable, 24, 24, true)
        IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
    }.getOrNull()
}

/**
 * Soft pastel badge: the icon's three most prominent color groups (transparent, white, black and gray
 * pixels ignored) blended by how much of the icon each covers, then softened like iOS pastels —
 * saturation capped at 40%, brightness raised to at least 90%. Null for icons with no real color.
 */
internal fun softBadgeColor(pixels: IntArray): Int? {
    val weight = FloatArray(12); val rs = FloatArray(12); val gs = FloatArray(12); val bs = FloatArray(12)
    var opaque = 0
    for (p in pixels) {
        if ((p ushr 24) < 160) continue
        opaque++
        val r = (p shr 16 and 255) / 255f; val g = (p shr 8 and 255) / 255f; val b = (p and 255) / 255f
        val max = maxOf(r, g, b); val delta = max - minOf(r, g, b)
        val sat = if (max == 0f) 0f else delta / max
        if (sat < .2f || max < .2f) continue
        val hue = when (max) { r -> ((g - b) / delta).mod(6f); g -> (b - r) / delta + 2f; else -> (r - g) / delta + 4f }
        val bucket = (hue * 2f).toInt().coerceIn(0, 11)
        weight[bucket] += 1f; rs[bucket] += r; gs[bucket] += g; bs[bucket] += b
    }
    val totalWeight = weight.sum()
    val top = weight.indices.sortedByDescending { weight[it] }.take(3).filter { weight[it] >= maxOf(1f, totalWeight * .15f) }
    if (top.isEmpty()) return null
    val total = top.sumOf { weight[it].toDouble() }.toFloat()
    val r = top.sumOf { rs[it].toDouble() }.toFloat() / total
    val g = top.sumOf { gs[it].toDouble() }.toFloat() / total
    val b = top.sumOf { bs[it].toDouble() }.toFloat() / total
    return softened((0xFF shl 24) or ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt())
}

/** Caps saturation at 40% and lifts brightness to at least 90% (HSV), keeping the hue. */
internal fun softened(argb: Int): Int {
    val r = (argb shr 16 and 255) / 255f; val g = (argb shr 8 and 255) / 255f; val b = (argb and 255) / 255f
    val max = maxOf(r, g, b); val min = minOf(r, g, b); val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta).mod(6f))
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    val s = (if (max == 0f) 0f else delta / max).coerceAtMost(.40f)
    val v = max.coerceAtLeast(.90f)
    val c = v * s
    val x = c * (1 - kotlin.math.abs((hue / 60f).mod(2f) - 1))
    val m = v - c
    val (r1, g1, b1) = when ((hue / 60f).toInt().coerceIn(0, 5)) {
        0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = kotlin.math.round((v + m) * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
}

/**
 * The most prominent saturated color in ARGB [pixels], or null when the icon is mostly
 * transparent, gray, black or white. Hues are bucketed and weighted by saturation × brightness.
 */
internal fun dominantAccent(pixels: IntArray): Int? {
    val weight = FloatArray(12); val rs = FloatArray(12); val gs = FloatArray(12); val bs = FloatArray(12)
    var opaque = 0
    for (p in pixels) {
        if ((p ushr 24) < 160) continue
        opaque++
        val r = (p shr 16 and 255) / 255f; val g = (p shr 8 and 255) / 255f; val b = (p and 255) / 255f
        val max = maxOf(r, g, b); val delta = max - minOf(r, g, b)
        val sat = if (max == 0f) 0f else delta / max
        if (sat < .35f || max < .25f) continue
        val hue = when (max) { r -> ((g - b) / delta).mod(6f); g -> (b - r) / delta + 2f; else -> (r - g) / delta + 4f }
        val bucket = (hue * 2f).toInt().coerceIn(0, 11)
        val w = sat * max
        weight[bucket] += w; rs[bucket] += r * w; gs[bucket] += g * w; bs[bucket] += b * w
    }
    val best = weight.indices.maxBy { weight[it] }
    val totalColorWeight = weight.sum()
    if (totalColorWeight < 1.0f || weight[best] < 1.2f) return null
    fun channel(sum: Float) = kotlin.math.round(sum / weight[best] * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(rs[best]) shl 16) or (channel(gs[best]) shl 8) or channel(bs[best])
}

/** Main color of an icon or album art (cached), for Velvet/ColorFlow-style tinting; null until known or for gray images. */
@Composable
internal fun rememberAccent(bitmap: android.graphics.Bitmap?): Color? {
    if (bitmap == null) return null
    val accent by produceState(BadgeAccents.cached(bitmap), bitmap) {
        // The state keeps the last picture's color across a new key, so a song change asks again every time: checking for
        // null here left the card in the first album's color. The old color stays until the new one is known, with no gray between.
        value = BadgeAccents.cached(bitmap) ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BadgeAccents.of(bitmap) }
    }
    return accent?.let { Color(it) }
}

/** [base] mixed toward [accent] by [amount], keeping [base]'s alpha. */
internal fun mixColor(base: Color, accent: Color?, amount: Float): Color = if (accent == null) base else
    Color(base.red + (accent.red - base.red) * amount, base.green + (accent.green - base.green) * amount,
        base.blue + (accent.blue - base.blue) * amount, base.alpha)

/**
 * Clear Badge (in an app's long-press menu): hides the badge for the notifications showing now, without dismissing
 * them. A notification posted later brings the badge back, like iOS. Kept in memory only.
 */
/**
 * What a badge count is filed under: the package name, plus the profile for a copy in another one. Android gives Dual
 * Messenger and work-profile copies the same package name as the original, so counting by package alone showed the
 * original's count on both icons (#561). The profile Folio runs in keeps the bare package name.
 */
internal object BadgeKey {
    fun of(packageName: String, user: android.os.UserHandle?): String =
        if (user == null || user == android.os.Process.myUserHandle()) packageName else "$packageName@$user"
    fun of(app: AppEntry): String = of(app.packageName, app.user)
}

/** The app a notification belongs to, its profile included: what Notification Center, Roll Call and Cabinet group and match by. */
internal val NotificationItem.appKey: String get() = BadgeKey.of(packageName, user)

internal object BadgeClears {
    /**
     * Keys of the notifications that were showing when Clear Badge was tapped. An app updating one of those (a download
     * progressing, music, a summary) keeps the badge cleared; a new notification brings it back.
     */
    val cleared = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    fun clear(packageName: String, items: List<NotificationItem>, user: android.os.UserHandle? = null) {
        val badge = BadgeKey.of(packageName, user)
        val keys = items.filter { BadgeKey.of(it.packageName, it.user) == badge }.map { it.key }
        if (keys.isNotEmpty()) cleared.value = cleared.value + keys
    }

    /** Per badge key: the number, and whether it is reliable ([BadgeTally]). */
    fun tallies(items: List<NotificationItem>, cleared: Set<String>): Map<String, BadgeTally> =
        items.filter { it.key !in cleared }.groupBy { BadgeKey.of(it.packageName, it.user) }.mapValues { BadgeTally.of(it.value) }

    fun counts(items: List<NotificationItem>, cleared: Set<String>): Map<String, Int> =
        tallies(items, cleared).mapValues { it.value.count }

    /** The badge keys that show a dot instead of a number, because Folio only knows a notification exists. */
    fun dots(items: List<NotificationItem>, cleared: Set<String>): Set<String> =
        tallies(items, cleared).filterValues { !it.exact }.keys
}

/**
 * Clear Badges When Opened (Settings › App Icons): an app's badge goes quiet the moment you open the app, instead of
 * waiting for the app itself to clear it. Opening an app remembers the count that was showing as seen, and the badge
 * stays away while the app is still showing that many notifications or fewer. A new notification takes the count past
 * the seen one, so the badge comes straight back.
 *
 * The seen counts live in [LauncherState.badgesSeen], so they survive a restart; nothing is dismissed, and Folio's
 * notification list is left exactly as the phone reports it.
 *
 * Both functions take the seen counts rather than reading a setting, so the caller can gate them
 * ([FeatureGate.BADGES_WHEN_OPENED]) by passing an empty map: a phone the feature is shut for hides no badge, writes
 * nothing, and pays nothing for it.
 */
internal object BadgesWhenOpened {
    /** [counts] with the apps whose badge has already been seen left out. */
    fun visible(counts: Map<String, Int>, seen: Map<String, Int>): Map<String, Int> =
        if (seen.isEmpty()) counts else counts.filterNot { (packageName, count) -> count <= (seen[packageName] ?: 0) }

    /**
     * The seen counts brought down to what each app is showing now, dropping apps with nothing left. Without this, an
     * app whose notifications are swiped away elsewhere (five seen, two left) would hide its next three as well.
     */
    fun trimmed(counts: Map<String, Int>, seen: Map<String, Int>): Map<String, Int> =
        seen.mapNotNull { (packageName, wasSeen) ->
            (counts[packageName] ?: 0).takeIf { it > 0 }?.let { packageName to minOf(wasSeen, it) }
        }.toMap()
}

/** Most icons dark? Samples up to 40 app icons (skipping Clock and Calendar themselves); null if there aren't enough. */
internal fun iconsMostlyDark(icons: List<android.graphics.Bitmap>): Boolean? {
    val sample = icons.take(40)
    if (sample.size < 4) return null
    return sample.count(::isDarkIcon) * 2 > sample.size
}
