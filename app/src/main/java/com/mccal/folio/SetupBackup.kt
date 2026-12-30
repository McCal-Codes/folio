package com.mccal.folio

import android.content.ComponentName
import org.json.JSONArray
import org.json.JSONObject

/*
 * A layout backup's `setup` section (added in 0.7.0 beta 7): the settings, theme, wallpaper and Market sources that make a
 * Home look and behave the way its owner set it up, so one file brings back the whole setup and not only the icons.
 *
 * Nothing goes in by default. Every key is on an allowlist below, and a unit test fails when Home's saved state gains a
 * key that is on no list, so a new setting is left out of backups until someone decides which side it belongs on. What
 * never goes in (and is also refused on the way back in, so a hand-made file cannot plant it): supporter codes and
 * renewal data, Market keys and pins, the Hidden Apps list, location for Sunrise and Sunset, Simple Mode's people to
 * call, badge counts, Spotlight history, AirPods addresses, Diagnostics and anything Folio measured on this phone.
 *
 * The section is optional and the layout part keeps its version (3), so an older Folio reads the layout and ignores
 * the rest. Everything here is pure (JSON in, JSON out) so the rules are unit tested; [BackupController] does the
 * reading and writing of files and preferences.
 */

/** 1: the first setup section (0.7.0 beta 7). A newer one is refused as a whole, and the layout is still restored. */
const val SETUP_BACKUP_VERSION = 1

/**
 * The oldest saved-state schema a setup section can hold. Folio still writes 9 when nothing needs a newer one
 * ([stateSchemaFor]), so that is the floor; it is also the first with today's 36-cell pages, which the filler layout uses.
 */
private const val SETUP_MIN_STATE_SCHEMA = 9

/** At most this many Market sources ride along; a person adds a handful, and a file listing more is not one Folio made. */
private const val MAX_SETUP_SOURCES = 50
private const val MAX_SETUP_TEXT = 2_000

internal const val SETUP_NEWER_VERSION = "Unsupported setup version"

/** Saved-state keys the layout part of a backup already carries; the setup section never repeats them. */
internal val SETUP_LAYOUT_KEYS = setOf(
    "schema", "pinned", "homeSlots", "leadingSlots", "dock", "widgets", "labels", "folders", "restores", "googleSearch",
    "verticalStatus", "compact", "expanded", "portrait", "appNames", "appIconStyles", "iconActions", "fullWidthRestore",
    LIBRARY_ORGANIZATION_KEY,
)

/**
 * Saved-state keys that never go in a backup. Hidden Apps and Spotlight's hidden list name apps a person kept out of
 * sight; badge counts and the active Focus are this moment, not a setting; the fit rows are measured on this phone's
 * screens; Simple Mode holds people's names and numbers; packaged page effects belong to the Market packages that
 * added them, which a backup carries on their own, and turning on one that may pulse or flash is asked again.
 */
internal val SETUP_NEVER_KEYS = setOf(
    "hiddenApps", "spotlightHidden", "badgesSeen", "activeFocus", "homeFitCompact", "homeFitExpanded", "homeFitUpright",
    "simple", "packagedEffects", "packagedEffectId", "oscillationOk",
)

/** Kept by widget slot number: a restore gives its widgets new numbers, so these follow them ([remapSlotKeys]). */
internal val SETUP_SLOT_KEYS = setOf("widgetStacks", "bigClockStyles")

