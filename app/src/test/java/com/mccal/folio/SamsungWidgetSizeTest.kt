package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

class SamsungWidgetSizeTest {
    @Test fun `a full-width widget beside Home keeps its full layout unfolded`() {
        assertEquals(16, samsungWidgetSize(324.6f, 155.4f, landscape = true))
        assertEquals(32, samsungWidgetSize(324.6f, 360f, landscape = true))
    }

    @Test fun `portrait is left to the widget`() {
        assertEquals(0, samsungWidgetSize(339.8f, 163f, landscape = false))
    }

    @Test fun `sizes the widget already reads the same way are left to it`() {
        assertEquals(0, samsungWidgetSize(155.3f, 155.4f, landscape = true))
        assertEquals(0, samsungWidgetSize(324.6f, 72f, landscape = true))
        assertEquals(0, samsungWidgetSize(381.7f, 172.9f, landscape = true))
    }
}
