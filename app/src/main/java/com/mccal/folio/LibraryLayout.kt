package com.mccal.folio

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

/** The section under a touch [y] down a strip [height] tall that stands for [count] sections, every one reachable by dragging. */
internal fun indexSectionAt(y: Float, height: Float, count: Int): Int =
    if (count <= 0 || height <= 0f) 0 else (y / height * count).toInt().coerceIn(0, count - 1)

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