/** Settings a backup carries: everything Home saves that is not layout, not slot-numbered and not on the never list. */
internal val SETUP_STATE_KEYS = setOf(
    // Home and pages
    SettingKeys.LEFT_HANDED, "minPages", "hiddenPages", "pageStyles", "homeRows", "homeStrip", "searchPill", "swipeDownHome",
    "leftPage", "todayUnfolded", "unfoldedSeamlessGap", "todaySuggestions", "todayWidgets", "addNewAppsToHome", "layoutHistory",
    "pageEffect", "lastPageEffect", "pageScrub", "holdDelay", "labelSize", "iconStacks", "stackRotate", "triggerActions",
    // Icons, folders and badges
    "iconStyle", "iconTint", "iconShape", "iconPack", "iconTintFromWallpaper", "liveIcons", "liveIconLook",
    "folderColumns", "folderBackground", "folderColors", "folderSizes",
    "badgeStyle", "badgeColor", "badgeLook", "badgeSize", "badgesWhenOpened",
    // Look
    "statusStyle", "panelBlur", "widgetGlass", "glassOutline", "tintedGlass", "glassTint", "reduceTransparency", "strongerLabels", "followBatterySaver",
    "roundedCorners", "cornerRadius", "dimWallpaperDark", "homeScrim", "liquidGlass", "homeInk", "systemWallpaper", "wallpaperMotion",
    "motionSpeed", "reduceMotion", "haptics", SettingKeys.HAPTIC_OFF,
    // Dock, island and button bar
    "dockRecentDots", "dockMagnify", SettingKeys.DOCK_EVERYWHERE, "island", SettingKeys.ISLAND_EVERYWHERE,
    SettingKeys.ISLAND_EVENTS_OFF, SettingKeys.ISLAND_ALERTS, SettingKeys.ISLAND_ALERT_APPS_OFF,
    SettingKeys.ISLAND_HIDE_FULL_SCREEN, SettingKeys.ISLAND_HIDE_LANDSCAPE, SettingKeys.ISLAND_HIDE_LANDSCAPE_INNER,
    "railActivitiesUnderStatus", SettingKeys.BUTTON_BAR, SettingKeys.BUTTON_BAR_HEIGHT, SettingKeys.BUTTON_BAR_WIDTH,
    SettingKeys.BUTTON_BAR_ANDROID_ORDER, SettingKeys.BUTTON_BAR_LIGHT, SettingKeys.BUTTON_BAR_FADE,
    // Control Center, notifications and the shade
    "ccControls", "ccLayout", "ccSize", "ccCentered", "ccLeft", "ccLook", "ccMediaPage", "ccConnectivityPage", "ccOpenOn",
    "ccSliderTicks", "ccCloseAfterToggle", "ccCompact", "ccRail", "ncLayout", "ncSplit", "shadeOverApps", "shadePull",
    "shadePullTab", "pullTarget", "notificationClock", "groupNotifications", "notificationSections", "notificationAppRow",
    "tintNotifications", "tintMedia", "appPanels", "folioPanels",
    // Tweaks, fold and StandBy
    "installedTweaks", "featureScopes", "tweakOptions", "foldEffect", "foldSnapshot", "foldIntensity", "duet",
    "stayAwakeOnFold", "lockCover", "standBy", "standByCharging", "standByTent", "standByStands", "standBy2",
    // Search, apps and Focus
    "searchEngine", "searchCustomUrl", "libraryCategories", "libraryWork", "messagesApp", SettingKeys.MESSAGES_AVOID_DOUBLE,
    "focusModes",
)

/**
 * Other preferences a backup carries, by file, key by key. `folio` also holds supporter codes and renewal data, Folio
 * Dev's switches, the learned fold timing and Spotlight's launch log, which is why it is never copied whole.
 */
internal object SetupPrefs {
    const val APPEARANCE = "appearance"
    const val FOLIO = "folio"
    const val SIDE_KEY = "side_key"
    const val LAUNCHER = SettingKeys.PREFS
    const val BACKGROUND = "launcher_background"
    val STORES = listOf(APPEARANCE, FOLIO, SIDE_KEY, LAUNCHER, BACKGROUND)

    private val FOLIO_PREFIXES = listOf("island_style_", "island_pos_", "island_extra_", "island_nudge_", "button_bar_lift_")
    private val FOLIO_KEYS = setOf("fold_motion_ripple", "fold_motion_depth", "fold_motion_light")

    /** Whether [key] in [store] is a setting a backup carries. Theme mode and accent, never the place Sunrise uses. */
    fun allowed(store: String, key: String): Boolean = typeOf(store, key) != null

