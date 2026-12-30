package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.unit.dp
import org.junit.Test

/** Folio has to lay out on any Android window, not just the Galaxy Z Fold it's developed on. */
class ScreenMatrixTest {
    private data class Screen(val name: String, val width: Float, val height: Float)

    /**
     * Real screen sizes in dp, not guesses, shared with the Mockup Lab: app/src/test/resources/screen-matrix.json.
     * Most come from the device definitions Android Studio ships in the SDK (pixels × 160 / density); the Galaxy Z
     * Fold8 screens were measured with adb (2448×1848 and 1248×1972 px at 420 dpi). Split-screen entries are half of a
     * listed screen.
     */
    private val devices = org.json.JSONObject(javaClass.getResource("/screen-matrix.json")!!.readText()).getJSONArray("devices").let { list ->
        (0 until list.length()).map { i -> list.getJSONObject(i).let { Screen(it.getString("name"), it.getDouble("width").toFloat(), it.getDouble("height").toFloat()) } }
    }

    @Test fun `the shared device list is complete`() {
        assertEquals(28, devices.size)
        assertTrue(devices.any { it.name == "Galaxy Z Fold8 inner" && it.width == 932f && it.height == 704f })
        // Estimated from Samsung's specs at 420 dpi; the file says so beside each one.
        assertTrue(devices.any { it.name == "Galaxy Z TriFold main (estimated)" && it.width == 823f && it.height == 603f })
    }

    /** Each device in both orientations, plus split-screen halves of the bigger ones. */
    private val screens = devices.flatMap { d ->
        listOf(d, Screen("${d.name} rotated", d.height, d.width)) +
            (if (maxOf(d.width, d.height) >= 800f) listOf(Screen("${d.name} split half", maxOf(d.width, d.height) / 2f, minOf(d.width, d.height))) else emptyList())
    }

    /**
     * ADP-5: every real short window (Tier B: a phone on its side, split-screen halves) and a flip's cover in both rotations shows
     * Home's four app rows whole above the page controls (the strip over a gesture bar), no row behind them and nothing to scroll.
     */
    @Test fun `short real windows fit home's app rows above the controls`() {
        val short = screens.filter { it.height < TIER_A_MIN_HEIGHT && !isMicroWindow(it.width, it.height) } +
            listOf(Screen("Flip cover", 360f, 374f), Screen("Flip cover rotated", 374f, 360f))
        assertTrue(short.size > 2)
        for (s in short) {
            val g = homeGeometry(s.width, s.height, defaultPreset(LayoutScreen.COVER), true, statusHeight = 160f, labelHeight = 22f, controlsSpace = 78f)
            val end = g.contentTop - g.rowGap + if (g.splitColumns) maxOf(g.widgetHeight + 18f + 2f * g.rowHeight, 3f * g.rowHeight)
                else (if (g.widgetPage) 0f else g.widgetHeight + 18f) + BASE_APP_ROWS * g.rowHeight
            assertTrue("${s.name} ${s.width}x${s.height}: rows end at $end, controls at ${s.height - 78f}", end <= s.height - 78f + .5f)
            assertTrue("${s.name}: row ${g.rowHeight}", g.rowHeight >= MIN_ROW_HEIGHT)
        }
    }

    @Test fun `phones and foldables draw at the system density`() {
        for (s in devices.filter { maxOf(it.width, it.height) < 1000f }) {
            assertEquals(s.name, 1f, uiScale(s.width, s.height))
        }
    }

    @Test fun `big screens scale up but never past the cap`() {
        val tablet = uiScale(1280f, 800f)
        assertTrue(tablet > 1.05f)
        assertEquals(tablet, uiScale(800f, 1280f))
        assertEquals(1.45f, uiScale(1920f, 1080f))
        for (s in screens) {
            val scale = uiScale(s.width, s.height)
            assertTrue(s.name, scale in 1f..1.45f)
            // Scaling never turns a regular window compact: the layout family matches the real window.
            assertEquals(s.name, fitsRegularHomeLayout(s.width, s.height), fitsRegularHomeLayout(s.width / scale, s.height / scale))
        }
    }

