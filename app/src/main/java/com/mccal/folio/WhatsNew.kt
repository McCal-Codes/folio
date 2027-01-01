package com.mccal.folio

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource

/**
 * One version's notes from CHANGELOG.md: its number, date, and bullet points grouped by heading (Added, Changed, Fixed).
 * [betaOf] says which beta of this release first shipped a line (a line ends in a hidden `<!-- beta 3 -->`); it is empty
 * for a release that is not tagged, such as 0.6.0 or an older one, and for those every line counts as the release's own.
 */
data class ReleaseNotes(val version: String, val date: String?, val sections: List<Pair<String, List<String>>>, val betaOf: Map<String, Int> = emptyMap()) {
    /** The betas this release went through, oldest first. */
    val betas: List<Int> get() = betaOf.values.toSortedSet().toList()

    /** Only the lines that first shipped in beta [number], with empty headings dropped. */
    fun forBeta(number: Int): ReleaseNotes = copy(
        sections = sections.map { (heading, items) -> heading to items.filter { betaOf[it] == number } }.filter { it.second.isNotEmpty() },
    )
}

/** A changelog line split into its bold title ("**More rows:** …") and the rest; [title] is null for plain lines. */
data class NoteItem(val title: String?, val detail: String)

internal object WhatsNew {
    /**
     * "**Title:** detail" → title and detail; other lines keep their text, markers and all, because What's New
     * renders them with [MarketText] now rather than showing them as typed.
     */
    fun split(item: String): NoteItem {
        val m = Regex("""^\*\*(.+?):?\*\*:?\s*(.*)$""").find(item.trim())
            ?: return NoteItem(null, item.trim())
        val detail = m.groupValues[2].trim().replaceFirstChar { it.uppercase() }
        return NoteItem(m.groupValues[1].trim().removeSuffix(":"), detail)
    }

    /** The first sentence of a changelog detail, so a feature on the sheet stays one short gray line; the rest stays in the changelog. */
    fun firstSentence(detail: String): String {
        val end = Regex("""[.!?](?=\s+[A-Z"])""").find(detail)?.range?.last ?: return detail
        return detail.substring(0, end + 1)
    }

    /**
     * How long a line's first sentence may be (REL-41). `python tools/changelog.py check` holds every new note to it
     * (MAX_FIRST_SENTENCE there), so the sheet can show the sentence whole instead of cutting it with an ellipsis.
     */
    const val SHORT_MAX = 90

    /** The heading for lines only a tester needs; What's New leaves it out, except on Folio Dev (REL-43). */
    const val TESTERS = "For testers"

    /** What a person reads of a line: a link is its words, and emphasis marks and backticks are not shown. `plain` in tools/changelog.py is the same. */
    fun plain(text: String): String =
        text.replace(Regex("""\[([^\]]+)]\((https://[^)]+)\)"""), "$1").replace("**", "").replace("*", "").replace("`", "")

    /**
     * The one short sentence the sheet shows under a line's title: its first sentence, when that is [SHORT_MAX] characters or
     * fewer as read. A line written before the rule whose first sentence runs longer shows its title alone (null); the
     * full text is in the changelog, one tap away. A line with no title, as in 0.6.5 and older, keeps its first sentence,
     * since it has nothing else to show, and the sheet holds it to two lines.
     */
    fun short(note: NoteItem): String? {
        val first = firstSentence(note.detail)
        return when {
            first.isBlank() -> null
            note.title == null || plain(first).length <= SHORT_MAX -> first
            else -> null
        }
    }

    /** A version's notes as its readers get them: without the [TESTERS] lines, unless this is Folio Dev. */
    fun forReaders(notes: ReleaseNotes, dev: Boolean): ReleaseNotes {
        if (dev) return notes
        val sections = notes.sections.filterNot { it.first.equals(TESTERS, true) }
        // Their beta numbers go too, so a beta of testers' lines alone is not an empty row in Version History.
        val kept = sections.flatMap { it.second }.toSet()
        return notes.copy(sections = sections, betaOf = notes.betaOf.filterKeys { it in kept })
    }

    /** What the sheet lists for the version on screen: the new features, everything else, and the testers' lines apart. */
    data class Lists(val features: List<NoteItem>, val others: List<NoteItem>, val testers: List<NoteItem>)