    /**
     * The type [key] in [store] is read as ("b", "i", "f" or "s"), or null when a backup doesn't carry it. A value of
     * another type would be saved anyway and then throw where Folio reads it, so a file that has one is refused.
     */
    fun typeOf(store: String, key: String): String? = when (store) {
        APPEARANCE -> "s".takeIf { key == "mode" || key == "accent" }
        FOLIO -> when {
            key in FOLIO_KEYS -> "b"
            key == "island_style_custom_color" -> "i"
            key == "island_style_notif_rolling" -> "b"
            FOLIO_PREFIXES.none { key.startsWith(it) && key.length > it.length } -> null
            key.startsWith("island_extra_") || key.startsWith("button_bar_lift_") -> "f"
            else -> "s"
        }
        SIDE_KEY -> "s".takeIf { key == "hold" }
        LAUNCHER -> "b".takeIf { key == SettingKeys.PRIVATE_WHILE_RECORDING }
        // The choice of picture travels as `wallpaper`, beside the photo it may need; the colors of Folio's own art live here.
        // The cover photo's switch travels here too; a backup without it restores with the switch off, as before it existed.
        BACKGROUND -> if (key == PHOTO_COVER_SEPARATE) "b"
            else "s".takeIf { key.startsWith("art_tweaks_") && key.length > "art_tweaks_".length }
        else -> null
    }
}

/** A Market source as a backup carries it: the address and the name it gave, and never the key it was trusted with. */
data class SetupSource(val url: String, val name: String?)

/** A setup section read back and checked, with its settings already moved to this Folio's saved-state form. */
data class SetupSection(
    /** Allowlisted saved-state keys, decoded and written again by this Folio, so an older section is migrated, not trusted. */
    val state: JSONObject,
    /** Per preferences file, the allowlisted values: Boolean, Int, Long, Float or String. */
    val prefs: Map<String, Map<String, Any>>,
    /** The saved form of the wallpaper choice ("photo", "art:<id>", "none"), or null to leave the wallpaper alone. */
    val wallpaper: String?,
    /** The photo behind Home as it was saved (already framed, blurred and dimmed), or null. */
    val photo: ByteArray?,
    val sources: List<SetupSource>,
    /** The photo kept for the cover screen, framed the same way, or null (an older backup, or no separate cover photo). */
    val photoCover: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean = other is SetupSection && state.toString() == other.state.toString() &&
        prefs == other.prefs && wallpaper == other.wallpaper && sources == other.sources &&
        (photo?.contentEquals(other.photo) ?: (other.photo == null)) &&
        (photoCover?.contentEquals(other.photoCover) ?: (other.photoCover == null))
    override fun hashCode() = state.toString().hashCode()
}

/** Words that, anywhere in a parameter's name, mean it signs someone in ("userToken", "client_secret", "x-api-key"). */
private val CREDENTIAL_WORDS_INSIDE = listOf("token", "secret", "password", "passwd", "apikey", "bearer", "jwt", "credential", "session")
/** Short words that mean the same only as a whole part of the name ("auth_code", "sig"), not inside another word ("keyboard"). */
private val CREDENTIAL_PARTS = setOf("key", "auth", "authorization", "sig", "signature", "sid", "pass", "pwd",
    "code", "otp", "hash")

/** Whether a URL parameter named [raw] (as written, possibly encoded) looks like it holds a credential. */
internal fun namesCredential(raw: String): Boolean {
    val name = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    val squashed = name.lowercase().filter { it.isLetterOrDigit() }
    if (CREDENTIAL_WORDS_INSIDE.any { it in squashed }) return true
    val parts = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    return parts.any { it in CREDENTIAL_PARTS } || squashed in CREDENTIAL_PARTS
}

