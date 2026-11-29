package com.mccal.folio

import org.json.JSONObject

/** How the App Library orders its category tiles. Other is last whatever the choice. */
enum class LibrarySort { MOST_APPS, A_TO_Z, CUSTOM }

/** What a person changed about one category: a name of their own, hidden from the tiles, and a place in Custom order. */
data class LibraryCategoryPrefs(val name: String? = null, val hidden: Boolean = false, val position: Int? = null) {
    val isDefault: Boolean get() = name == null && !hidden && position == null
}

/**
 * The App Library as a person arranged it ([FeatureGate.LIBRARY_REVAMP]): apps moved to another category, keyed by package
 * so one choice covers every profile, and each category's name, hidden flag and place. Categories are keyed by their stable
 * enum name. The default value is what every phone had before, and a save holds it only when it is not the default.
 */
data class LibraryOrganization(
    val overrides: Map<String, LibraryCategory> = emptyMap(),
    val categories: Map<LibraryCategory, LibraryCategoryPrefs> = emptyMap(),
    val sort: LibrarySort = LibrarySort.MOST_APPS,
) {
    val isDefault: Boolean get() = overrides.isEmpty() && categories.values.all { it.isDefault } && sort == LibrarySort.MOST_APPS
    fun prefs(category: LibraryCategory): LibraryCategoryPrefs = categories[category] ?: LibraryCategoryPrefs()
}

/** The pure rules behind the organized App Library, kept out of the composables so they can be tested. */
internal object LibraryOrganizer {
    /** A built-in category with fewer apps than this folds into Other, so no tile is a mostly empty square. */
    const val SMALL_CATEGORY = 3
    const val RECENT_LIMIT = 8
    const val RECENT_DAYS = 30
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** The categories an app can be moved to: every one but Suggestions and Recently Added, which are worked out. */
    val choosable: List<LibraryCategory> = LibraryCategory.entries.filter { !it.worked }

    private val LibraryCategory.worked get() = this == LibraryCategory.SUGGESTIONS || this == LibraryCategory.RECENTLY_ADDED

    /** An app's category: the person's choice first, then the one Folio worked out. */
    fun resolve(packageName: String, organization: LibraryOrganization, builtIn: (String) -> LibraryCategory): LibraryCategory =
        organization.overrides[packageName] ?: builtIn(packageName)

    /** A category the person shaped (renamed, placed, or moved an app into) never folds into Other. */
    fun isKept(category: LibraryCategory, organization: LibraryOrganization): Boolean {
        val prefs = organization.prefs(category)
        return prefs.name != null || prefs.position != null || category in organization.overrides.values
    }

    /**
     * The category tiles, in order, each with its apps sorted by [labelOf] under [collator]. Small built-in categories fold
     * into Other, hidden ones are left out, and Other is always last. Suggestions and Recently Added are not here: the
     * library puts them first itself.
     */
    fun <T> tiles(
        apps: List<T>, categoryOf: (T) -> LibraryCategory, labelOf: (T) -> String, organization: LibraryOrganization,
        titleOf: (LibraryCategory) -> String, collator: Comparator<in String> = naturalOrder(),
    ): List<Pair<LibraryCategory, List<T>>> {
        val grouped = apps.groupBy { categoryOf(it).takeUnless { c -> c.worked } ?: LibraryCategory.OTHER }
            .toMutableMap()
        grouped.keys.filter { it != LibraryCategory.OTHER && grouped.getValue(it).size < SMALL_CATEGORY && !isKept(it, organization) }
            .forEach { small -> grouped[LibraryCategory.OTHER] = grouped[LibraryCategory.OTHER].orEmpty() + grouped.remove(small).orEmpty() }
        val byLabel = compareBy(collator, labelOf)
        val shown = grouped.filterKeys { !organization.prefs(it).hidden }.mapValues { (_, list) -> list.sortedWith(byLabel) }
        val order: Comparator<Map.Entry<LibraryCategory, List<T>>> = when (organization.sort) {
            LibrarySort.MOST_APPS -> compareBy({ -it.value.size }, { it.key.ordinal })
            LibrarySort.A_TO_Z -> compareBy<Map.Entry<LibraryCategory, List<T>>, String>(collator) { displayName(it.key, organization, titleOf) }
                .thenBy { it.key.ordinal }
            LibrarySort.CUSTOM -> compareBy({ organization.prefs(it.key).position ?: Int.MAX_VALUE }, { -it.value.size }, { it.key.ordinal })
        }
        return shown.entries.sortedWith(compareBy<Map.Entry<LibraryCategory, List<T>>> { it.key == LibraryCategory.OTHER }.then(order))
            .map { it.key to it.value }
    }

    /** The name a tile shows: the person's own, or the built-in title. */
    fun displayName(category: LibraryCategory, organization: LibraryOrganization, titleOf: (LibraryCategory) -> String): String =
        organization.prefs(category).name ?: titleOf(category)