    /**
     * #117: tapping the search field in Settings opened the keyboard, the keyboard took 300 dp off the window, the
     * window stopped counting as a regular one, and the sidebar the field lived in was torn down mid-tap, which took
     * the focus and put the keyboard away again.
     */
    @Test fun `the keyboard never changes which Settings layout a window gets`() {
        // Galaxy Z Fold8 inner with a keyboard up: 300 dp of its 704 covered, 404 left to draw in.
        assertTrue(settingsSplits(932f, 404f, keyboardDp = 300f))
        assertEquals(2, settingsColumns(932f, 404f, keyboardDp = 300f))
        // Without measuring the keyboard out, the same window reads as a phone's.
        assertFalse(settingsSplits(932f, 404f))
        assertEquals(1, settingsColumns(932f, 404f))
        // A phone window doesn't gain a sidebar because a keyboard opened, either.
        assertFalse(settingsSplits(411f, 500f, keyboardDp = 391f))
        assertEquals(1, settingsColumns(411f, 500f, keyboardDp = 391f))
        // Every screen in the matrix, with a keyboard of any usual size over it.
        for (s in screens) for (keyboard in listOf(0f, 120f, 240f, 360f)) {
            val left = (s.height - keyboard).coerceAtLeast(0f)
            val tag = "${s.name} under ${keyboard.toInt()} dp of keyboard"
            assertEquals(tag, settingsSplits(s.width, s.height), settingsSplits(s.width, left, keyboardDp = keyboard))
            assertEquals(tag, settingsColumns(s.width, s.height), settingsColumns(s.width, left, keyboardDp = keyboard))
        }
    }

    /**
     * The wallpaper picker's grid, on every window Folio supports.
     *
     * A picker of wallpapers is only useful if a tile is big enough to judge a picture by, and the grid decides how
     * many fit from the width it is given rather than from the device (ADP-1). This checks the outcome of that
     * decision rather than the rule: on the narrowest window Folio runs in and on the widest, a tile stays inside a
     * band where it is neither a thumbnail nor a poster.
     */
    @Test fun `a wallpaper tile is a usable size on every window`() {
        val gap = FolioSpace.MEDIUM
        val sidePadding = FolioSpace.TINY * 2
        for (screen in screens) {
            // Settings is a sheet inside the window, and on a wide window it shares that width with a sidebar. The
            // narrow case is the whole window; the wide case is what is left beside the panes.
            for (content in listOf(screen.width, screen.width / settingsColumns(screen.width, screen.height))) {
                val available = content - sidePadding
                if (available < 200f) continue // Smaller than any pane Settings will draw into.
                val columns = gridColumns(available.dp)
                assertTrue("$columns columns on ${screen.name}", columns >= 2)
                val tile = (available - gap * (columns - 1)) / columns
                assertTrue("a tile is ${tile}dp wide on ${screen.name}, too narrow to judge a picture", tile >= 110f)
                assertTrue("a tile is ${tile}dp wide on ${screen.name}, wider than a phone", tile <= 300f)
            }
        }
    }

    /**
     * The same mistake in the Market, which hangs off the same IME-padded page: the tabs left the sidebar for the
     * rail, and the list lost the pane beside it, for as long as a keyboard was up over a source's address or the
     * Settings tab's search field.
     */
    @Test fun `the keyboard never changes which Market layout a window gets`() {
        // Galaxy Z Fold8 inner with a keyboard up: 300 dp of its 704 covered, 404 left to draw in.
        assertTrue(marketSplits(932f, 404f, keyboardDp = 300f))
        assertEquals(TabPlacement.SIDEBAR, marketTabs(932f, 404f, keyboardDp = 300f))
        // Without measuring the keyboard out, the same window reads as a short landscape one and gets the rail.
        assertFalse(marketSplits(932f, 404f))
        assertEquals(TabPlacement.RAIL, marketTabs(932f, 404f))
        // The cover screen in portrait keeps its tab bar: measured on what's left it would read as landscape.
        assertEquals(TabPlacement.BOTTOM, marketTabs(475f, 451f, keyboardDp = 300f))
        assertEquals(TabPlacement.RAIL, marketTabs(475f, 451f))
        // A phone window doesn't gain a sidebar because a keyboard opened, either.
        assertFalse(marketSplits(411f, 500f, keyboardDp = 391f))
        assertEquals(TabPlacement.BOTTOM, marketTabs(411f, 500f, keyboardDp = 391f))
        // Every screen in the matrix, with a keyboard of any usual size over it.
        for (s in screens) for (keyboard in listOf(0f, 120f, 240f, 360f)) {
            val left = (s.height - keyboard).coerceAtLeast(0f)
            val tag = "${s.name} under ${keyboard.toInt()} dp of keyboard"
            assertEquals(tag, marketSplits(s.width, s.height), marketSplits(s.width, left, keyboardDp = keyboard))
            assertEquals(tag, marketTabs(s.width, s.height), marketTabs(s.width, left, keyboardDp = keyboard))
        }
    }