/** `name=value` pairs joined by [separator], without the ones [namesCredential] flags. */
private fun withoutCredentialPairs(text: String, separator: Char): String =
    text.split(separator).filter { it.isNotEmpty() && !namesCredential(it.substringBefore('=')) }.joinToString(separator.toString())

/**
 * [url] without what signs someone in: a user name and password before the host, `;name=value` path parameters, and
 * query or fragment parameters named like a credential (a private search link such as Kagi's carries one). The rest,
 * the `%s` a search address uses included, stays as it is.
 */
internal fun withoutCredentials(url: String): String {
    var out = url
    val scheme = out.indexOf("://")
    if (scheme >= 0) {
        val hostStart = scheme + 3
        val hostEnd = out.indexOfAny(charArrayOf('/', '?', '#'), hostStart).let { if (it < 0) out.length else it }
        val at = out.lastIndexOf('@', hostEnd - 1)
        if (at >= hostStart) out = out.substring(0, hostStart) + out.substring(at + 1)
    }
    val fragmentStart = out.indexOf('#').let { if (it < 0) out.length else it }
    val queryStart = out.indexOf('?').let { if (it < 0 || it > fragmentStart) fragmentStart else it }
    val path = out.substring(0, queryStart).split('/').joinToString("/") { segment ->
        // `;jsessionid=...` and the like; a segment's own name before the first `;` stays.
        if (';' !in segment) segment else segment.substringBefore(';') +
            segment.substringAfter(';').split(';').filter { it.isNotEmpty() && !namesCredential(it.substringBefore('=')) }.joinToString("") { ";$it" }
    }
    val query = if (queryStart < fragmentStart) withoutCredentialPairs(out.substring(queryStart + 1, fragmentStart), '&') else ""
    val fragment = if (fragmentStart < out.length) out.substring(fragmentStart + 1) else null
    // A fragment that is parameters (`#access_token=...`) is filtered like the query; any other fragment stays.
    val keptFragment = fragment?.let { if ('=' in it) withoutCredentialPairs(it, '&') else it }
    return path + (if (query.isEmpty()) "" else "?$query") + (if (keptFragment.isNullOrEmpty()) "" else "#$keptFragment")
}

/**
 * A Market source address a backup may carry: nothing after the path and no user name, so no form of sign-in can ride
 * along, however its parameters are named. Any other source stays on this phone.
 */
internal fun isPlainSourceUrl(url: String): Boolean {
    val afterScheme = url.substringAfter("://", "")
    val authority = afterScheme.substringBefore('/')
    return afterScheme.isNotEmpty() && '@' !in authority && url.none { it == '?' || it == '#' || it == ';' }
}

/** The settings Home saved, cut down to what a backup carries ([SETUP_STATE_KEYS] and [SETUP_SLOT_KEYS]) with the schema. */
internal fun encodeSetupState(state: LauncherState): JSONObject {
    // The App Library's arrangement rides in the layout part, so it must not raise this section's schema either.
    val full = encodeLauncherState(state.copy(libraryOrganization = LibraryOrganization()))
    val out = JSONObject().put("schema", full.getInt("schema"))
    full.keys().forEach { key -> if (key in SETUP_STATE_KEYS || key in SETUP_SLOT_KEYS) out.put(key, full.get(key)) }
    out.optString("searchCustomUrl").takeIf { it.isNotEmpty() }?.let { out.put("searchCustomUrl", withoutCredentials(it)) }
    // Folio's own Today widgets only: an Android one is a widget id bound on this phone, which means nothing on another.
    out.optJSONArray("todayWidgets")?.let { all ->
        out.put("todayWidgets", JSONArray().apply { for (i in 0 until all.length()) all.optJSONObject(i)?.takeIf { it.optInt("id", 0) < 0 }?.let(::put) })
    }
    return out
}

/**
 * [state] with the apps behind the Hidden Apps lock taken out of the settings that name apps, as the layout part leaves
 * them out: island alerts turned off for an app, Icon Stacks, and the messages app.
 */
