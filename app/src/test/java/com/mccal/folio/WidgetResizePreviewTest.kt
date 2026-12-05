package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Beta 8's resize check: what the resize preview shows is what Apply commits, across the boundary between Home's half-height
 * widget rows (0 and 1) and its app rows (2 on), on the last usable row, and on a phone, the Fold cover and the open Fold.
 * Windows come from the shared screen matrix, laid out as [HomeGeometryGoldenTest] lays them out.
 */
class WidgetResizePreviewTest {
    private data class Window(val name: String, val geometry: HomeGeometry)

    private val windows: List<Window> = run {
        val list = org.json.JSONObject(javaClass.getResource("/screen-matrix.json")!!.readText()).getJSONArray("devices")
        val wanted = setOf("Standard Phone (360x800)", "Medium Phone / Pixel 9", "Galaxy Z Fold8 cover", "Galaxy Z Fold8 inner",
            "Folio_Fold_API_37 inner (emulator, 27 Oct sweep)")
        (0 until list.length()).map { list.getJSONObject(it) }.filter { it.getString("name") in wanted }.flatMap { d ->
            val w = d.getDouble("width").toFloat(); val h = d.getDouble("height").toFloat()
            val scale = uiScale(w, h)
            val base = homeGeometry(w / scale, h / scale, LayoutPreset(), true, statusHeight = 160f)
            val fit = homeGeometry(w / scale, h / scale, LayoutPreset(), true, statusHeight = 160f, appRows = base.fitAppRows, fillSpace = true)
            listOf(Window(d.getString("name"), base), Window(d.getString("name") + " fit", fit))
        }
    }

    @Test fun `the matrix has windows whose widget rows and app rows differ`() {
        assertEquals(10, windows.size)
        assertTrue(windows.any { HomeCellLayout.forPage(it.geometry, emptyList()).let { c -> c.topPitch != c.rowHeight } })
    }

    // ---- Rows: the preview and Apply push apps into the same rows ----

    /** A Fold that fits four app rows on the cover and six open, with Rows on Automatic. */
    private fun foldState(layout: HomeLayout) = LauncherState(homeSlots = layout.slots, widgetPlacements = layout.widgetPlacements,
        homeRows = 0, homeFitCompact = 4, homeFitExpanded = 6)

    @Test fun `apply pushes apps into the rows the preview pushed them into`() {
        // Open Fold, six app rows: a 4 x 2 clock over five full app rows (rows 2 to 6). Growing it to 4 x 3 pushes row 2 down.
        val clock = WidgetPlacement(0, BIG_CLOCK_WIDGET, 0, 0, 0, 4, 2)
        val slots = List(7 * GRID_COLUMNS) { if (it >= 2 * GRID_COLUMNS) "app$it" else null }
        val state = foldState(HomeLayout(slots, listOf(null, null, null, null), listOf(clock)))
        for (screen in LayoutScreen.entries) {
            val preview = resizeWidgetMakingRoom(state.layout, 0, 4, 3, state.resizePreviewRows(screen))
            val committed = resizeWidgetMakingRoom(state.layout, 0, 4, 3, state.resizeCommitRows(screen))
            assertEquals("$screen: Apply must commit the layout the preview showed", preview, committed)
        }
        // On the open screen the last app row (row 7) takes the pushed apps; nothing goes to a new page.
        val open = resizeWidgetMakingRoom(state.layout, 0, 4, 3, state.resizeCommitRows(LayoutScreen.INNER))
        assertEquals(1, open.contentPageCount)
        assertEquals("app27", open.slotAt(homeCellIndex(0, 31)))
    }

    // ---- Drag: the handle stays under the finger across rows of different heights ----

    @Test fun `the resize handle follows the finger across the row 2 to 3 boundary`() {
        val failures = mutableListOf<String>()
        for (window in windows) for (row in 0..2) {
            val cells = HomeCellLayout.forPage(window.geometry, listOf(row to 1))
            val rows = visibleHomeRows(window.geometry.appRows)
            for (start in 1..(rows - row)) for (target in 1 until (rows - row)) for (fraction in listOf(0f, .35f, .65f)) {
                // The finger starts on the widget's bottom line and ends [fraction] of the way into the row below line [target].
                val finger = cells.spanHeight(row, target) + fraction * cells.pitch(row + target)
                val drag = finger - cells.spanHeight(row, start)
                val expected = if (fraction < .5f) target else target + 1
                val got = resizeRowsForDrag(cells, row, start, drag, 1, rows - row)
                if (got != expected) failures += "${window.name} row $row from $start to $target+$fraction: $got, not $expected"
            }
        }
        assertEquals("${failures.size} drags missed: ${failures.take(6)}", emptyList<String>(), failures)
    }

