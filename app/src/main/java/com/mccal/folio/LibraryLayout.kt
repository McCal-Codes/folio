package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** [preferred] where it reads as text on [background] (WCAG 1.4.3), else whichever of it and the two appearances' colors reads best. */
private fun readableOn(background: Color, preferred: Color, light: Color, dark: Color): Color {
    fun ratio(color: Color) = contrastRatio(color.luminance(), background.luminance())
    return if (ratio(preferred) >= FolioIsland.TEXT_MIN_CONTRAST) preferred else listOf(preferred, light, dark).maxBy(::ratio)
}

/**
 * [palette] as the App Library's glass panel draws with it. Reduce Transparency picks that glass from Home's ink, not from light or
 * dark, so the panel's ink, and whether it counts as dark, follow the glass.
 */
internal fun libraryPanelPalette(palette: DuoPalette): DuoPalette {
    val ink = readableOn(palette.glass, palette.ink, LightDuoPalette.ink, DarkDuoPalette.ink)
    return if (ink == palette.ink) palette else palette.copy(ink = ink, dark = ink == DarkDuoPalette.ink)
}

/**
 * The App Library's glass panel: thin enough for the wallpaper to show, or, with Reduce Transparency ([solid]), the glass as the
 * palette hands it down, which Home has already made nearly solid. Its text is chosen against that glass ([libraryPanelPalette]).
 */
internal fun libraryPanelColor(glass: Color, solid: Boolean): Color = if (solid) glass else glass.copy(alpha = .48f)

/** The faint light across the top of that panel, fading out downward. */
internal val LibraryPanelSheen = Color.White.copy(alpha = .09f)

/** The index's marker pill and large letter: [fill] and the [letter] on it, made together so neither can drift from the other. */
internal data class IndexMarkerColors(val fill: Color, val letter: Color)

internal fun indexMarkerColors(ink: Color, glass: Color) = IndexMarkerColors(ink, readableOn(ink, glass, LightDuoPalette.glass, DarkDuoPalette.glass))

/**
 * The apps the App Library lists anywhere (tiles, Suggestions, Recently Added, A to Z, its index and search): those [keep] accepts,
 * without the hidden ones unless Home apps are being chosen ([editing]). The Hidden tile is the only place hidden apps show.
 */
internal fun libraryApps(apps: List<AppEntry>, hidden: Set<String>, editing: Boolean, keep: (AppEntry) -> Boolean): List<AppEntry> =
    apps.filter { keep(it) && (editing || it.id !in hidden) }

/** The apps behind the locked Hidden tile: the hidden ones [keep] accepts (this profile's). */
internal fun hiddenLibraryApps(apps: List<AppEntry>, hidden: Set<String>, keep: (AppEntry) -> Boolean): List<AppEntry> =
    apps.filter { it.id in hidden && keep(it) }

/** One mark on the A to Z index: a letter that jumps to its section, or a dot standing for the letters between two shown ones. */
internal sealed interface IndexMark {
    data class Letter(val text: String, val section: Int) : IndexMark
    data object Dot : IndexMark
}

/**
 * The marks the letter index shows for [sections] (each heading once, in order) when [slots] marks fit down the strip. All of
 * them when they fit; otherwise letters spread evenly from the first to the last with a dot between each two, so the index
 * still spans A to Z instead of being cut or drawn too small to read. Larger text means fewer slots, so fewer letters.
 */
internal fun indexMarks(sections: List<String>, slots: Int): List<IndexMark> {
    if (sections.isEmpty() || slots <= 0) return emptyList()
    if (sections.size <= slots) return sections.mapIndexed { i, s -> IndexMark.Letter(s, i) }
    val letters = ((slots + 1) / 2).coerceAtLeast(1)
    if (letters == 1) return listOf(IndexMark.Letter(sections.first(), 0))
    val picked = (0 until letters).map { k -> Math.round(k * (sections.size - 1) / (letters - 1).toFloat()) }.distinct()
    return picked.flatMapIndexed { i, section -> if (i == 0) listOf(IndexMark.Letter(sections[section], section))
        else listOf(IndexMark.Dot, IndexMark.Letter(sections[section], section)) }
}

/**
 * The section under a touch [y] down a strip [height] tall drawn as [marks], for [count] sections, every one reachable by dragging.
 * A shown letter answers where it is drawn, and a dot's room is shared by the sections it stands for, so on L · N the dot is M.
 * With fewer than two letters shown there is nothing to go by, and the strip is shared evenly.
 */