internal fun withoutHiddenApps(state: LauncherState): LauncherState {
    if (state.hiddenApps.isEmpty()) return state
    val hidden = state.hiddenApps
    val hiddenPackages = hiddenPackages(state)
    return state.copy(
        islandAlertAppsOff = state.islandAlertAppsOff - hiddenPackages,
        iconStacks = state.iconStacks.filterKeys { it !in hidden }.mapValues { (_, apps) -> apps.filterNot { it in hidden } }
            .filterValues { it.isNotEmpty() },
        messagesApp = state.messagesApp?.takeIf { it !in hiddenPackages && it !in hidden },
    )
}

private fun hiddenPackages(state: LauncherState): Set<String> =
    state.apps.filter { it.id in state.hiddenApps }.mapTo(mutableSetOf()) { it.component.packageName } +
        state.hiddenApps.mapNotNull { id -> ComponentName.unflattenFromString(parseProfileAppId(id)?.component ?: id)?.packageName }

/**
 * [restored] with [base]'s settings for [base]'s Hidden Apps kept. A backup never names a hidden app, so without this a
 * restore would turn island alerts back on for one, and drop it from Icon Stacks and the messages app choice.
 */
private fun keepHiddenAppSettings(restored: LauncherState, base: LauncherState): LauncherState {
    if (base.hiddenApps.isEmpty()) return restored
    val hidden = base.hiddenApps
    val packages = hiddenPackages(base)
    val stacks = restored.iconStacks.filterKeys { it !in hidden }.mapValues { (top, apps) ->
        (apps.filterNot { it in hidden } + base.iconStacks[top].orEmpty().filter { it in hidden }).distinct()
    } + base.iconStacks.filterKeys { it in hidden }
    val baseMessagesHidden = base.messagesApp?.let { it in packages || it in hidden } == true
    return restored.copy(
        islandAlertAppsOff = restored.islandAlertAppsOff - packages + (base.islandAlertAppsOff intersect packages),
        iconStacks = stacks.filterValues { it.isNotEmpty() },
        messagesApp = if (baseMessagesHidden) base.messagesApp else restored.messagesApp?.takeIf { it !in packages && it !in hidden },
    )
}

/** Typed, so a float stays a float: preferences refuse a value of another type for a key they already hold. */
internal fun encodeSetupPrefs(store: String, values: Map<String, *>): JSONObject = JSONObject().apply {
    values.toSortedMap().forEach { (key, value) ->
        val type = SetupPrefs.typeOf(store, key) ?: return@forEach
        val typed = when {
            type == "b" && value is Boolean -> JSONObject().put("t", "b").put("v", value)
            type == "i" && value is Int -> JSONObject().put("t", "i").put("v", value)
            type == "f" && value is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
            type == "s" && value is String -> JSONObject().put("t", "s").put("v", value)
            // A value saved with another type than Folio reads is left out rather than carried to another phone.
            else -> null
        }
        typed?.let { put(key, it) }
    }
}

internal fun encodeSetup(
    state: LauncherState,
    prefs: Map<String, Map<String, *>>,
    wallpaper: String?,
    photo: ByteArray?,
    sources: List<SetupSource>,
    photoCover: ByteArray? = null,
): JSONObject = JSONObject().put("version", SETUP_BACKUP_VERSION).put("state", encodeSetupState(withoutHiddenApps(state)))
    .put("prefs", JSONObject().apply { SetupPrefs.STORES.forEach { store -> prefs[store]?.let { put(store, encodeSetupPrefs(store, it)) } } })
    .apply { wallpaper?.let { put("wallpaper", it) } }
    // A source whose address could sign in (anything after its path, a user name) stays on this phone.
    .put("sources", JSONArray().apply { sources.filter { isPlainSourceUrl(it.url) }
        .forEach { put(JSONObject().put("url", it.url).putOpt("name", it.name)) } })
    .apply { photo?.let { put("photo", java.util.Base64.getEncoder().encodeToString(it)) } }
    // Optional: left out unless there is a separate cover photo, so a backup without one is byte for byte what it was.
    .apply { photoCover?.let { put("photoCover", java.util.Base64.getEncoder().encodeToString(it)) } }