    /**
     * The keyboard added back has to be what the IME padding actually took, not the whole IME inset. FolioSheet's
     * full-screen page pads its column by navigationBarsPadding() and then by WindowInsets.ime, and windowInsetsPadding
     * subtracts what an earlier one consumed, so the IME padding removes only the part past the navigation bar. Adding
     * the raw inset back counts the navigation bar twice and makes the window look taller than it is, which turns a
     * window just under 560 dp regular while a field has focus. That is #117 again, pointing the other way.
     */
    @Test fun `the keyboard is added back only by what the IME padding took`() {
        val window = 600f      // a short window: a phone in split screen, or a small freeform one
        val safeTop = 28f
        val navBar = 24f
        val ime = 300f
        // What FolioSheet leaves the sheet to draw in, with the keyboard away and with it up.
        val withoutKeyboard = window - safeTop - navBar
        val withKeyboard = window - safeTop - maxOf(navBar, ime)
        // keyboardDpOverSheet() reads exactly this: WindowInsets.ime minus the navigation bars already consumed.
        val took = (ime - navBar).coerceAtLeast(0f)

        assertEquals(withoutKeyboard, sizeClassHeightDp(withKeyboard, took))
        assertEquals(settingsSplits(700f, withoutKeyboard), settingsSplits(700f, withKeyboard, keyboardDp = took))
        assertEquals(marketTabs(700f, withoutKeyboard), marketTabs(700f, withKeyboard, keyboardDp = took))

        // The raw inset over-counts by the navigation bar, and 548 dp is close enough to 560 that it flips the class.
        assertFalse(fitsRegularHomeLayout(700f, withoutKeyboard))
        assertTrue(fitsRegularHomeLayout(700f, sizeClassHeightDp(withKeyboard, ime)))
        assertEquals(withoutKeyboard + navBar, sizeClassHeightDp(withKeyboard, ime))
    }

    @Test fun `Home fits every window without cropping or overlapping`() {
        for (s in screens) for (labels in listOf(true, false)) {
            val scale = uiScale(s.width, s.height)
            val w = s.width / scale; val h = s.height / scale
            val status = if (fitsRegularHomeLayout(w, h)) 180f else 0f
            val g = homeGeometry(w, h, LayoutPreset(), labels, statusHeight = status)
            val tag = "${s.name} (${w.toInt()}×${h.toInt()})"
            assertTrue("$tag rows ${g.rowHeight}", g.rowHeight >= 48f)
            assertTrue("$tag dock rows", g.dockRowHeight >= 48f)
            assertTrue("$tag icon ${g.iconSize}", g.iconSize >= 32f)
            assertTrue("$tag home width", g.homeWidth <= w)
            if (!g.horizontalDock) assertTrue("$tag grid ${g.gridWidth} + dock beside it", g.gridWidth + LayoutPreset().sanitized().dockWidth <= g.homeWidth)
            else assertTrue("$tag grid", g.gridWidth <= w)
            assertTrue("$tag dock under the top", g.dockTop >= 8f)
            if (h >= 400f) assertTrue("$tag dock ${g.dockTop}+${g.dockHeight} inside $h", g.dockTop + g.dockHeight <= h)
            // Two Home panels only when there's room for both; tall roomy windows get the bottom dock bar.
            assertFalse("$tag expanded and bar", g.expanded && g.horizontalDock)
            if (g.expanded) assertTrue(tag, w >= 650f && w > h)
        }
    }

    @Test fun `the keyboard covers the Market's tab bar instead of carrying it up`() {
        assertEquals("no keyboard: the whole bar", 168, tabBarSlotPx(168, 0))
        assertEquals("a keyboard on its way up has covered part of it", 68, tabBarSlotPx(168, 100))
        assertEquals("a full keyboard covers all of it", 0, tabBarSlotPx(168, 900))
        assertEquals("exactly covered", 0, tabBarSlotPx(168, 168))
        assertEquals("a negative inset is no keyboard", 168, tabBarSlotPx(168, -5))
        assertEquals("before the bar is measured", 0, tabBarSlotPx(0, 300))
    }
}