    // ---- Frame: the preview outline is the frame Home draws after Apply ----

    @Test fun `the preview outline is the frame the widget takes after apply`() {
        val failures = mutableListOf<String>()
        val sizes = listOf(2 to 1, 1 to 1, 2 to 2, 4 to 2, 2 to 3, 4 to 4, 3 to 5)
        for (window in windows) {
            val g = window.geometry
            val appRows = g.appRows
            val rows = visibleHomeRows(appRows)
            val free = !g.splitColumns
            for (row in 0..3) for (offset in listOf(0f to 0f, .3f to -.2f)) for ((w, h) in sizes) {
                if (row + h > rows) continue
                val widget = WidgetPlacement(0, BIG_CLOCK_WIDGET, 0, 0, row, 2, 1, offsetX = offset.first, offsetY = offset.second)
                val layout = HomeLayout(emptyList(), listOf(null, null, null, null), listOf(widget))
                // At its own size too: Apply puts a nudged widget back on its cells.
                val candidate = resizeWidgetMakingRoom(layout, 0, w, h, appRows)
                val committed = committedWidgetFrame(g, candidate, 0, appRows, free)!!
                val preview = resizePreviewFrame(g, layout, 0, w, h, appRows, free)!!
                if (!same(committed, preview)) failures += "${window.name} row $row ${w}x$h offset $offset: preview $preview, commit $committed"
            }
        }
        assertEquals("${failures.size} previews differ: ${failures.take(4)}", emptyList<String>(), failures)
    }

    @Test fun `the last usable row is the page's last shown row, and the widget reaches it exactly`() {
        for (window in windows) {
            val g = window.geometry
            val rows = visibleHomeRows(g.appRows)
            val layout = HomeLayout(emptyList(), listOf(null, null, null, null), listOf(WidgetPlacement(0, BIG_CLOCK_WIDGET, 0, 0, 1, 2, 2)))
            val bounds = resizeBounds(layout.placement(0)!!, null, rows)
            assertEquals(window.name, rows - 1, bounds.maxHeight)
            val cells = HomeCellLayout.forPage(g, listOf(1 to 2))
            // Dragged far past the bottom, the handle stops on the last row, and the reason is the page's edge.
            val wanted = resizeRowsWanted(cells, 1, 2, 10_000f)
            assertEquals(ResizeLimit.PAGE_EDGE, bounds.clampReason(wanted, wanted.coerceAtMost(bounds.maxHeight), bounds.minHeight, bounds.providerMaxHeight))
            val committed = committedWidgetFrame(g, resizeWidgetMakingRoom(layout, 0, 2, rows - 1, g.appRows), 0, g.appRows, !g.splitColumns)!!
            assertEquals(window.name, cells.spanHeight(1, rows - 1) - 18f, committed.height, .01f)
        }
    }

    // ---- Items pushed off the page: the preview shows them gone, as Apply does ----

