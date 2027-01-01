package com.mccal.folio

import android.content.Context
import android.graphics.BitmapFactory
import com.mccal.folio.market.Capability
import com.mccal.folio.market.PackageChange
import com.mccal.folio.market.PackageHost
import com.mccal.folio.market.TweakBundle
import com.mccal.folio.market.TweakId
import com.mccal.folio.market.TweakSetting
import org.json.JSONArray
import org.json.JSONObject

/**
 * The part of the launcher a package may change. `:market` knows nothing about Folio's model, and everything a package
 * does goes through here, so what a package can reach is this file and nothing else.
 */
internal interface MarketLauncher {
    val state: LauncherState
    fun installTweak(feature: TweakFeature)
    fun removeTweak(feature: TweakFeature)
    fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue)

    /** Puts a tweak's options back exactly (the ones a package restore saved). Read-only launchers ignore it. */
    fun setTweakOptions(id: String, options: Map<String, String>) = Unit
    fun applyTheme(theme: FolioTheme)

    /** Duet's look and the fold intensity, from a package. Read-only launchers ignore it. */
    fun setDuet(options: com.mccal.folio.duet.DuetOptions, intensity: Float) = Unit

    /**
     * Installs a piece of art, shows it, and returns what was behind Home before so Undo can put it back.
     *
     * The bytes are written under Folio's own files rather than kept in the package record, because a picture is a
     * file and the library lists files. [sha256] names the picture a record means when [bytes] is empty. Throwing
     * means nothing changed.
     */
    fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String

    /** Puts back what [applyArtBackground] replaced, and forgets the art it installed. */
    fun restoreArtBackground(artId: String, snapshot: String)

    /** Adds a packaged page effect to the picker. Nothing is chosen for the user; returns nothing to restore. */
    fun addPageEffect(effect: PackagedPageEffect) = Unit
    /** Makes an effect that is on the phone the one Home draws, as picking it in Flipbook does. */
    fun choosePageEffect(id: String) = Unit

    /** Takes a packaged page effect out of the picker again (remove, Undo, Safe Mode). */
    fun removePageEffect(id: String) = Unit
}

/** The real launcher behind [MarketLauncher]. */
internal class ModelLauncher(private val model: LauncherModel, private val context: Context) : MarketLauncher {
    override val state get() = model.state.value
    override fun installTweak(feature: TweakFeature) = model.installTweak(feature)
    override fun removeTweak(feature: TweakFeature) = model.removeTweak(feature)
    override fun setTweakOptions(id: String, options: Map<String, String>) = model.setTweakOptions(id, options)
    override fun setFeatureScope(id: String, screen: FolioScreen, value: ScopeValue) = model.setFeatureScope(id, screen, value)
    override fun addPageEffect(effect: PackagedPageEffect) = model.addPackagedEffect(effect)
    override fun choosePageEffect(id: String) = model.setPackagedEffect(id)
    override fun removePageEffect(id: String) = model.removePackagedEffect(id)
    override fun applyTheme(theme: FolioTheme) = model.applyTheme(theme)
    override fun setDuet(options: com.mccal.folio.duet.DuetOptions, intensity: Float) = model.setDuet(options, intensity)

    /**
     * [bytes] is empty when this change came from a record rather than from a package file, because a record does
     * not carry the picture. On the phone that installed it the file is still there and is used as it stands, which
     * is what makes Undo, Safe Mode and Try Again work with no network. On a phone restoring someone else's backup
     * it is not there, and there is nothing honest to do but say so: the package lands in the restore's failed list,
     * turned off, and getting it again from its source is what brings the picture with it.
     */
    override fun applyArtBackground(art: Artwork, bytes: ByteArray, sha256: String): String =
        // The installer turns any refusal into one general message, so the reason goes in the trail on its way out.
        runCatching { putArt(art, bytes, sha256) }.onFailure { Diagnostics.artRefused(art.id, it.message) }.getOrThrow()