internal fun indexSectionAt(y: Float, height: Float, count: Int, marks: List<IndexMark>): Int {
    if (count <= 0 || height <= 0f) return 0
    if (marks.count { it is IndexMark.Letter } < 2) return (y / height * count).toInt().coerceIn(0, count - 1)
    val at = (y / height * marks.size).coerceIn(0f, marks.size - .001f)
    val slot = at.toInt()
    val section = when (val mark = marks[slot]) {
        is IndexMark.Letter -> mark.section
        // A dot always sits between two letters.
        IndexMark.Dot -> {
            val before = (marks[slot - 1] as IndexMark.Letter).section
            val hidden = (marks[slot + 1] as IndexMark.Letter).section - before - 1
            before + 1 + ((at - slot) * hidden).toInt().coerceIn(0, (hidden - 1).coerceAtLeast(0))
        }
    }
    return section.coerceIn(0, count - 1)
}

/** The mark that stands for [section]: its own letter, or the dot between the two shown letters it falls between. -1 with no marks. */
internal fun indexMarkFor(marks: List<IndexMark>, section: Int): Int {
    if (marks.isEmpty()) return -1
    val before = marks.indexOfLast { it is IndexMark.Letter && it.section <= section }
    if (before < 0) return 0
    return if ((marks[before] as IndexMark.Letter).section == section || before == marks.lastIndex) before else before + 1
}

/**
 * The section the index marks as current: the one at the top of the list, whose headings land at [starts]. The last sections
 * cannot reach the top, so once the list is at its end the one [picked] on the index stays marked (-1 for none).
 */
internal fun currentIndexSection(starts: List<Int>, firstVisible: Int, picked: Int, canScrollForward: Boolean): Int {
    val top = starts.indexOfLast { it <= firstVisible }.coerceAtLeast(0)
    return if (!canScrollForward && picked > top && picked <= starts.lastIndex) picked else top
}

/**
 * How much of a list the keyboard covers: the list ends [bottomInWindow] down a window [windowHeight] tall, and the keyboard takes
 * [keyboard] off the window's bottom edge, all in pixels. Nothing with no keyboard (or a floating one, which takes no edge), or when
 * the list already ends above it.
 */
internal fun keyboardCoverPx(bottomInWindow: Float, windowHeight: Int, keyboard: Int): Float =
    if (keyboard <= 0 || windowHeight <= 0) 0f else (bottomInWindow - (windowHeight - keyboard)).coerceIn(0f, bottomInWindow.coerceAtLeast(0f))

/**
 * How many rows the one-list library draws above its A to Z rows, for the letter index: the paused-work note, and one of the web search
 * row (while [searching]) or the Downloading row (only while something is [downloading]: a row with nothing in it is not drawn).
 */
internal fun libraryLeadRows(workPaused: Boolean, editing: Boolean, searching: Boolean, downloading: Boolean): Int =
    (if (workPaused) 1 else 0) + (if (!editing && (searching || downloading)) 1 else 0)

/** The categories pane and the A to Z pane of a wide library, side by side: their widths and the gap between, in one unit. */
internal data class LibrarySplit(val start: Float, val gap: Float, val end: Float)

/**
 * Whether a library [width] wide shows its categories and A to Z list side by side, and how: split on the fold when a book
 * fold crosses the library ([foldStart]..[foldEnd], measured from the library's own start edge) and both sides keep [minPane],
 * otherwise in two even halves with [gap] between. Null when two panes of [minPane] do not fit: one list, as on the cover. On the
 * fold, each pane also keeps [foldGutter] clear of the hinge, so no tile or row touches it.
 */
internal fun librarySplit(width: Float, minPane: Float, gap: Float, foldStart: Float? = null, foldEnd: Float? = null, foldGutter: Float = 0f): LibrarySplit? {
    if (width < minPane * 2 + gap) return null
    if (foldStart != null && foldEnd != null && foldEnd >= foldStart) {
        val start = foldStart - foldGutter
        val end = width - foldEnd - foldGutter
        if (start >= minPane && end >= minPane) return LibrarySplit(start, foldEnd - foldStart + foldGutter * 2, end)
    }
    val half = (width - gap) / 2
    return LibrarySplit(half, gap, half)
}

/** Search result columns for a library [width] wide: one per [minColumn], one to three; split on a fold, two so none sits on it. */
internal fun resultColumns(width: Float, minColumn: Float, split: LibrarySplit?, folded: Boolean): Int = when {
    split == null -> 1
    folded -> 2
    else -> (width / minColumn).toInt().coerceIn(1, 3)
}