/**
 * Reads a setup section, or throws so the whole restore is refused before anything changes. The settings go through
 * the same decoder Folio uses at start-up, with its schema migrations, then are written again in today's form.
 * Keys that are on no allowlist are dropped here, so a hand-made file cannot slip a Hidden Apps list or a supporter
 * code onto the phone.
 */
/**
 * What a restore is about to replace, kept in Folio's own storage only until the restore is over, so that a restore
 * Folio is closed in the middle of can be put back at the next start. [settings] is an [encodeSetupState] of the Home
 * from before, or null over a damaged layout; [hadPhoto] says whether a photo was behind Home.
 */
internal class RestoreJournal(
    val prefs: Map<String, Map<String, Any?>>,
    val wallpaper: String,
    val hadPhoto: Boolean,
    val photoId: String?,
    val settings: JSONObject?,
    /** The same two facts for the cover photo, absent in a journal an earlier Folio wrote. */
    val hadCoverPhoto: Boolean = false,
    val coverPhotoId: String? = null,
)

internal fun encodeRestoreJournal(journal: RestoreJournal): JSONObject = JSONObject()
    .put("prefs", JSONObject().apply { SetupPrefs.STORES.forEach { store -> put(store, encodeSetupPrefs(store, journal.prefs[store].orEmpty())) } })
    .put("wallpaper", journal.wallpaper)
    .put("hadPhoto", journal.hadPhoto)
    .putOpt("photoId", journal.photoId)
    .putOpt("settings", journal.settings)
    .apply { if (journal.hadCoverPhoto) put("hadCoverPhoto", true) }
    .putOpt("coverPhotoId", journal.coverPhotoId)

internal fun decodeRestoreJournal(json: JSONObject): RestoreJournal = RestoreJournal(
    prefs = json.getJSONObject("prefs").let { all ->
        SetupPrefs.STORES.associateWith { store -> all.optJSONObject(store)?.let { decodeSetupPrefs(store, it) }.orEmpty() }
    },
    wallpaper = json.getString("wallpaper"),
    hadPhoto = json.getBoolean("hadPhoto"),
    photoId = json.optString("photoId").takeIf { it.isNotEmpty() },
    settings = json.optJSONObject("settings"),
    hadCoverPhoto = json.optBoolean("hadCoverPhoto", false),
    coverPhotoId = json.optString("coverPhotoId").takeIf { it.isNotEmpty() },
)

internal fun decodeSetup(section: JSONObject): SetupSection {
    val version = (section.get("version") as? Number)?.toInt() ?: error("version must be an integer")
    require(version in 1..SETUP_BACKUP_VERSION) { SETUP_NEWER_VERSION }
    val state = normalizeSetupState(section.getJSONObject("state"))
    val prefs = section.optJSONObject("prefs")?.let { all ->
        SetupPrefs.STORES.associateWith { store -> all.optJSONObject(store)?.let { decodeSetupPrefs(store, it) }.orEmpty() }
            .filterValues { it.isNotEmpty() }
    }.orEmpty()
    val wallpaper = section.optString("wallpaper").takeIf { it.isNotEmpty() }?.also { choice ->
        require(choice == "none" || choice == "photo" || (choice.startsWith("art:") && choice.length in 5..200)) { "Invalid wallpaper" }
    }
    fun jpeg(key: String) = section.optString(key).takeIf { it.isNotEmpty() }?.let { text ->
        java.util.Base64.getDecoder().decode(text).also { bytes ->
            require(bytes.size in 4..MAX_LAYOUT_BACKUP_BYTES) { "Invalid photo" }
            // A JPEG starts FF D8 FF; Folio only ever saves its photo as one.
            require(bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) { "Invalid photo" }
        }
    }
    val photo = jpeg("photo")
    val photoCover = jpeg("photoCover")
    val sourcesArray = section.optJSONArray("sources") ?: JSONArray()
    require(sourcesArray.length() <= MAX_SETUP_SOURCES) { "Too many sources" }
    val sources = List(sourcesArray.length()) { index ->
        val item = sourcesArray.getJSONObject(index)
        val url = item.getString("url").trim()
        // https only, as the Market's own Add Source: a backup can't add a source Folio would refuse by hand.
        require(url.startsWith("https://") && url.length in 9..MAX_SETUP_TEXT && url.none { it.isWhitespace() }) { "Invalid source" }
        SetupSource(url, item.optString("name").takeIf { it.isNotBlank() }?.take(120))
    }.distinctBy { it.url }
    return SetupSection(state, prefs, wallpaper, photo, sources, photoCover)
}