    private fun putArt(art: Artwork, bytes: ByteArray, sha256: String): String {
        // Every refusal comes before anything on disk changes. A refusal after the write used to leave an updated id
        // with its old picture renamed away and its new one deleted, and a thrown apply is never restored.
        if (BackgroundLibrary.isBuiltIn(art.id)) error("that wallpaper uses a name that belongs to art inside Folio")
        if (!art.credited) error("that wallpaper doesn't say who made it")
        if (bytes.isNotEmpty()) {
            // Read from the header alone. A few megabytes of WebP can decode to hundreds, and Home would then fail to
            // draw on every start, long after Safe Mode stopped watching this install.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            BackgroundLibrary.sizeProblem(bounds.outWidth, bounds.outHeight)?.let { error("$it (${bounds.outWidth}x${bounds.outHeight})") }
        }
        // Asked before the credit is written: an id already in the library is an update or a package coming back on,
        // and those follow what the user chose since rather than choosing for them (ArtSelection).
        val fresh = BackgroundLibrary.installed(context).none { it.id == art.id }
        val dir = BackgroundLibrary.installedDir(context)
        val file = BackgroundLibrary.artFile(context, art.id)
        if (bytes.isEmpty()) {
            // A record names its picture by hash, and an update may have put that picture aside, so it comes back
            // here. A record written before hashes has none and uses the picture in place, which is all it had.
            val there = if (sha256.isNotEmpty()) BackgroundLibrary.bringBack(dir, art.id, sha256) else file.isFile
            if (!there) error("that wallpaper's picture isn't on this phone. Get it again to put it back")
        } else {
            file.parentFile?.mkdirs()
            // An update overwrites the one file an id has, and the record carries no picture, so undoing the update
            // would reapply the old version's credit over the new version's picture. The picture being replaced is
            // kept beside it, named by its hash, until an older record asks for it or the package is pruned.
            BackgroundLibrary.keepCurrent(dir, art.id)
            file.writeBytes(bytes)
        }
        if (!BackgroundLibrary.record(context, art)) {
            // The credit could not be written down, so the picture goes back to how it was before this call.
            if (bytes.isNotEmpty()) {
                file.delete()
                BackgroundLibrary.unkeep(dir, art.id)
            }
            error("that wallpaper's credit couldn't be saved")
        }
        val was = artSelection(context).applied(art.id, fresh).save()
        Diagnostics.artOn(art.id, fresh, shown = backgroundChoice(context) == BackgroundChoice.Art(art.id))
        LauncherBackgroundCache.changed(null)
        return was
    }

    /**
     * The picture is left on disk. Restoring runs for Undo and for Safe Mode turning a package off as well as for
     * Remove, and only the last of those means "gone": deleting here would make a package that Safe Mode switched
     * off need downloading again to switch back on. [BackgroundLibrary.prune] is what actually clears art whose
     * package is no longer installed.
     */
    override fun restoreArtBackground(artId: String, snapshot: String) {
        // exists(), not artFile().isFile: the snapshot may name art that ships inside Folio, which is an asset with
        // no file, and testing for a file would read that snapshot as nothing and lose the background it recorded.
        val showing = backgroundChoice(context) == BackgroundChoice.Art(artId)
        artSelection(context).restored(artId, BackgroundChoice.parse(snapshot) { id ->
            id != artId && BackgroundLibrary.exists(context, id)
        })
        Diagnostics.artOff(artId, putBack = showing)
        // No file moves here. Safe Mode turning an update off comes through this too, and the update's picture has
        // to be the one in place when it's turned back on. Putting an older version back is the installer applying
        // that version's record, and the record's hash is what brings its picture back (applyArtBackground).
        LauncherBackgroundCache.changed(null)
    }
}

/**
 * Applies a package's changes to Folio, and puts back what they replaced.
 *
 * [capabilities] is only what this build really does: a package asking for anything else is told it needs a newer
 * Folio rather than being half applied. Layouts, wallpapers and icon-pack links come in later phases.
 */