    fun lists(release: ReleaseNotes?, dev: Boolean): Lists {
        val sections = release?.sections.orEmpty()
        fun of(keep: (String) -> Boolean) = sections.filter { keep(it.first) }.flatMap { it.second }.map(::split)
        return Lists(
            features = of { it.equals("Added", true) },
            others = of { !it.equals("Added", true) && !it.equals(TESTERS, true) },
            testers = if (dev) of { it.equals(TESTERS, true) } else emptyList(),
        )
    }

    /**
     * Where the full-length notes are: CHANGELOG.md in Folio's public repository, as it was at this build's tag. A beta's
     * release page is on the private folio-beta repository, which a browser cannot open, and the tag's file holds every
     * line of the release so far. A dev build, or a version name that is not a tag, opens the file on main.
     */
    fun changelogUrl(versionName: String, dev: Boolean): String {
        val tagged = !dev && Regex("""^\d+\.\d+\.\d+(\.\d+)?(-beta\.\d+)?$""").matches(versionName)
        return "https://github.com/McCal-Codes/folio/blob/${if (tagged) "v$versionName" else "main"}/CHANGELOG.md"
    }

    /** A symbol and color for a feature, chosen from words in its title (a star when nothing matches). */
    fun symbol(title: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Long> {
        val t = title.lowercase(java.util.Locale.ROOT)
        // Whole words only, for the short ones that sit inside others ("import" in "important", "news" in "What's New's").
        fun word(vararg words: String) = words.any { Regex("""\b""" + Regex.escape(it) + """\b""").containsMatchIn(t) }
        return when {
            // Specific words first, so "Discover" is not read as "cover", "Folders" as "fold" or "Spotlight" as nothing at all.
            "wallpaper" in t -> Icons.Rounded.Wallpaper to FolioColors.Value.Cyan
            "discover" in t -> Icons.Rounded.Explore to FolioColors.Value.Teal
            word("glass") -> Icons.Rounded.WaterDrop to FolioColors.Value.CyanLight
            // A feature a release leads with should not fall to the star, and "backup" must win over "setup" in the same title.
            word("backup", "backups") -> Icons.Rounded.Backup to FolioColors.Value.Green
            word("import", "imports") -> Icons.Rounded.FileDownload to FolioColors.Value.Indigo
            word("stories", "story", "news") -> Icons.Rounded.Article to FolioColors.Value.Orange
            word("category", "categories") -> Icons.Rounded.Category to FolioColors.Value.Purple
            "folder" in t -> Icons.Rounded.Folder to FolioColors.Value.Red
            "page overview" in t -> Icons.Rounded.ViewModule to FolioColors.Value.Cyan
            "control center" in t -> Icons.Rounded.ToggleOn to FolioColors.Value.Blue
            "notification" in t -> Icons.Rounded.Notifications to FolioColors.Value.Red
            "widget" in t -> Icons.Rounded.Widgets to FolioColors.Value.Blue
            "panel" in t -> Icons.Rounded.SwipeUp to FolioColors.Value.CyanLight
            "compatib" in t -> Icons.Rounded.VerifiedUser to FolioColors.Value.Green
            "spotlight" in t -> Icons.Rounded.Search to FolioColors.Value.Indigo
            "side bar" in t -> Icons.Rounded.ViewSidebar to FolioColors.Value.Purple
            "landscape" in t -> Icons.Rounded.ScreenRotation to FolioColors.Value.Green
            "turned-off" in t -> Icons.Rounded.PowerSettingsNew to FolioColors.Value.Gray
            "large text" in t -> Icons.Rounded.TextFields to FolioColors.Value.Blue
            "setup" in t -> Icons.Rounded.Home to FolioColors.Value.Cyan
            "settings" in t -> Icons.Rounded.Settings to FolioColors.Value.Gray
            "row" in t || "grid" in t -> Icons.Rounded.GridView to FolioColors.Value.Blue
            "slider" in t || "spacing" in t || "gap" in t -> Icons.Rounded.Tune to FolioColors.Value.Indigo
            "position" in t || "dock" in t -> Icons.Rounded.Dock to FolioColors.Value.Green
            "update" in t -> Icons.Rounded.SystemUpdate to FolioColors.Value.Orange
            "clock" in t || "standby" in t -> Icons.Rounded.Schedule to FolioColors.Value.Pink
            "try" in t || "preview" in t -> Icons.Rounded.Home to FolioColors.Value.Cyan
            "icon" in t -> Icons.Rounded.Apps to FolioColors.Value.Purple
            "cover" in t || "fold" in t || "duo" in t -> Icons.Rounded.Devices to FolioColors.Value.Teal
            "pull" in t || "library" in t || "notification" in t || "shade" in t -> Icons.Rounded.SwipeDown to FolioColors.Value.CyanLight
            "badge" in t || "folder" in t -> Icons.Rounded.Folder to FolioColors.Value.Red
            "gesture" in t || "resistance" in t || "motion" in t || "overscroll" in t -> Icons.Rounded.TouchApp to FolioColors.Value.Indigo
            "widget" in t || "blueprint" in t -> Icons.Rounded.Widgets to FolioColors.Value.Blue
            "lamp" in t || "ambient" in t || "glow" in t || "charging" in t || "flashlight" in t || "torch" in t -> Icons.Rounded.LightMode to FolioColors.Value.Orange
            "tabletop" in t -> Icons.Rounded.Devices to FolioColors.Value.Teal
            "bug" in t || "report" in t || "fix" in t || "stabiliz" in t -> Icons.Rounded.BugReport to FolioColors.Value.Orange
            "roadmap" in t -> Icons.Rounded.Map to FolioColors.Value.Indigo
            "island" in t || "ticker" in t -> Icons.Rounded.Sensors to FolioColors.Value.Indigo
            "theme" in t || "look" in t || "color" in t || "palette" in t || "tint" in t -> Icons.Rounded.Palette to FolioColors.Value.Pink
            // After every part of Home, so "A tweak for the dock" keeps the dock: this is for news about tweaks and the Market themselves.
            "tweak" in t || "market" in t -> Icons.Rounded.Extension to FolioColors.Value.Purple
            // Last, so "Folders blur Home" keeps the folder: a photo wallpaper's Blur and Dim are wallpaper settings.
            "blur" in t -> Icons.Rounded.Wallpaper to FolioColors.Value.Cyan
            // Only for titles nothing above matched, so no earlier title changes its icon.
            "mobile data" in t -> Icons.Rounded.SignalCellularAlt to FolioColors.Value.Green
            word("install", "installs") -> Icons.Rounded.InstallMobile to FolioColors.Value.Blue
            word("guide", "guides") -> Icons.Rounded.Description to FolioColors.Value.Indigo
            word("tent", "light") -> Icons.Rounded.LightMode to FolioColors.Value.Orange
            word("night") -> Icons.Rounded.Bedtime to FolioColors.Value.Indigo
            word("harborline", "cabinet") -> Icons.Rounded.Extension to FolioColors.Value.Purple
            word("flipbook") -> Icons.Rounded.Animation to FolioColors.Value.Pink
            word("jump", "jumps") -> Icons.Rounded.TouchApp to FolioColors.Value.Indigo
            "permission" in t -> Icons.Rounded.PrivacyTip to FolioColors.Value.Gray
            else -> Icons.Rounded.AutoAwesome to FolioColors.Value.Yellow
        }
    }

    /** The hidden marker that ends a changelog line: which beta of the release first shipped it. */
    private val BETA_TAG = Regex("""\s*<!--\s*beta\s+(\d+)\s*-->\s*$""")

    /** The beta number in a version name ("0.7.0-beta.5" is 5); null for a release or a dev build. */
    fun betaNumber(versionName: String): Int? = Regex("""-beta\.(\d+)$""").find(SoftwareUpdate.withoutBuild(versionName))?.groupValues?.get(1)?.toInt()

    private const val PREFS = "whats_new"
    private const val SEEN = "seen_version"

    /** Parses Keep a Changelog sections ("## [1.2.0] - date", "### Added", "- item"); stops at non-version headings. */
    fun parse(markdown: String): List<ReleaseNotes> {
        val releases = mutableListOf<ReleaseNotes>()
        var version: String? = null; var date: String? = null
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        val betaOf = mutableMapOf<String, Int>()
        fun flush() { version?.let { v -> releases += ReleaseNotes(v, date, sections.filter { it.second.isNotEmpty() }.map { it.first to it.second.toList() }, betaOf.toMap()) } }
        markdown.lineSequence().forEach { raw ->
            val line = raw.trimEnd()
            val heading = Regex("""^## \[(\d+\.\d+\.\d+[^\]]*)](?:\s*-\s*(.+))?""").find(line)
            when {
                heading != null -> { flush(); version = heading.groupValues[1]; date = heading.groupValues[2].ifBlank { null }; sections.clear(); betaOf.clear() }
                line.startsWith("## ") -> { flush(); version = null; sections.clear(); betaOf.clear() }
                version != null && line.startsWith("### ") -> sections += line.removePrefix("### ").trim() to mutableListOf()
                version != null && line.startsWith("- ") -> {
                    if (sections.isEmpty()) sections += "" to mutableListOf()
                    // A trailing `<!-- beta N -->` is for What's New, not for the reader of the line: take it off and remember it.
                    val tag = BETA_TAG.find(line)
                    val text = line.removePrefix("- ").replace(BETA_TAG, "").trim()
                    sections.last().second += text
                    if (tag != null) betaOf[text] = tag.groupValues[1].toInt()
                }
            }
        }
        flush()
        return releases
    }

    fun notes(context: Context): List<ReleaseNotes> =
        runCatching { context.assets.open("CHANGELOG.md").bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())

    /** The versionName without build metadata (REL-11): every build of one Folio Dev version shares its notes. */
    fun currentVersion(context: Context): String =
        SoftwareUpdate.withoutBuild(runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "")

    /**
     * The release this build belongs to: [currentVersion] without a pre-release suffix.
     *
     * The changelog has a section per release, not per beta, and a beta shares its release's `versionCode` on
     * purpose so the release installs over it. Matching on the full name meant 0.7.0-beta.1 found no notes and
     * showed nobody what was new in it, which is most of what a beta is for. What is remembered as seen is still
     * the full name, so the release itself shows its notes again over the beta.
     */
    fun releaseVersion(context: Context): String = currentVersion(context).substringBefore('-')

    /**
     * Whether to show What's New now: only after an update to a version with notes, once. A first install records the
     * version without showing (the welcome covers it).
     */
    fun shouldShow(context: Context, firstRun: Boolean): Boolean {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val current = currentVersion(context)
        val seen = prefs.getString(SEEN, null)
        if (seen == current) return false
        if (firstRun || seen == null && !context.getSharedPreferences(SettingKeys.PREFS, 0).contains(SettingKeys.STATE)) {
            markSeen(context); return false
        }
        val base = releaseVersion(context)
        return notes(context).any { it.version == current || it.version == base || it.version.startsWith(base) }
    }

    /** What the sheet shows: the notes for this build, and the earlier releases (and earlier betas of this release) for Version History. */
    data class SheetNotes(val release: ReleaseNotes?, val older: List<ReleaseNotes>)

    /**
     * On a beta only what is new in that beta: beta 5's sheet lists beta 5's lines, and betas 1 to 4 wait in Version History
     * under "0.7.0 beta 4" and so on. The release itself, a dev build, a release with no tagged lines and a beta with
     * nothing of its own show the whole release instead, so the sheet is never empty when the changelog has something.
     */
    fun sheetNotes(notes: List<ReleaseNotes>, current: String): SheetNotes {
        val base = current.substringBefore('-')
        val whole = notes.firstOrNull { it.version == current }
            ?: notes.firstOrNull { it.version == base }
            ?: notes.firstOrNull { it.version.startsWith(base) }
            ?: notes.firstOrNull()
        val beta = betaNumber(current)
        val own = if (whole != null && beta != null && whole.betas.isNotEmpty()) whole.forBeta(beta).takeIf { it.sections.isNotEmpty() } else null
        if (whole == null || own == null || beta == null) return SheetNotes(whole, notes.filter { it != whole })
        val earlier = whole.betas.filter { it < beta }.sortedDescending().map { n -> whole.forBeta(n).copy(version = "${whole.version}-beta.$n", date = null) }
        return SheetNotes(own.copy(version = "${whole.version}-beta.$beta"), earlier + notes.filter { it != whole })
    }

    fun markSeen(context: Context) = context.getSharedPreferences(PREFS, 0).edit().putString(SEEN, currentVersion(context)).apply()
}

/** iOS-style "What's New": the version's changes, each as a title and one short sentence, with a Continue button. */
@androidx.compose.runtime.Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun WhatsNewSheet(onWhatToTest: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = androidx.compose.runtime.remember { WhatsNew.currentVersion(context) }
    val dev = androidx.compose.runtime.remember { DevBuild.isDevApp(context) }
    // The testers' lines come off before the beta's own lines are picked, so a beta that holds nothing else shows the release.
    val shown = androidx.compose.runtime.remember { WhatsNew.sheetNotes(WhatsNew.notes(context).map { WhatsNew.forReaders(it, dev) }, current) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        WhatsNewContent(shown, dev, onWhatToTest, onDismiss = onDismiss, onFullChangelog = {
            // No browser is not worth a message here: the notes on the sheet are still the notes.
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(WhatsNew.changelogUrl(current, dev)))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
    }
}

/**
 * What the sheet holds, apart from the sheet itself so the UI matrix can draw it. In the app's own words short and to the
 * point: a line is its title and one short sentence wherever it appears ([WhatsNew.short]), and [onFullChangelog] is the
 * way to the full text.
 */
@androidx.compose.runtime.Composable
internal fun WhatsNewContent(
    shown: WhatsNew.SheetNotes,
    dev: Boolean,
    onWhatToTest: (() -> Unit)?,
    onFullChangelog: () -> Unit,
    onDismiss: () -> Unit,
    fixesOpenAtFirst: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val release = shown.release
    val older = shown.older
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(setOf<String>()) }
    var showAllFeatures by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var fixesOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(fixesOpenAtFirst) }
    var testersOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val lists = WhatsNew.lists(release, dev)
    val features = lists.features
    val others = lists.others
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(horizontal = FolioSpace.XXL.dp).testTag("whats-new")) {
        // Opened on Fixes and Improvements (the UI matrix's second screen), the list starts at that group: the header, the
        // features shown and the "more" row come before it.
        val fixesIndex = 1 + minOf(features.size, FEATURES_SHOWN) + if (features.size > FEATURES_SHOWN) 1 else 0
        val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = if (fixesOpenAtFirst) fixesIndex else 0)
        androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.weight(1f).edgeFade(listState), state = listState, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
            item {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(top = FolioSpace.MEDIUM.dp, bottom = FolioSpace.SMALL.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    folioIconBitmap(context)?.let { androidx.compose.foundation.Image(it, null, androidx.compose.ui.Modifier.size(72.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))) }
                    androidx.compose.material3.Text(stringResource(R.string.what_s_new_in_folio), color = androidx.compose.ui.graphics.Color.White, fontSize = 30.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = androidx.compose.ui.Modifier.padding(top = FolioSpace.COMFY.dp))
                    release?.let {
                        androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.padding(top = FolioSpace.SMALL.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Text(stringResource(R.string.version_1, it.version), color = FolioColors.Cyan,
                                fontSize = FolioType.FOOTNOTE.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                modifier = androidx.compose.ui.Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(FolioRadius.CONTROL.dp))
                                    .background(FolioColors.Cyan.copy(alpha = .16f)).padding(horizontal = FolioSpace.COMPACT.dp, vertical = FolioSpace.TINY.dp))
                            it.date?.takeIf { d -> !d.equals("Unreleased", true) }?.let { d -> androidx.compose.material3.Text(d,
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = .55f), fontSize = FolioType.COMPACT.sp,
                                modifier = androidx.compose.ui.Modifier.padding(start = FolioSpace.SMALL.dp)) }
                        }
                    }
                    // On a beta build: the testers' list, one tap away.
                    onWhatToTest?.let { open ->
                        FolioButton(stringResource(R.string.what_to_test), open, modifier = androidx.compose.ui.Modifier.padding(top = FolioSpace.MEDIUM.dp).testTag("whats-new-what-to-test"))
                    }
                    if (DevBuild.isDevApp(context) && DevBuild.load(context) != null) {
                        val devInfo = DevBuild.load(context)
                        FolioButton(
                            DevBuild.THIS_BUILD_LABEL + " (" + (devInfo?.sha ?: "") + ")",
                            { onDismiss(); DevBuild.reopen.intValue++ },
                            modifier = androidx.compose.ui.Modifier.padding(top = FolioSpace.SMALL.dp)
                        )
                    }
                }
            }
            // Like a tweak's depiction in Sileo: new features first, each with a soft icon, a title and a line about it;
            // everything else (changes and fixes) folds into one group.
            val shownFeatures = if (showAllFeatures) features else features.take(FEATURES_SHOWN)
            shownFeatures.forEachIndexed { index, note -> item(key = "feature-$index") { FeatureRow(note) } }
            if (features.size > shownFeatures.size) item(key = "more-features") {
                SheetGroup {
                    DisclosureRow((features.size - shownFeatures.size).let { androidx.compose.ui.res.pluralStringResource(R.plurals.more_new_features, it, it) }, open = false, tag = "whats-new-more") { showAllFeatures = true }
                }
            }
            // Changes and fixes, folded, and under them the one way to the full-length text. The row is there with nothing to
            // fold too: a beta of features alone still has more to read in the changelog.
            if (release != null) item(key = "fixes") {
                SheetGroup {
                    if (others.isNotEmpty()) {
                        DisclosureRow(stringResource(R.string.fixes_and_improvements), open = fixesOpen, count = others.size, tag = "whats-new-fixes") { fixesOpen = !fixesOpen }
                        if (fixesOpen) others.forEach { note -> MenuDivider(); NoteLine(note) }
                        MenuDivider()
                    }
                    FullChangelogRow(onFullChangelog)
                }
            }
            // Folio Dev only: the lines written for testers, which the sheet leaves out everywhere else (WhatsNew.forReaders).
            if (lists.testers.isNotEmpty()) item(key = "testers") {
                SheetGroup {
                    DisclosureRow(stringResource(R.string.for_testers), open = testersOpen, count = lists.testers.size, tag = "whats-new-testers") { testersOpen = !testersOpen }
                    if (testersOpen) lists.testers.forEach { note -> MenuDivider(); NoteLine(note) }
                }
            }
            // Version History: every earlier release, collapsed like iOS disclosure rows.
            if (older.isNotEmpty()) item { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(top = FolioSpace.MEDIUM.dp)) { SheetGroupLabel(stringResource(R.string.version_history)) } }
            older.forEach { notes ->
                item(key = "history-${notes.version}") {
                    val open = notes.version in expanded
                    SheetGroup {
                        androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable { expanded = if (open) expanded - notes.version else expanded + notes.version }
                            .padding(horizontal = FolioSpace.LARGE.dp).testTag("history-${notes.version}"), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Text(stringResource(R.string.version_1, notes.version), color = androidx.compose.ui.graphics.Color.White, fontSize = FolioType.CALLOUT.sp,
                                modifier = androidx.compose.ui.Modifier.weight(1f))
                            notes.date?.let { androidx.compose.material3.Text(it, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp) }
                            androidx.compose.material3.Icon(if (open) androidx.compose.material.icons.Icons.Rounded.ExpandLess else androidx.compose.material.icons.Icons.Rounded.ExpandMore,
                                null, tint = androidx.compose.ui.graphics.Color.White.copy(alpha = .4f), modifier = androidx.compose.ui.Modifier.padding(start = FolioSpace.SMALL.dp).size(20.dp))
                        }
                        if (open) {
                            notes.sections.forEach { (heading, items) ->
                                MenuDivider()
                                if (heading.isNotEmpty()) androidx.compose.material3.Text(heading.uppercase(), color = androidx.compose.ui.graphics.Color.White.copy(alpha = .5f),
                                    fontSize = FolioType.GROUP_LABEL.sp, modifier = androidx.compose.ui.Modifier.padding(start = FolioSpace.LARGE.dp, top = FolioSpace.COMPACT.dp))
                                items.forEachIndexed { index, text ->
                                    if (index > 0) MenuDivider()
                                    NoteLine(WhatsNew.split(text))
                                }
                            }
                            MenuDivider()
                            FullChangelogRow(onFullChangelog)
                        }
                    }
                }
            }
        }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = FolioSpace.LARGE.dp).heightIn(min = 52.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(FolioRadius.CARD.dp)).background(LocalAccent.current.fill)
            .clickable(onClick = onDismiss).testTag("whats-new-continue"), contentAlignment = androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.Text(stringResource(R.string.continue_choice), color = androidx.compose.ui.graphics.Color.White, fontSize = FolioType.BODY.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
    }
}

