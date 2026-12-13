package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The words an author wrote on a package's page, drawn from the Markdown `format-v1.md` allows ([MarketText]). */
@Composable
internal fun MarketPageText(source: String, modifier: Modifier = Modifier) {
    val blocks = remember(source) { MarketText.blocks(source) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) { PageBlocks(blocks, Color.White.copy(alpha = .85f)) }
}

@Composable
private fun PageBlocks(blocks: List<MarketText.Block>, ink: Color) {
    blocks.forEach { block ->
        when (block) {
            is MarketText.Block.Para -> PageWords(block.text, ink)
            is MarketText.Block.Heading -> PageWords(
                block.text, Color.White, size = when (block.level) { 1 -> FolioType.TITLE3; 2 -> FolioType.BODY; else -> FolioType.CALLOUT },
                weight = FontWeight.SemiBold, modifier = Modifier.padding(top = FolioSpace.TINY.dp).semantics { heading() },
            )
            is MarketText.Block.Item -> Row(Modifier.padding(start = (FolioSpace.TINY + block.level * FolioSpace.LARGE).dp)) {
                PageWords(block.marker, ink, modifier = Modifier.widthIn(min = FolioSpace.LARGE.dp))
                PageWords(block.text, ink, modifier = Modifier.weight(1f))
            }
            is MarketText.Block.Quote -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(Color.White.copy(alpha = .3f)))
                Column(Modifier.weight(1f).padding(start = FolioSpace.MEDIUM.dp), verticalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
                    PageBlocks(block.blocks, Color.White.copy(alpha = .7f))
                }
            }
            // Code keeps its own line breaks, so a long line scrolls sideways instead of wrapping.
            is MarketText.Block.Code -> Text(
                block.text, color = ink, fontFamily = FontFamily.Monospace, fontSize = FolioType.FOOTNOTE.sp, lineHeight = 1.4.em, softWrap = false,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .08f))
                    .horizontalScroll(rememberScrollState()).padding(FolioSpace.MEDIUM.dp),
            )
            is MarketText.Block.Table -> PageTable(block, ink)
            MarketText.Block.Line -> Box(Modifier.fillMaxWidth().padding(vertical = FolioSpace.TINY.dp).height(1.dp).background(Color.White.copy(alpha = .15f)))
        }
    }
}

/**
 * A table: each column is as wide as its widest cell, up to [PAGE_TABLE_CELL], and the whole scrolls sideways when it
 * does not fit. The cells come row by row, which is the order TalkBack reads them in.
 */
@Composable
private fun PageTable(table: MarketText.Block.Table, ink: Color) {
    val columns = table.align.size
    Layout(
        modifier = Modifier.clip(RoundedCornerShape(FolioRadius.CONTROL.dp)).background(Color.White.copy(alpha = .06f)).horizontalScroll(rememberScrollState()),
        content = {
            table.rows.forEachIndexed { r, row ->
                row.forEachIndexed { c, cell ->
                    PageWords(
                        cell, if (r == 0) Color.White else ink, size = FolioType.COMPACT, weight = if (r == 0) FontWeight.SemiBold else null,
                        align = when (table.align[c]) { MarketText.Align.START -> TextAlign.Start; MarketText.Align.CENTER -> TextAlign.Center; MarketText.Align.END -> TextAlign.End },
                        modifier = Modifier.padding(horizontal = FolioSpace.MEDIUM.dp, vertical = FolioSpace.SMALL.dp),
                    )
                }
            }
        },
    ) { cells, constraints ->
        val widest = PAGE_TABLE_CELL.roundToPx()
        val widths = IntArray(columns) { c -> (cells.indices step columns).maxOf { cells[it + c].maxIntrinsicWidth(constraints.maxHeight) }.coerceAtMost(widest) }
        val placed = cells.mapIndexed { i, cell -> cell.measure(Constraints.fixedWidth(widths[i % columns])) }
        val heights = placed.chunked(columns).map { row -> row.maxOf { it.height } }
        layout(widths.sum().coerceAtLeast(constraints.minWidth), heights.sum()) {
            var y = 0
            placed.chunked(columns).forEachIndexed { r, row ->
                var x = 0
                row.forEachIndexed { c, cell -> cell.placeRelative(x, y); x += widths[c] }
                y += heights[r]
            }
        }
    }
}

/** The widest a table's column gets before its words wrap. */
private val PAGE_TABLE_CELL = 220.dp

@Composable
private fun PageWords(text: String, ink: Color, modifier: Modifier = Modifier, size: Int = FolioType.SUBHEAD, weight: FontWeight? = null, align: TextAlign? = null) {
    val link = FolioColors.BlueOnDark
    val words = remember(text, link) { MarketText.inline(text, link, page = true) }
    Text(words, color = ink, fontSize = size.sp, lineHeight = 1.4.em, fontWeight = weight, textAlign = align, modifier = modifier)
}
