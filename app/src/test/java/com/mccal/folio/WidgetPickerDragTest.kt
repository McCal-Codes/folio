package com.mccal.folio

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Folio's own widgets are held and dragged onto Home the same way another app's are: one gesture, one session, one drop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
class WidgetPickerDragTest {
    @get:Rule val compose = createComposeRule()

    private val personal = AppProfile(0, "Personal", isPersonal = true, isWork = false, quiet = false, unlocked = true, available = true)
    private val alarmInfo = AppWidgetProviderInfo().apply {
        provider = ComponentName("com.clock", "com.clock.Alarm")
        AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, android.content.pm.ActivityInfo().apply {
            packageName = "com.clock"; name = "com.clock.Alarm"
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.clock" }
        })
    }
    private val alarm = WidgetCatalogEntry(alarmInfo, "Alarm", "Clock", "", 0, "Personal")
    private val draft = WidgetPlacement(slot = 50, id = 0, page = 0, column = 1, row = 2, spanX = 2, spanY = 2)

    // The session a drag starts

    @Test fun `a built-in starts a drag at its default size`() {
        val session = widgetDragSession(WidgetDragSource.Builtin(CLOCK_WIDGET), 50, Offset(10f, 20f), toStackOrToday = false) { null }!!
        assertNull(session.provider)
        assertEquals(CLOCK_WIDGET, session.builtinId)
        assertEquals(builtinDefaultSpan(CLOCK_WIDGET), session.span)
        assertTrue(session.dragging)
        assertEquals(Offset(10f, 20f), session.pointer)
        assertEquals(WidgetSpan(GRID_COLUMNS, 2), widgetDragSession(WidgetDragSource.Builtin(BIG_CLOCK_WIDGET), 50, Offset.Zero, false) { null }!!.span)
    }

    @Test fun `a provider still starts a drag at its footprint, and none when it does not fit`() {
        val session = widgetDragSession(WidgetDragSource.Provider(alarmInfo), 50, Offset.Zero, false) { WidgetSpan(3, 2) }!!
        assertEquals(alarmInfo, session.provider)
        assertNull(session.builtinId)
        assertEquals(WidgetSpan(3, 2), session.span)
        assertNull(widgetDragSession(WidgetDragSource.Provider(alarmInfo), 50, Offset.Zero, false) { null })
    }

    @Test fun `a stack or the Today View takes no drag, of either kind, as before`() {
        assertNull(widgetDragSession(WidgetDragSource.Builtin(CLOCK_WIDGET), 50, Offset.Zero, toStackOrToday = true) { null })
        assertNull(widgetDragSession(WidgetDragSource.Provider(alarmInfo), 50, Offset.Zero, toStackOrToday = true) { WidgetSpan(2, 2) })
    }

    // What letting go does

    @Test fun `a built-in dropped where it fits is added at the dropped cell`() {
        val session = widgetDragSession(WidgetDragSource.Builtin(DATE_WIDGET), 50, Offset.Zero, false) { null }
        assertEquals(WidgetDropOutcome.AddBuiltin(draft.copy(id = DATE_WIDGET)), widgetDropOutcome(session, draft))
    }

    @Test fun `a drop with no room adds nothing`() {
        val session = widgetDragSession(WidgetDragSource.Builtin(DATE_WIDGET), 50, Offset.Zero, false) { null }
        assertEquals(WidgetDropOutcome.Refused, widgetDropOutcome(session, null))
        assertEquals(WidgetDropOutcome.Refused, widgetDropOutcome(null, draft))
    }

    @Test fun `a provider dropped where it fits is still added as before`() {
        val session = widgetDragSession(WidgetDragSource.Provider(alarmInfo), 50, Offset.Zero, false) { WidgetSpan(2, 2) }
        assertEquals(WidgetDropOutcome.AddProvider(alarmInfo, draft), widgetDropOutcome(session, draft))
    }

    // Keeping a dragged widget inside the grid

    private fun cell(page: Int, row: Int, column: Int) = homeCellIndex(page, row * GRID_COLUMNS + column)

    @Test fun `a 2 by 2 held over the last column lands on the last two`() {
        assertEquals(cell(1, 2, GRID_COLUMNS - 2), clampWidgetCell(cell(1, 2, GRID_COLUMNS - 1), WidgetSpan(2, 2), rows = 6))
        assertEquals(cell(1, 2, 1), clampWidgetCell(cell(1, 2, 1), WidgetSpan(2, 2), rows = 6)) // already inside: unchanged
    }

    @Test fun `a 4 by 1 lands on column 0 wherever it is held`() {
        (0 until GRID_COLUMNS).forEach { column ->
            assertEquals(cell(0, 3, 0), clampWidgetCell(cell(0, 3, column), WidgetSpan(GRID_COLUMNS, 1), rows = 6))
        }
    }

    @Test fun `the bottom row moves up so the widget fits`() {
        assertEquals(cell(2, 4, 0), clampWidgetCell(cell(2, 5, 0), WidgetSpan(2, 2), rows = 6))
        assertEquals(cell(2, 3, 2), clampWidgetCell(cell(2, 5, 3), WidgetSpan(2, 3), rows = 6))
    }

    @Test fun `a widget bigger than the page is still refused`() {
        assertNull(clampWidgetCell(cell(0, 0, 0), WidgetSpan(GRID_COLUMNS + 1, 1), rows = 6))
        assertNull(clampWidgetCell(cell(0, 0, 0), WidgetSpan(2, 7), rows = 6))
    }

    @Test fun `the size reads width by height in either direction`() {
        val label = widgetSizeLabel(WidgetSpan(3, 1))
        val isolate = 0x2066.toChar()
        val pop = 0x2069.toChar()
        assertEquals("3 × 1", label.trim { it == isolate || it == pop })
        assertEquals(isolate, label.first())
        assertEquals(pop, label.last())
    }

    // The gesture on the cards

    private val starts = mutableListOf<WidgetDragSource>()

    private fun show() = compose.setContent {
        VisualWidgetPicker(listOf(alarm), listOf(personal), personal, {}, {}, hiddenForDrag = false, footprint = { WidgetSpan(2, 2) },
            onBack = {}, onTap = {}, onBuiltin = {}, onDragStart = { source, _ -> starts += source }, onDrag = {}, onDrop = {}, onCancelDrag = {})
    }

    @Test fun `holding a built-in card starts a drag of that widget`() {
        show()
        compose.onNodeWithTag("widget-builtin-$CLOCK_WIDGET", useUnmergedTree = true).performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(Offset(0f, 60f)); moveBy(Offset(0f, 60f)); up()
        }
        assertEquals(listOf<WidgetDragSource>(WidgetDragSource.Builtin(CLOCK_WIDGET)), starts)
    }

    @Test fun `a tap on a built-in card opens its detail, with no drag`() {
        show()
        compose.onNodeWithTag("widget-builtin-$CLOCK_WIDGET", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("widget-detail", useUnmergedTree = true).assertExists()
        assertTrue(starts.isEmpty())
    }

    @Test fun `holding a provider card still starts a drag of that widget`() {
        show()
        compose.onNodeWithTag("widget-catalog-list", useUnmergedTree = true)
            .performScrollToNode(hasTestTag("widget-provider-com.clock/com.clock.Alarm"))
        compose.onNodeWithTag("widget-provider-com.clock/com.clock.Alarm", useUnmergedTree = true).performTouchInput {
            down(center); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveBy(Offset(0f, 60f)); moveBy(Offset(0f, 60f)); up()
        }
        assertEquals(listOf<WidgetDragSource>(WidgetDragSource.Provider(alarmInfo)), starts)
    }
}