/** Four entries on the first sheet, like Apple's; the rest sit behind "N more new features". Matches WNS_SHOWN in the Lab scene. */
internal const val FEATURES_SHOWN = 4

/**
 * A new feature, Apple's way: the same solid colored tile as What to Test, a bold title and one short gray sentence, with no
 * card around it. A line written before the 90-character rule may have no sentence to show ([WhatsNew.short]); its title
 * then sits level with the tile.
 */
@androidx.compose.runtime.Composable
internal fun FeatureRow(note: NoteItem, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val short = WhatsNew.short(note)
    androidx.compose.foundation.layout.Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = FolioSpace.SMALL.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = if (short == null) androidx.compose.ui.Alignment.CenterVertically else androidx.compose.ui.Alignment.Top
    ) {
        EntryTile(note.title ?: note.detail)
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(start = FolioSpace.LARGE.dp).weight(1f)) {
            note.title?.let {
                androidx.compose.material3.Text(
                    it,
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = FolioType.BODY.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                )
            }
            short?.let { ShortSentence(it, titled = note.title != null, modifier = androidx.compose.ui.Modifier.padding(top = FolioSpace.HAIR.dp)) }
        }
    }
}

/** A change, a fix or an older version's line inside a group: its title, then its one short sentence when it has one. */
@androidx.compose.runtime.Composable
internal fun NoteLine(note: NoteItem) {
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth()
        .padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp).semantics(mergeDescendants = true) {}) {
        note.title?.let {
            androidx.compose.material3.Text(it, color = androidx.compose.ui.graphics.Color.White, fontSize = FolioType.SUBHEAD.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        WhatsNew.short(note)?.let { ShortSentence(it, titled = note.title != null) }
    }
}

/**
 * The gray sentence under a title. Under a title it is 90 characters or fewer by rule, so it is never cut; a line with no
 * title (0.6.5 and older) can run long, and is held to two lines, as a feature's was before the rule.
 */
@androidx.compose.runtime.Composable
private fun ShortSentence(text: String, titled: Boolean, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    androidx.compose.material3.Text(
        MarketText.inline(text, LocalAccent.current.ink),
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = .78f),
        fontSize = FolioType.SUBHEAD.sp,
        maxLines = if (titled) Int.MAX_VALUE else 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** The way from the short notes to the full-length ones: the changelog, which opens in the browser. */
@androidx.compose.runtime.Composable
internal fun FullChangelogRow(onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clickable(onClickLabel = stringResource(R.string.open_in_your_browser), role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
        .padding(horizontal = FolioSpace.LARGE.dp).testTag("whats-new-full-changelog"), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.material3.Text(stringResource(R.string.full_changelog), color = LocalAccent.current.ink, fontSize = FolioType.CALLOUT.sp,
            modifier = androidx.compose.ui.Modifier.weight(1f))
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.OpenInNew, null, tint = LocalAccent.current.ink,
            modifier = androidx.compose.ui.Modifier.padding(start = FolioSpace.SMALL.dp).size(20.dp))
    }
}

/** A row that opens more below it, with an optional count, like an iOS disclosure row. */
@androidx.compose.runtime.Composable
internal fun DisclosureRow(label: String, open: Boolean, count: Int? = null, tag: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick)
        .padding(horizontal = FolioSpace.LARGE.dp).testTag(tag), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.material3.Text(label, color = androidx.compose.ui.graphics.Color.White, fontSize = FolioType.CALLOUT.sp,
            modifier = androidx.compose.ui.Modifier.weight(1f))
        count?.let { androidx.compose.material3.Text("$it", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .55f), fontSize = FolioType.SUBHEAD.sp) }
        androidx.compose.material3.Icon(if (open) androidx.compose.material.icons.Icons.Rounded.ExpandLess else androidx.compose.material.icons.Icons.Rounded.ExpandMore,
            null, tint = androidx.compose.ui.graphics.Color.White.copy(alpha = .4f), modifier = androidx.compose.ui.Modifier.padding(start = FolioSpace.SMALL.dp).size(20.dp))
    }
}