    @Test fun `a folder a resize pushes onto the next page is not drawn on this one in the preview`() {
        // The Fold cover (4 app rows, so rows 0 to 5; 4 Dec, candidate 1d02b041): the date widget 2 x 2 in columns 2 and 3, apps down the
        // left, a folder under the widget on the last row. At 2 x 6 the widget covers the folder's cell and the page has no free cell after
        // it, so Apply moves the folder to the next page. The preview drew it inside the widget's new area until Apply.
        val folder = "folder:" + java.util.UUID(0, 1)
        val slots = MutableList<String?>(6 * GRID_COLUMNS) { null }
        for (row in 2..5) for (column in 0..1) slots[row * GRID_COLUMNS + column] = "app$row$column"
        slots[5 * GRID_COLUMNS + 2] = folder
        val state = foldState(HomeLayout(slots, listOf(null, null, null, null), listOf(WidgetPlacement(1, DATE_WIDGET, 0, 2, 0, 2, 2))))
        assertEquals(homeCellIndex(0, 5 * GRID_COLUMNS + 2), state.layout.slots.indexOf(folder))
        val preview = resizeWidgetMakingRoom(state.layout, 1, 2, 6, state.resizePreviewRows(LayoutScreen.COVER))
        assertEquals("Apply commits the layout the preview draws", preview,
            resizeWidgetMakingRoom(state.layout, 1, 2, 6, state.resizeCommitRows(LayoutScreen.COVER)))
        assertEquals(6, preview.placement(1)!!.spanY)
        val page0 = homeCellIndex(0, 0) until homeCellIndex(1, 0)
        val page1 = homeCellIndex(1, 0) until homeCellIndex(2, 0)
        val at = preview.slots.indexOf(folder)
        assertTrue("the folder goes to the next page, at $at", at in page1)
        // Home draws an app or folder only on the page the preview puts it on, not at its saved cell under the widget.
        assertFalse("not drawn on the page it leaves", drawnOnPage(at, page0))
        assertTrue("drawn on the page it goes to", drawnOnPage(at, page1))
        // The apps on the left keep their cells, as Apply leaves them.
        for (row in 2..5) for (column in 0..1) assertEquals("app$row$column", preview.slotAt(row * GRID_COLUMNS + column))
    }

    // ---- Reasons ----

    @Test fun `a refused size says why when the cause is known`() {
        val clock = WidgetPlacement(0, BIG_CLOCK_WIDGET, 0, 0, 0, 2, 2)
        val other = WidgetPlacement(1, BIG_CLOCK_WIDGET, 0, 2, 0, 2, 2)
        val layout = HomeLayout(emptyList(), listOf(null, null, null, null), listOf(clock, other))
        assertEquals(ResizeLimit.WIDGET_IN_WAY, resizeRefusal(layout, 0, 3, 2, BASE_APP_ROWS))
        assertEquals(ResizeLimit.NONE, resizeRefusal(layout, 0, 2, 3, BASE_APP_ROWS))
        assertEquals(ResizeLimit.NONE, resizeRefusal(layout, 0, 2, 2, BASE_APP_ROWS))
        // On the unfolded-only page nothing can be pushed, so apps in the way leave no room.
        val leading = HomeLayout(emptyList(), listOf(null, null, null, null), listOf(clock.copy(page = -1)),
            leadingSlots = List(HOME_CELLS) { if (it == 2 * GRID_COLUMNS) "mail" else null })
        assertEquals(ResizeLimit.NO_ROOM_FOR_APPS, resizeRefusal(leading, 0, 2, 3, BASE_APP_ROWS))
    }

    @Test fun `a provider's own limits are named apart from the page's edge`() {
        val limits = WidgetSpanConstraints(preferred = WidgetSpan(2, 2), minimum = WidgetSpan(2, 1), maximum = WidgetSpan(3, 3),
            canResizeHorizontally = true, canResizeVertically = true)
        val bounds = resizeBounds(WidgetPlacement(0, 7, 0, 0, 2, 2, 2), limits, 6)
        assertEquals(ResizeLimit.SMALLEST, bounds.clampReason(1, 2, bounds.minWidth, bounds.providerMaxWidth))
        assertEquals(ResizeLimit.LARGEST, bounds.clampReason(4, 3, bounds.minWidth, bounds.providerMaxWidth))
        // Lower on the page, the page's edge comes before the provider's maximum.
        val low = resizeBounds(WidgetPlacement(0, 7, 0, 0, 4, 2, 2), limits, 6)
        assertEquals(null, low.providerMaxHeight)
        assertEquals(ResizeLimit.PAGE_EDGE, low.clampReason(5, low.maxHeight, low.minHeight, low.providerMaxHeight))
        assertEquals(ResizeLimit.NONE, bounds.clampReason(3, 3, bounds.minWidth, bounds.providerMaxWidth))
    }