internal class MarketHost(
    private val launcher: MarketLauncher,
    /**
     * Whether a gate is open on this phone. A tweak whose gate is shut is drawn nowhere, so its capability is left out
     * and a package asking for it reads as needing a newer Folio instead of installing to do nothing. Open for every
     * gate unless the session says otherwise (tests, and the store's read-only uses).
     */
    gateOpen: (FeatureGate) -> Boolean = { true },
) : PackageHost {
    override val capabilities = ALL.filterTo(mutableSetOf()) { capability -> gateFor(capability)?.let(gateOpen) ?: true }

    // Added from the Market or from Settings' Tweak Library: either way it's in installedTweaks.
    override fun hasTweak(id: String): Boolean = id in launcher.state.installedTweaks

    override fun alreadyOn(change: PackageChange): String? {
        val tweaks = (change as? PackageChange.Tweaks)?.bundle?.tweaks?.takeIf { it.isNotEmpty() } ?: return null
        if (tweaks.any { !it.enabled || featureFor(it.id)?.id !in launcher.state.installedTweaks }) return null
        // What Home was before someone turned the tweak on: without it. So Remove in the Market does what Remove in Settings does.
        val off = LauncherState()
        return JSONArray().also { all -> tweaks.forEach { all.put(tweakEntry(off, it, featureFor(it.id)!!).put(FROM_SETTINGS, true)) } }.toString()
    }

    override fun wasAlreadyOn(snapshot: String): Boolean =
        snapshotEntries(snapshot).values.let { all -> all.isNotEmpty() && all.all { it.optBoolean(FROM_SETTINGS) } }

    // Read ahead of the change, so a kill between the change and the installer noting its snapshot can still put it back.
    // A wallpaper's snapshot comes from the picture store as it is applied, so that one is not recorded ahead of time.
    override fun snapshotBefore(change: PackageChange): String? = when (change) {
        is PackageChange.Theme -> FolioTheme.of(launcher.state, PREVIOUS_THEME).toJson().toString()
        is PackageChange.Tweaks -> tweakSnapshot(launcher.state, change.bundle)
        is PackageChange.PageEffect -> ""
        else -> null
    }

    override fun apply(change: PackageChange): String = when (change) {
        is PackageChange.Theme -> {
            val theme = FolioTheme.fromJson(change.json) ?: error("that theme file isn't one Folio can read")
            val before = FolioTheme.of(launcher.state, PREVIOUS_THEME).toJson().toString()
            launcher.applyTheme(theme)
            before
        }
        is PackageChange.Tweaks -> {
            val before = tweakSnapshot(launcher.state, change.bundle)
            change.bundle.tweaks.forEach(::applyTweak)
            before
        }
        // Refused here as well as when the package was read, because a change can also arrive from a restored
        // backup record, and a record written before wallpapers carried a credit decodes without one (DES-2b).
        is PackageChange.Wallpaper -> {
            if (!change.credited) error("that wallpaper doesn't say who made it and what it's licensed under")
            launcher.applyArtBackground(
                Artwork(
                    id = change.id, title = change.title, artist = change.artist,
                    license = change.license, detail = change.detail, source = change.source,
                ),
                change.bytes,
                change.pictureSha256,
            )
        }
        is PackageChange.PageEffect -> {
            launcher.addPageEffect(PackagedPageEffect.of(change.id, change.name, change.maxRotation, change.pivot,
                change.shrink, change.cameraWidths, change.channels?.let { runCatching { org.json.JSONObject(it) }.getOrNull() },
                change.icons?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }))
            ""
        }
        // Reading a package already refuses kinds this Folio can't apply; this is the belt to that's braces.
        else -> error("Folio can't apply that yet")
    }

    override fun restore(change: PackageChange, snapshot: String) {
        when (change) {
            is PackageChange.Theme -> FolioTheme.fromJson(snapshot)?.let(launcher::applyTheme)
            is PackageChange.Tweaks -> restoreTweaks(snapshot)
            is PackageChange.Wallpaper -> launcher.restoreArtBackground(change.id, snapshot)
            is PackageChange.PageEffect -> launcher.removePageEffect(change.id)
            else -> Unit
        }
    }

    // Undo of a removal: the same two things an update keeps. Removing puts the tweaks back as they were before the
    // package and clears a chosen effect, and putting the package on again gives only its own settings.
    override fun choiceBefore(change: PackageChange): String? = when (change) {
        is PackageChange.Tweaks -> tweakSnapshot(launcher.state, change.bundle)
        is PackageChange.PageEffect -> CHOSEN.takeIf { launcher.state.packagedEffectId == change.id }
        else -> null
    }

    override fun rechoose(change: PackageChange, choice: String) {
        when (change) {
            is PackageChange.Tweaks -> restoreTweaks(choice)
            is PackageChange.PageEffect -> if (choice == CHOSEN) launcher.choosePageEffect(change.id)
            else -> Unit
        }
    }

    /**
     * A tweak another package that stays on also sets is left as it is: the person still has that package. Which of the
     * two went on first shows in their snapshots when both turn the tweak the same way: the first one read it as it was
     * before (off, for a tweak they turn on), the second read it already on. When this one was first, its entry is the
     * Home before both and goes to the other, so taking that one off later puts it back. Otherwise the other's entry
     * already is, and stays.
     */
    override fun leaveShared(change: PackageChange, snapshot: String, others: List<Pair<PackageChange, String>>): PackageHost.Shared? {
        if (change !is PackageChange.Tweaks) return null
        val mine = runCatching { JSONArray(snapshot) }.getOrNull() ?: return null
        val theirs = others.map { (other, kept) -> (other as? PackageChange.Tweaks)?.let { it.bundle to runCatching { JSONArray(kept) }.getOrNull() } }
        val handed = BooleanArray(others.size)
        val left = JSONArray()
        var shared = false
        for (i in 0 until mine.length()) {
            val entry = mine.optJSONObject(i) ?: continue
            val id = entry.optString("id")
            val setting = change.bundle.tweaks.firstOrNull { it.id.id == id }
            var stillSet = false
            theirs.forEachIndexed { k, other ->
                val (bundle, array) = other ?: return@forEachIndexed
                val otherSetting = bundle.tweaks.firstOrNull { it.id.id == id } ?: return@forEachIndexed
                stillSet = true
                val at = array?.let { a -> (0 until a.length()).firstOrNull { a.optJSONObject(it)?.optString("id") == id } } ?: return@forEachIndexed
                val otherEntry = array.getJSONObject(at)
                val wentOnFirst = setting != null && setting.enabled == otherSetting.enabled &&
                    entry.optBoolean("installed") != setting.enabled && otherEntry.optBoolean("installed") == setting.enabled
                if (wentOnFirst) {
                    array.put(at, entry)
                    handed[k] = true
                }
            }
            if (stillSet) shared = true else left.put(entry)
        }
        if (!shared) return null
        return PackageHost.Shared(left.toString(), others.mapIndexed { k, (_, kept) -> theirs[k]?.second?.takeIf { handed[k] }?.toString() ?: kept })
    }

    // Tweaks, which a person changes after a package sets them (screens, options, Duet's look), and a page effect,
    // which they choose. Taking an effect off and adding it again cleared that choice (tracker bug A1).
    override fun canUpdateInPlace(old: PackageChange, new: PackageChange): Boolean =
        (old is PackageChange.Tweaks && new is PackageChange.Tweaks) ||
            (old is PackageChange.PageEffect && new is PackageChange.PageEffect && old.id == new.id)

    override fun updateInPlace(old: PackageChange, snapshot: String, new: PackageChange): String = when {
        old is PackageChange.Tweaks && new is PackageChange.Tweaks -> updateTweaks(old.bundle, snapshot, new.bundle)
        // The same id with its new numbers, in place: it stays chosen if it was, and stays unchosen if it wasn't.
        old is PackageChange.PageEffect && new is PackageChange.PageEffect && old.id == new.id -> {
            apply(new)
            snapshot
        }
        else -> error("only tweaks and a page effect update in place")
    }

    /**
     * Why an update keeps the person's settings: it moves each tweak from what the old version set to what the new
     * one sets, one setting at a time, instead of putting everything back as it was before the package and setting it
     * again.
     *
     * - A setting both versions give the same value is left as it is now, whatever the person did with it since.
     * - A setting the new version changes takes the new value, unless the person had already moved it off the old
     *   version's value; then theirs stays ("Keep my changes", McCal 4 Oct).
     * - A tweak only the new version names goes on as at a first install; one only the old version named goes back to
     *   how it was before the package, as Remove would put it.
     * - A tweak's options in Settings follow the same rule, one by one ([TweakOptions.afterPackage]). One that neither
     *   version names is never touched.
     *
     * Returns the snapshot the new version keeps: still what was there before the package, so Remove puts back the same
     * Home it would have before the update.
     */
    private fun updateTweaks(old: TweakBundle, snapshot: String, new: TweakBundle): String {
        val before = snapshotEntries(snapshot)
        val kept = JSONArray()
        for (setting in new.tweaks) {
            val feature = featureFor(setting.id) ?: continue
            val was = old.tweaks.firstOrNull { it.id == setting.id }
            // Written before anything changes, as at install, when the old version had nothing to say for this tweak.
            val entry = before[setting.id.id]?.takeIf { was != null } ?: tweakEntry(launcher.state, setting, feature)
            // What Duet's look was before any version of the package touched it: recorded when one first set options. With no
            // record, Duet's own defaults are the only look known to be untouched (tracker bug A2).
            // Only a record from the snapshot counts: an entry made just now (a restore moving from a backup's older
            // version passes no snapshot) holds the look as it is now, which proves nothing untouched.
            val untouchedLook = before[setting.id.id]?.takeIf { was != null && it.has("duet") && !it.optBoolean(DUET_RECORDED_LATER) }
                ?: JSONObject().put("duet", com.mccal.folio.duet.DuetOptions().toJson()).put("foldIntensity", 1.0)
            // The old version left Duet's look alone, so the look now is the one to put back if this one changes it.
            if (setting.id == TweakId.DUET && setting.options.isNotEmpty() && !entry.has("duet")) {
                // Marked: this is the person's look at an update, what Remove puts back, but not proof of what is untouched.
                entry.put("duet", launcher.state.duet.toJson()).put("foldIntensity", launcher.state.foldIntensity.toDouble())
                    .put(DUET_RECORDED_LATER, true)
            }
            kept.put(entry)
            val untouched = if (setting.id == TweakId.DUET) untouchedLook else before[setting.id.id] ?: JSONObject()
            if (was == null) applyTweak(setting) else moveTweak(was, setting, feature, untouched)
        }
        // Last, so a tweak both versions name is settled first.
        for (gone in old.tweaks) {
            if (new.tweaks.none { it.id == gone.id }) before[gone.id.id]?.let(::restoreTweak)
        }
        return kept.toString()
    }

    /** One tweak both versions name, moved from what [was] set to what [now] sets, keeping what the person chose. */
    private fun moveTweak(was: TweakSetting, now: TweakSetting, feature: TweakFeature, before: JSONObject) {
        val installed = feature.id in launcher.state.installedTweaks
        if (was.enabled != now.enabled) {
            // The new version turns the tweak on or off. If the person hadn't already done that themselves, it goes the
            // way a first install of the new version would; otherwise their choice is the one asked for anyway.
            if (installed == was.enabled) {
                applyTweak(now)
                return
            }
        }
        for ((screen, from, to) in listOf(
            Triple(FolioScreen.COVER, was.cover, now.cover),
            Triple(FolioScreen.INNER, was.inner, now.inner),
        )) {
            if (from == to) continue
            // The value the old version set, still there: the person left this screen alone.
            if (FeatureScopes.value(launcher.state.featureScopes, feature.id, screen) == scopeFor(from)) {
                launcher.setFeatureScope(feature.id, screen, scopeFor(to))
            }
        }
        if (!now.enabled) return
        if (now.id == TweakId.DUET) moveDuet(was.options, now.options, before)
        else if (feature.id in launcher.state.installedTweaks) setOptions(feature, was.options, now.options, before.optJSONObject("options"), updating = true)
    }

    /** Puts a package's options for a tweak other than Duet on that tweak's Settings page. */
    private fun setOptions(feature: TweakFeature, was: Map<String, Any>, now: Map<String, Any>, before: JSONObject?, updating: Boolean) {
        val saved = launcher.state.tweakOptions[feature.id].orEmpty()
        val next = TweakOptions.afterPackage(saved, feature.id, words(was), words(now), savedOptions(before), updating)
        if (next != saved) launcher.setTweakOptions(feature.id, next)
    }

    private fun words(options: Map<String, Any>): Map<String, String> = options.filterValues { it is String }.mapValues { it.value as String }

    private fun savedOptions(json: JSONObject?): Map<String, String> = json?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()

    /**
     * Duet's look, one key at a time by the same rule. A key neither version names stays as it is now. A key only
     * the new version names follows it only while it is still what it was before the package ([before]'s look, or Duet's
     * defaults when no version recorded one); a value the person chose stays (tracker bug A2).
     */
    private fun moveDuet(was: Map<String, Any>, now: Map<String, Any>, before: JSONObject) {
        val beforeLook = before.optJSONObject("duet")
        val state = launcher.state
        val look = state.duet.toJson()
        var intensity = state.foldIntensity
        var changed = false
        for (key in DUET_KEYS + INTENSITY) {
            val from = was[key]
            val untouched: Any? = if (key == INTENSITY) before.opt("foldIntensity").takeIf { beforeLook != null } else beforeLook?.opt(key)
            // A key the old version set and this one drops goes back to its untouched value, as Remove would put it,
            // which is also how Undo of an update takes a newly set key back off.
            val to = now[key] ?: (if (from != null) untouched else null) ?: continue
            if (from != null && same(from, to)) continue
            val mine: Any? = if (key == INTENSITY) state.foldIntensity.toDouble() else look.opt(key)
            if (from != null && !same(mine, from)) continue
            if (from == null && (untouched == null || !same(mine, untouched))) continue
            if (key == INTENSITY) intensity = (to as? Number)?.toFloat() ?: continue else look.put(key, to)
            changed = true
        }
        if (changed) launcher.setDuet(com.mccal.folio.duet.DuetOptions.fromJson(look), intensity)
    }

    private fun applyTweak(setting: TweakSetting) {
        val feature = featureFor(setting.id) ?: return
        if (setting.enabled) launcher.installTweak(feature) else launcher.removeTweak(feature)
        launcher.setFeatureScope(feature.id, FolioScreen.COVER, scopeFor(setting.cover))
        launcher.setFeatureScope(feature.id, FolioScreen.INNER, scopeFor(setting.inner))
        // A package that turns a tweak off sets no options for it.
        if (!setting.enabled || setting.options.isEmpty()) return
        if (setting.id == TweakId.DUET) applyDuet(setting.options)
        else setOptions(feature, emptyMap(), setting.options, before = null, updating = false)
    }

    /** Only the keys the package set change; the rest keep what the person has. [DuetOptions.fromJson] clamps. */
    private fun applyDuet(options: Map<String, Any>) {
        val state = launcher.state
        val merged = state.duet.toJson()
        for (key in DUET_KEYS) options[key]?.let { merged.put(key, it) }
        val intensity = (options[INTENSITY] as? Double)?.toFloat() ?: state.foldIntensity
        launcher.setDuet(com.mccal.folio.duet.DuetOptions.fromJson(merged), intensity)
    }

    private fun restoreTweaks(snapshot: String) {
        val array = runCatching { JSONArray(snapshot) }.getOrNull() ?: return
        for (i in 0 until array.length()) array.optJSONObject(i)?.let(::restoreTweak)
    }

    /** Puts one tweak back the way a snapshot entry ([tweakEntry]) says it was. */
    private fun restoreTweak(json: JSONObject) {
        val feature = featureFor(TweakId.from(json.optString("id")) ?: return) ?: return
        if (json.optBoolean("installed")) launcher.installTweak(feature) else launcher.removeTweak(feature)
        for (screen in FolioScreen.entries) {
            val value = ScopeValue.entries.firstOrNull { it.name == json.optString(screen.name) } ?: ScopeValue.DEFAULT
            launcher.setFeatureScope(feature.id, screen, value)
        }
        // Turning a tweak off forgets its options, so removing the package has to put them back with it.
        launcher.setTweakOptions(feature.id, savedOptions(json.optJSONObject("options")))
        // Removing the package puts back the look it replaced, not the default.
        json.optJSONObject("duet")?.let { launcher.setDuet(com.mccal.folio.duet.DuetOptions.fromJson(it), json.optDouble("foldIntensity", 1.0).toFloat()) }
    }

    companion object {
        /** Everything this build can apply when every gate is open. */
        val ALL = setOf(
            Capability.THEME,
            Capability.WALLPAPER,
            Capability.APP_PANELS,
            Capability.DOCK_MAGNIFY,
            Capability.NOTIFICATION_APP_ROW,
            Capability.TINT_NOTIFICATIONS,
            Capability.TINT_MEDIA,
            Capability.PAGE_EFFECTS,
            Capability.PAGE_EFFECT_CHANNELS,
            Capability.PAGE_EFFECT_ICONS,
            Capability.FOLD_TRANSITION,
            Capability.STANDBY_2,
            Capability.STANDBY_2_QUIET_START,
            Capability.LINK_HOME_SNAPSHOT,
        )

        /** The gate a capability's effect is drawn behind, the same one its Tweak Library entry has ([TweakFeature.gate]). */
        fun gateFor(capability: Capability): FeatureGate? = when (capability) {
            Capability.PAGE_EFFECTS, Capability.PAGE_EFFECT_CHANNELS, Capability.PAGE_EFFECT_ICONS -> FeatureGate.PAGE_EFFECTS
            Capability.STANDBY_2, Capability.STANDBY_2_QUIET_START -> FeatureGate.STANDBY_2
            else -> null
        }

        const val PREVIOUS_THEME = "Before this package"
        /** [choiceBefore] for a page effect: it was the one Home drew. */
        const val CHOSEN = "chosen"
        const val INTENSITY = "intensity"
        /** On a snapshot entry: its Duet look was written at an update, not before the package first set one (bug A2). */
        const val DUET_RECORDED_LATER = "duetRecordedAtUpdate"
        /** On a snapshot entry: the tweak was on before its package was written down, from Settings or a backup ([alreadyOn]). */
        const val FROM_SETTINGS = "wasAlreadyOn"

        /** Duet's options a package may set, apart from [INTENSITY], which is the fold's own slider. */
        val DUET_KEYS = listOf("style", "frost", "darkening", "perspective", "direction")

        fun featureFor(id: TweakId): TweakFeature? = TweakFeatures.firstOrNull { it.id == id.id }

        /** A bundle that leaves out a screen means "not there": an override, not the tweak's own default. */
        fun scopeFor(on: Boolean) = if (on) ScopeValue.DEFAULT else ScopeValue.OFF

        /** Equal as options: numbers by value, since a look read back from JSON has floats where a package had doubles. */
        fun same(a: Any?, b: Any?): Boolean =
            if (a is Number && b is Number) kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-4 else a?.toString() == b?.toString()

        /** A snapshot's entries by tweak id. */
        fun snapshotEntries(snapshot: String): Map<String, JSONObject> {
            val array = runCatching { JSONArray(snapshot) }.getOrNull() ?: return emptyMap()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.associateBy { it.optString("id") }
        }

        /** What the tweaks in [bundle] looked like before, so removing the package puts them back exactly. */
        fun tweakSnapshot(state: LauncherState, bundle: TweakBundle): String {
            val array = JSONArray()
            for (setting in bundle.tweaks) {
                val feature = featureFor(setting.id) ?: continue
                array.put(tweakEntry(state, setting, feature))
            }
            return array.toString()
        }

        /** One tweak as it is now, for a snapshot: on the phone or not, each screen, its options, and Duet's look. */
        fun tweakEntry(state: LauncherState, setting: TweakSetting, feature: TweakFeature): JSONObject {
            val json = JSONObject()
                .put("id", setting.id.id)
                .put("installed", feature.id in state.installedTweaks)
            for (screen in FolioScreen.entries) {
                json.put(screen.name, FeatureScopes.value(state.featureScopes, feature.id, screen).name)
            }
            json.put("options", JSONObject(state.tweakOptions[feature.id].orEmpty()))
            if (setting.id == TweakId.DUET && setting.options.isNotEmpty()) {
                json.put("duet", state.duet.toJson()).put("foldIntensity", state.foldIntensity.toDouble())
            }
            return json
        }
    }
}