    /**
     * Recently Added: the newest installs first, up to [RECENT_LIMIT], only ones from the last [RECENT_DAYS] days. An app
     * whose install time is unknown, or in the future (a clock set back), is left out. Empty means no tile.
     */
    fun <T> recentlyAdded(apps: List<T>, installedAt: (T) -> Long?, now: Long): List<T> =
        apps.mapNotNull { app -> installedAt(app)?.takeIf { it in (now - RECENT_DAYS * DAY_MS)..now }?.let { app to it } }
            .sortedByDescending { it.second }.take(RECENT_LIMIT).map { it.first }

    /** The A to Z index for labels already in list order: each heading once, with the position of its first app. */
    fun indexSections(labels: List<String>): List<Pair<String, Int>> {
        val seen = LinkedHashMap<String, Int>()
        labels.forEachIndexed { index, label -> seen.getOrPut(Pinyin.heading(label)) { index } }
        return seen.entries.map { it.key to it.value }
    }

    // Edits. Each returns the new organization; a category back at its defaults has no entry at all.

    /** Moves an app to [category]; null, Suggestions or the one Folio would pick anyway clears the choice. */
    fun withCategory(o: LibraryOrganization, packageName: String, category: LibraryCategory?, builtIn: LibraryCategory?): LibraryOrganization =
        if (category == null || category.worked || category == builtIn) o.copy(overrides = o.overrides - packageName)
        else o.copy(overrides = o.overrides + (packageName to category))

    fun withName(o: LibraryOrganization, category: LibraryCategory, name: String?): LibraryOrganization =
        edit(o, category) { it.copy(name = name?.trim()?.take(MAX_NAME)?.takeIf(String::isNotBlank)) }

    fun withHidden(o: LibraryOrganization, category: LibraryCategory, hidden: Boolean): LibraryOrganization = edit(o, category) { it.copy(hidden = hidden) }

    /** Custom order: each category gets its place in [ordered]; the sort becomes Custom order. */
    fun withOrder(o: LibraryOrganization, ordered: List<LibraryCategory>): LibraryOrganization {
        val places = ordered.filter { !it.worked && it != LibraryCategory.OTHER }.distinct().withIndex().associate { it.value to it.index }
        return choosable.fold(o) { acc, c -> edit(acc, c) { it.copy(position = places[c]) } }.copy(sort = LibrarySort.CUSTOM)
    }

    const val MAX_NAME = 40

    private fun edit(o: LibraryOrganization, category: LibraryCategory, change: (LibraryCategoryPrefs) -> LibraryCategoryPrefs): LibraryOrganization {
        val next = change(o.prefs(category))
        return o.copy(categories = if (next.isDefault) o.categories - category else o.categories + (category to next))
    }

    // Saved form, under `libraryOrganization` in `launcher/state` and in Layout Backup. Unknown names are dropped, so a
    // category a newer Folio added does not break an older read.

    fun toJson(o: LibraryOrganization): JSONObject = JSONObject().apply {
        if (o.overrides.isNotEmpty()) put("overrides", JSONObject().apply { o.overrides.forEach { (pkg, c) -> put(pkg, c.name) } })
        val cats = o.categories.filterValues { !it.isDefault }
        if (cats.isNotEmpty()) put("categories", JSONObject().apply {
            cats.forEach { (c, p) -> put(c.name, JSONObject().apply { p.name?.let { put("name", it) }; if (p.hidden) put("hidden", true); p.position?.let { put("position", it) } }) }
        })
        if (o.sort != LibrarySort.MOST_APPS) put("sort", o.sort.name)
    }

    fun fromJson(j: JSONObject?): LibraryOrganization {
        if (j == null) return LibraryOrganization()
        fun category(name: String) = LibraryCategory.entries.firstOrNull { it.name == name }?.takeIf { !it.worked }
        val overrides = j.optJSONObject("overrides")?.let { o -> o.keys().asSequence().mapNotNull { pkg ->
            category(o.optString(pkg))?.takeIf { pkg.isNotBlank() }?.let { pkg to it } }.toMap() }.orEmpty()
        val categories = j.optJSONObject("categories")?.let { o -> o.keys().asSequence().mapNotNull { key ->
            val c = category(key) ?: return@mapNotNull null
            val p = o.optJSONObject(key) ?: return@mapNotNull null
            LibraryCategoryPrefs(name = p.optString("name").trim().take(MAX_NAME).takeIf { p.has("name") && it.isNotBlank() },
                hidden = p.optBoolean("hidden", false), position = if (p.has("position")) p.optInt("position").coerceAtLeast(0) else null)
                .takeUnless { it.isDefault }?.let { c to it }
        }.toMap() }.orEmpty()
        val sort = LibrarySort.entries.firstOrNull { it.name == j.optString("sort") } ?: LibrarySort.MOST_APPS
        return LibraryOrganization(overrides, categories, sort)
    }
}