private fun decodeSetupPrefs(store: String, values: JSONObject): Map<String, Any> = buildMap {
    values.keys().forEach { key ->
        val expected = SetupPrefs.typeOf(store, key) ?: return@forEach
        val item = values.getJSONObject(key)
        val raw = item.get("v")
        val type = item.getString("t")
        require(type == expected) { "$key must be of type $expected" }
        put(key, when (type) {
            "b" -> raw as? Boolean ?: error("$key must be a boolean")
            "i" -> (raw as? Number)?.toDouble()?.takeIf { it % 1.0 == 0.0 && it in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() }?.toInt() ?: error("$key must be an integer")
            "f" -> (raw as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: error("$key must be a number")
            "s" -> (raw as? String)?.takeIf { it.length <= MAX_SETUP_TEXT } ?: error("$key must be text")
            else -> error("$key has an unknown type")
        })
    }
}

/**
 * The settings in [raw], migrated to this Folio's form. They are read as a saved state of their own schema around an
 * empty layout (the layout comes from the backup's layout part), decoded the way a start-up decodes, and written again.
 */
internal fun normalizeSetupState(raw: JSONObject): JSONObject {
    val schema = (raw.get("schema") as? Number)?.toInt() ?: error("schema must be an integer")
    require(schema <= STATE_SCHEMA) { SETUP_NEWER_VERSION }
    require(schema >= SETUP_MIN_STATE_SCHEMA) { "Unsupported setup schema" }
    val doc = JSONObject()
    raw.keys().forEach { key -> if (key in SETUP_STATE_KEYS || key in SETUP_SLOT_KEYS) doc.put(key, raw.get(key)) }
    doc.put("schema", schema).put("pinned", JSONArray()).put("homeSlots", JSONArray()).put("dock", JSONArray())
        .put("leadingSlots", JSONArray().apply { repeat(HOME_CELLS) { put(JSONObject.NULL) } })
        .put("widgets", JSONArray()).put("folders", JSONArray()).put("restores", JSONArray())
    val decoded = decodeLauncherState(doc.toString(), legacyRaw = null)
    return encodeSetupState(decoded)
}

/**
 * [base] with the backup's settings in place of its own. Layout, this moment (apps, loading, Undo) and everything on
 * the never list stay [base]'s. [slotMap] gives each backup widget slot its restored number; Smart Stacks keep only
 * Folio's own widgets (an Android widget in a stack was bound on the other phone and would be nothing here).
 */
internal fun withRestoredSettings(base: LauncherState, settings: JSONObject, slotMap: Map<Int, Int>): LauncherState {
    val json = encodeLauncherState(base)
    (SETUP_STATE_KEYS + SETUP_SLOT_KEYS).forEach { json.remove(it) }
    settings.keys().forEach { key -> if (key in SETUP_STATE_KEYS) json.put(key, settings.get(key)) }
    val restoredSlots = base.widgetPlacements.mapTo(mutableSetOf()) { it.slot }
    json.put("widgetStacks", remapSlotKeys(settings.optJSONObject("widgetStacks"), slotMap, restoredSlots) { value ->
        val ids = value as? JSONArray ?: return@remapSlotKeys null
        JSONArray().apply { for (i in 0 until ids.length()) ids.optInt(i, 0).takeIf { it < 0 && it != EMPTY_WIDGET && it != NEEDS_BINDING_WIDGET }?.let(::put) }
            .takeIf { it.length() > 0 }
    })
    json.put("bigClockStyles", remapSlotKeys(settings.optJSONObject("bigClockStyles"), slotMap, restoredSlots) { it as? JSONObject })
    val decoded = decodeLauncherState(json.toString(), legacyRaw = null)
    // What [base] keeps on numbers no restored widget uses is there for Undo, so it stays beside the backup's own.
    return keepHiddenAppSettings(keepLayoutAndMoment(decoded, base), base).copy(
        widgetStacks = base.widgetStacks.filterKeys { it !in restoredSlots } + decoded.widgetStacks,
        bigClockStyles = base.bigClockStyles.filterKeys { it !in restoredSlots } + decoded.bigClockStyles,
        // The backup's own Today widgets, then the Android ones this phone has bound, which a backup never carries.
        todayWidgets = decoded.todayWidgets.filter { it.id < 0 } + base.todayWidgets.filter { it.id >= 0 })
}

/**
 * [settings] put back over [base] once more, after a restore's Market packages went on and changed some of them (a
 * theme package sets icons and colors). Slot-numbered settings and everything else stay [base]'s.
 */
internal fun withRestoredSettingsKeepingSlots(base: LauncherState, settings: JSONObject): LauncherState {
    val json = encodeLauncherState(base)
    SETUP_STATE_KEYS.forEach { json.remove(it) }
    settings.keys().forEach { key -> if (key in SETUP_STATE_KEYS) json.put(key, settings.get(key)) }
    val decoded = decodeLauncherState(json.toString(), legacyRaw = null)
    return keepHiddenAppSettings(keepLayoutAndMoment(decoded, base), base).copy(todayWidgets = decoded.todayWidgets.filter { it.id < 0 } + base.todayWidgets.filter { it.id >= 0 })
}

private fun remapSlotKeys(source: JSONObject?, slotMap: Map<Int, Int>, live: Set<Int>, value: (Any) -> Any?): JSONObject =
    JSONObject().apply {
        source?.keys()?.forEach { key ->
            val slot = slotMap[key.toIntOrNull() ?: return@forEach]?.takeIf { it in live } ?: return@forEach
            value(source.get(key))?.let { put(slot.toString(), it) }
        }
    }

/** [settings]' settings on [base]'s layout, apps and private lists: how Undo puts the settings a restore replaced back. */
internal fun withSettingsOf(base: LauncherState, settings: LauncherState): LauncherState = keepLayoutAndMoment(settings, base)

private fun keepLayoutAndMoment(settings: LauncherState, base: LauncherState): LauncherState = settings.copy(
    apps = base.apps, profiles = base.profiles, folders = base.folders, homeSlots = base.homeSlots, leadingSlots = base.leadingSlots,
    editRevision = base.editRevision, canUndoEdit = base.canUndoEdit, dock = base.dock, widgetPlacements = base.widgetPlacements,
    widgetRestores = base.widgetRestores, googleSearch = base.googleSearch, compact = base.compact, portrait = base.portrait,
    expanded = base.expanded, labels = base.labels, verticalStatus = base.verticalStatus, fullWidthRestore = base.fullWidthRestore,
    appNames = base.appNames, appIconStyles = base.appIconStyles, iconActions = base.iconActions,
    hiddenApps = base.hiddenApps, spotlightHidden = base.spotlightHidden, badgesSeen = base.badgesSeen, activeFocus = base.activeFocus,
    homeFitCompact = base.homeFitCompact, homeFitExpanded = base.homeFitExpanded, homeFitUpright = base.homeFitUpright,
    simple = base.simple, packagedEffects = base.packagedEffects, packagedEffectId = base.packagedEffectId,
    loading = base.loading, homeAppsLoaded = base.homeAppsLoaded, error = base.error,
)
