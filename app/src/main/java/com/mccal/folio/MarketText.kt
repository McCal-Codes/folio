package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/**
 * The part of Markdown a package's page is allowed to use, close to what a Reddit post can do.
 *
 * `format-v1.md` promises authors headings, lists, quotes, code, tables, lines and the usual emphasis and links, and
 * nothing else: no HTML and no images. Whatever is outside that is left exactly as it was typed, which is the safe way
 * round: an author's stray asterisk shows up as an asterisk rather than swallowing the rest of a sentence (MKT-11).
 *
 * Deliberately not a full Markdown parser. It is a few rules over text a signed source published, and the only
 * things it can produce are styled text and an https link, so there is nothing here for a page to escape into.
 * [MarketPageText] draws what it finds.
 */
internal object MarketText {

    /**
     * An installer's or source's reason said on its own line: a banner or the console. The reasons start in lower case
     * because they also go inside a sentence ("Cabinet couldn't go on (that download ...)"), and on their own they read
     * as a fragment (beta 9 QA: "that download doesn't match the source's checksum").
     */
    fun standalone(reason: String): String = reason.replaceFirstChar { it.uppercase() }

    /** One piece of a page, with its words still as typed: [inline] styles them when they are drawn. */
    sealed interface Block {
        data class Para(val text: String) : Block
        /** [level] is 1 to 6, from the number of `#`. */
        data class Heading(val level: Int, val text: String) : Block
        /** A list line. [marker] is "•" or the author's own number ("2."), [level] how far it is indented, from 0. */
        data class Item(val marker: String, val level: Int, val text: String) : Block
        data class Quote(val blocks: List<Block>) : Block
        data class Code(val text: String) : Block
        /** [rows] start with the header row, and each has as many cells as the header. */
        data class Table(val align: List<Align>, val rows: List<List<String>>) : Block
        data object Line : Block
    }

    enum class Align { START, CENTER, END }