    @Test fun `a fixed-size widget says why it keeps its size`() {
        assertEquals(ResizeLimit.LARGEST, fixedSizeReason(3, 1))
        assertEquals(ResizeLimit.SMALLEST, fixedSizeReason(1, 2))
        assertEquals(ResizeLimit.NONE, fixedSizeReason(2, 2))
    }

    @Test fun `Resize on Home says up front why a fixed-size widget or one with no size information can't be resized`() {
        val appWidget = WidgetPlacement(0, 42, 0, 0, 2, 2, 2)
        fun block(constraints: WidgetSpanConstraints?) = resizeBlock(appWidget, constraints, resizeBounds(appWidget, constraints, GRID_ROWS))
        val fixed = WidgetSpanConstraints(WidgetSpan(2, 2), WidgetSpan(2, 2), WidgetSpan(2, 2), canResizeHorizontally = false, canResizeVertically = false)
        assertEquals(ResizeBlock.FIXED_SIZE, block(fixed))
        // The provider gave nothing: its own reason, not "move this widget into the six-row grid".
        assertEquals(ResizeBlock.NO_SIZE_INFO, block(null))
        assertEquals(R.string.widget_resize_no_size_info, ResizeBlock.NO_SIZE_INFO.reason)
        assertEquals(null, block(fixed.copy(maximum = WidgetSpan(2, 4), canResizeVertically = true)))
        // Folio's own widgets have no provider to ask and resize within the defaults.
        val clock = WidgetPlacement(0, BIG_CLOCK_WIDGET, 0, 0, 2, 2, 2)
        assertEquals(null, resizeBlock(clock, null, resizeBounds(clock, null, GRID_ROWS)))
    }

    @Test fun `the reason label beside a narrow widget in the left column stays inside Home's layer`() {
        val px = 2.75f
        val margin = FolioSpace.SMALL * px
        val layer = 411f * px
        val label = 200f * px
        // A one-column widget at the left edge: its outline ends 90 dp in, and the label hangs left from 40 dp inside that.
        val anchor = (90f - 40f) * px
        val shift = resizeLabelShift(anchor, label, layer, margin)
        assertEquals("starts at the margin", margin, anchor - label + shift, .01f)
        assertTrue("and keeps off the right edge", anchor + shift <= layer - margin)
        assertEquals("a label with room to its left stays put", 0f, resizeLabelShift(380f * px, label, layer, margin), 0f)
        assertEquals("before the layer is measured, only the left edge counts", margin - (anchor - label), resizeLabelShift(anchor, label, 0f, margin), .01f)
    }

    @Test fun `columns follow the finger to the nearest line`() {
        assertEquals(3, resizeColumnsWanted(80f, 0, 2, 50f))
        assertEquals(2, resizeColumnsWanted(80f, 0, 2, 30f))
        assertEquals(1, resizeColumnsWanted(80f, 0, 2, -60f))
        // One past the page's edge, so the clamp can say why.
        assertEquals(3, resizeColumnsWanted(80f, 2, 1, 500f))
    }

    // ---- Undo note ----

    @Test fun `the undo pill names the edit only while it is the latest one`() {
        val note = UndoNote(7, R.string.widget_resized)
        assertEquals(R.string.widget_resized, undoNoteLabel(note, 7))
        assertEquals(null, undoNoteLabel(note, 8))
        assertEquals(null, undoNoteLabel(null, 7))
    }

    // ---- Shared provider sizing ----

    @Test fun `the pin flow sizes with Home's measured grid, and the usual pitch on a cold start`() {
        val g = windows.first { it.name.startsWith("Galaxy Z Fold8 inner") }.geometry
        MeasuredHomeGrid.grid = null
        assertEquals(90f, MeasuredHomeGrid.orFallback(6).cellWidthDp, 0f)
        MeasuredHomeGrid.grid = homeWidgetGrid(g, 6)
        assertEquals(g.cellWidth, MeasuredHomeGrid.orFallback(8).cellWidthDp, 0f)
        assertEquals(8, MeasuredHomeGrid.orFallback(8).rows)
        MeasuredHomeGrid.grid = null
    }

    private fun same(a: WidgetFrame, b: WidgetFrame) = listOf(a.x - b.x, a.y - b.y, a.width - b.width, a.height - b.height).all { kotlin.math.abs(it) < .01f }
}