    /** The blocks of a page. A blank line ends a paragraph; its wrapped lines are joined back up, the way Markdown wraps. */
    fun blocks(source: String, depth: Int = 0): List<Block> = buildList {
        val lines = source.replace("\r\n", "\n").split('\n')
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) add(Block.Para(paragraph.joinToString(" ")))
            paragraph.clear()
        }
        var at = 0
        while (at < lines.size) {
            val line = lines[at].trim()
            // The line above was a list line, so plain words here are the rest of it, wrapped.
            val wrapped = (lastOrNull() as? Block.Item)?.takeIf { paragraph.isEmpty() && at > 0 && lines[at - 1].isNotBlank() }
            val heading = HEADING.matchEntire(line)
            val item = ITEM.matchEntire(lines[at])
            val fenceEnd = if (FENCE_OPEN.matches(line)) (at + 1 until lines.size).firstOrNull { lines[it].trim() == FENCE } else null
            val table = if (paragraph.isEmpty()) tableAt(lines, at) else null
            when {
                line.isEmpty() -> flush()
                // A fence nobody closed is not code: it stays as it was typed.
                fenceEnd != null -> {
                    flush()
                    add(Block.Code(lines.subList(at + 1, fenceEnd).joinToString("\n") { it.trimEnd() }))
                    at = fenceEnd
                }
                isQuote(line) && depth < MAX_QUOTES -> {
                    flush()
                    val end = (at until lines.size).firstOrNull { !isQuote(lines[it].trim()) } ?: lines.size
                    add(Block.Quote(blocks(lines.subList(at, end).joinToString("\n") { it.trimStart().removePrefix(">").removePrefix(" ") }, depth + 1)))
                    at = end - 1
                }
                table != null -> { add(table); at += table.rows.size } // the header, the dashes, then the rest
                LINE.matches(line) -> { flush(); add(Block.Line) }
                heading != null -> { flush(); add(Block.Heading(heading.groupValues[1].length, heading.groupValues[2])) }
                item != null && startsList(item.groupValues[2], paragraph.isNotEmpty()) -> {
                    flush()
                    val (indent, marker, text) = item.destructured
                    val level = (indent.replace("\t", "  ").length / 2).coerceAtMost(MAX_LEVEL)
                    add(Block.Item(if (marker[0].isDigit()) marker.dropLast(1) + "." else "•", level, text))
                }
                wrapped != null -> this[lastIndex] = wrapped.copy(text = wrapped.text + " " + line)
                else -> paragraph += line
            }
            at++
        }
        flush()
    }

    /** `>!` opens a spoiler on Reddit. Folio has none, so it stays as typed instead of becoming half a quote. */
    private fun isQuote(line: String) = line.startsWith(">") && !line.startsWith(">!")

    /** A wrapped sentence can start a line with "2026. ", so in the middle of a paragraph only "1." begins a numbered list. */
    private fun startsList(marker: String, midParagraph: Boolean) = !midParagraph || !marker[0].isDigit() || marker.dropLast(1) == "1"

    /** The table whose header is line [at]: the line under it must be all dashes, with as many columns. */
    private fun tableAt(lines: List<String>, at: Int): Block.Table? {
        if ('|' !in lines[at] || at + 1 >= lines.size) return null
        val header = cells(lines[at])
        val rule = cells(lines[at + 1])
        if (header.size < 2 || rule.size != header.size || !rule.all(RULE_CELL::matches)) return null
        val align = rule.map { if (!it.endsWith(":")) Align.START else if (it.startsWith(":")) Align.CENTER else Align.END }
        val rows = lines.drop(at + 2).takeWhile { '|' in it }.map(::cells)
        // A row with more cells than the header would lose words, so it is not a table and stays as typed (MKT-11).
        if (rows.any { it.size > header.size }) return null
        return Block.Table(align, listOf(header) + rows.map { row -> List(header.size) { row.getOrElse(it) { "" } } })
    }

    /** The cells of a table line; `\|` is a bar inside a cell. */
    private fun cells(line: String): List<String> {
        val row = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        return row.split(CELL_BAR).map { it.trim().replace("\\|", "|") }
    }

    /**
     * Emphasis and links inside one paragraph.
     *
     * `**bold**`, `*italic*` (and `_italic_`), `[words](https://…)`. A marker with nothing to close it, or a link to
     * anything but https, is left as the author typed it rather than guessed at. Words between two backticks (a file
     * name, a setting) are shown as typed, without the backticks and without reading markers inside them.
     *
     * A package's [page] can also use `~~struck~~`, `^(raised)`, a bare https address, and `\*` for a plain asterisk, and
     * its backticked words are drawn as code. What's New and Tips keep to the few above.
     */
    fun inline(source: String, link: Color = FolioColors.BlueOnDark, page: Boolean = false): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < source.length) {
            val rest = source.substring(i)
            val wordBefore = i > 0 && source[i - 1].isLetterOrDigit()
            val emphasis = MARKERS.firstOrNull { (page || !it.pageOnly) && rest.startsWith(it.mark) && !(page && wordBefore && it.mark[0] == '_') }
            val closed = emphasis?.let { closing(rest, it.mark, page) }
            val linked = LINK.matchAt(rest, 0)?.takeIf { it.groupValues[2].startsWith("https://") }
            val code = if (rest.startsWith("`")) rest.indexOf('`', 1).takeIf { it > 1 } else null
            val raised = if (page) RAISED.matchAt(rest, 0) else null
            val bare = if (page && !wordBefore) BARE_LINK.matchAt(rest, 0)?.value?.let(::trimAddress) else null
            when {
                page && rest.length > 1 && rest[0] == '\\' && rest[1] in ESCAPABLE -> {
                    append(rest[1])
                    i += 2
                }
                code != null -> {
                    if (page) withStyle(CODE) { append(rest.substring(1, code)) } else append(rest.substring(1, code))
                    i += code + 1
                }
                emphasis != null && closed != null -> {
                    withStyle(emphasis.style) { append(inline(rest.substring(emphasis.mark.length, closed), link, page)) }
                    i += closed + emphasis.mark.length
                }
                linked != null -> {
                    val url = linked.groupValues[2]
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link)))) {
                        append(inline(linked.groupValues[1], link))
                    }
                    i += linked.value.length
                }
                bare != null -> {
                    withLink(LinkAnnotation.Url(bare, TextLinkStyles(SpanStyle(color = link)))) { append(bare) }
                    i += bare.length
                }
                raised != null -> {
                    withStyle(SUPERSCRIPT) { append(inline(raised.groupValues[1], link, page)) }
                    i += raised.value.length
                }
                else -> {
                    append(source[i])
                    i++
                }
            }
        }
    }

    /**
     * Where the [mark] that opens [rest] closes. On a package's page emphasis hugs its words, as on Reddit, so
     * "2 * 3 * 4" keeps its asterisks, and an underscore inside a word (`snake_case_name`) is just an underscore.
     */
    private fun closing(rest: String, mark: String, page: Boolean): Int? {
        if (page && rest.getOrNull(mark.length)?.isWhitespace() == true) return null
        var end = rest.indexOf(mark, mark.length)
        while (end >= 0) {
            val hugs = !page || (!rest[end - 1].isWhitespace() && (mark[0] != '_' || rest.getOrNull(end + mark.length)?.isLetterOrDigit() != true))
            // `\*` inside the words is a plain asterisk, not the end of them (and `\\` is a plain backslash, so it escapes nothing).
            // Counted in place: a page can hold hundreds of markers, and copying the text for each one adds up.
            if (end > mark.length && hugs && !(page && backslashesBefore(rest, end) % 2 == 1)) return end
            end = rest.indexOf(mark, end + 1)
        }
        return null
    }

    private fun backslashesBefore(text: String, end: Int): Int {
        var at = end
        while (at > 0 && text[at - 1] == '\\') at--
        return end - at
    }

    /** A bare address without the full stop or bracket that belongs to the sentence around it. */
    private fun trimAddress(found: String): String? {
        var address = found.trimEnd('.', ',', ';', ':', '!', '?', '"', '\'', '*', '_', '~')
        while (address.endsWith(')') && address.count { it == ')' } > address.count { it == '(' }) address = address.dropLast(1)
        return address.takeIf { it.length > "https://".length }
    }

    private data class Marker(val mark: String, val style: SpanStyle, val pageOnly: Boolean = false)

    /** Longest first, so `**bold**` isn't read as an empty italic. */
    private val MARKERS = listOf(
        Marker("**", SpanStyle(fontWeight = FontWeight.SemiBold)),
        Marker("__", SpanStyle(fontWeight = FontWeight.SemiBold)),
        Marker("~~", SpanStyle(textDecoration = TextDecoration.LineThrough), pageOnly = true),
        Marker("*", SpanStyle(fontStyle = FontStyle.Italic)),
        Marker("_", SpanStyle(fontStyle = FontStyle.Italic)),
    )

    private val CODE = SpanStyle(fontFamily = FontFamily.Monospace, background = Color.White.copy(alpha = .12f))
    private val SUPERSCRIPT = SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = .75.em)

    private const val FENCE = "```"
    /** How deep a quote inside a quote may go, and how far a list may be indented. */
    private const val MAX_QUOTES = 4
    private const val MAX_LEVEL = 3
    private const val ESCAPABLE = "\\`*_{}[]()<>#+-.!~^|"

    /** Three backticks, with or without the name of a language. */
    private val FENCE_OPEN = Regex("""```[^`\s]*""")
    private val LINK = Regex("""\[([^\[\]]{1,200})]\(([^()\s]{1,500})\)""")
    private val BARE_LINK = Regex("""https://[^\s<>]{1,500}""")
    private val RAISED = Regex("""\^\(([^()]{1,200})\)""")
    private val HEADING = Regex("""(#{1,6})\s+(\S.*)""")
    private val ITEM = Regex("""(\s*)([-*+]|\d{1,3}[.)])\s+(\S.*)""")
    private val LINE = Regex("""-{3,}|\*{3,}|_{3,}""")
    private val RULE_CELL = Regex(""":?-+:?""")
    private val CELL_BAR = Regex("""(?<!\\)\|""")
}
