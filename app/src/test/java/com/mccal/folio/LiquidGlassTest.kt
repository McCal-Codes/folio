package com.mccal.folio

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Liquid Glass: when it draws, what it starts as, how it is saved, and the checks behind its sheet. Its clear fill and its edge
 * replace an element's usual glass, so the cases where it must stand down matter more than the one where it shows: each of
 * them otherwise leaves text on the bare wallpaper.
 */
class LiquidGlassTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private fun source(name: String) = File(root, "app/src/main/java/com/mccal/folio/$name").readText()

    private val white = 0xFFFFFFFF.toInt()
    private val pale = 0xFFE4EAF0.toInt()
    private val dusk = 0xFF4A3A6A.toInt()

    @Test fun `it is off until someone turns it on`() {
        assertFalse("an update must not change how Home looks by itself", LauncherState().liquidGlass.on)
        assertFalse(LiquidGlass.fromJson(null).on)
        assertFalse("a save from before Liquid Glass has no entry for it", LiquidGlass.fromJson(JSONObject()).on)
    }

    @Test fun `turned on with nothing else set, it is the look it started with`() {
        val glass = LiquidGlass(on = true)
        assertEquals(LiquidLook.CLEAR, glass.look)
        assertEquals(.5f, glass.intensity, 0f); assertEquals(.85f, glass.shine, 0f); assertEquals(.35f, glass.edgeColor, 0f); assertEquals(.30f, glass.darken, 0f)
        assertEquals(.15f, glass.bevel, 1e-6f); assertEquals(1f, glass.bend, 1e-6f)
        assertTrue("used everywhere", LiquidSurface.entries.all(glass::uses))
        assertEquals("the faint white under the edge", androidx.compose.ui.graphics.Color.White.copy(alpha = .04f), liquidFill(glass, .04f, dusk, inkDark = false))
    }

    @Test fun `it shows with the switch on, Android 13 and Folio's own background`() {
        assertTrue(liquidGlassShows(sdk = 33, switchOn = true, solidGlass = false, hasPicture = true))
        assertTrue(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = false, hasPicture = true))
    }

    @Test fun `the switch off leaves every element as it was`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = false, solidGlass = false, hasPicture = true))
    }

    @Test fun `Android 12 has no shader for it`() {
        assertFalse(liquidGlassShows(sdk = 31, switchOn = true, solidGlass = false, hasPicture = true))
        assertFalse(liquidGlassShows(sdk = 32, switchOn = true, solidGlass = false, hasPicture = true))
    }

    @Test fun `Reduce Transparency keeps solid surfaces`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = true, hasPicture = true))
    }

    @Test fun `the system wallpaper gives it nothing to bend, so the usual glass stays`() {
        assertFalse(liquidGlassShows(sdk = 36, switchOn = true, solidGlass = false, hasPicture = false))
    }

    /** The fill and the edge must use one test: a clear fill with no edge is the failure this guards. */
    @Test fun `the fill and the edge ask the same question`() {
        val rim = source("LiquidGlassRim.kt")
        val fill = rim.substringAfter("internal fun liquidGlassFill(").substringBefore("/**")
        val edge = rim.substringAfter("internal fun Modifier.liquidGlassRim(").substringBefore("produceState")
        assertTrue("liquidGlassFill decides by liquidGlassOn(surface)", "liquidGlassOn(surface)" in fill)
        assertTrue("liquidGlassRim decides by liquidGlassOn(surface)", "liquidGlassOn(surface)" in edge)
        val on = rim.substringAfter("private fun liquidGlassOn(").substringBefore("\n}")
        assertTrue("it asks the surface's own Use On switch", "glass.uses(surface)" in on)
        assertTrue("Reduce Transparency and the background are asked", "LocalSolidGlass.current" in on && "launcherBackgroundEnabled(context)" in on)
    }

    @Test fun `with Android's wallpaper behind Home it reads as off, and the settings are kept`() {
        val glass = LiquidGlass(on = true, look = LiquidLook.COLOR, strength = .7f)
        assertFalse(glass.behind(systemWallpaper = true).on)
        assertEquals("nothing else changes", glass.copy(on = false), glass.behind(systemWallpaper = true))
        assertEquals(glass, glass.behind(systemWallpaper = false))
        assertEquals(LiquidGlass(), LiquidGlass().behind(systemWallpaper = true))
        // Home's elements and the Settings card both go by the wallpaper on screen, not by a picture that is merely saved.
        assertTrue(".behind(state.systemWallpaper && this@MainActivity.showsWallpaper)" in source("MainActivity.kt"))
        val card = source("CustomizationSheet.kt").substringAfter("private fun LiquidGlassCard(").substringBefore("\n}")
        assertTrue("val hasPicture = !systemWallpaper &&" in card)
    }

    @Test fun `the edge is placed within the window, so split screen bends the right part of the picture`() {
        val rim = source("LiquidGlassRim.kt").substringAfter("internal fun Modifier.liquidGlassRim(")
        assertTrue("view.getLocationInWindow(location)" in rim)
        assertFalse("getLocationOnScreen" in rim)
    }

    @Test fun `the edge is there on an element's first frame, and Home's dim is not drawn into its picture`() {
        val rim = source("LiquidGlassRim.kt")
        assertTrue("a new element starts with the last picture drawn", "produceState<Bitmap?>(frame?.picture ?: LiquidGlassWallpaper.latest," in rim)
        val key = rim.substringAfter("fun folioBackground(").substringBefore("if (key == renderedKey)")
        assertTrue("the picture is not drawn again for each step of the dim's fade", "dim" !in key && "scrim" !in key)
        assertTrue("the shader lays the scrim and the dim over what it reads", "uniform float2 scrim;" in rim && "uniform float dim;" in rim)
        assertTrue("over the same band as HomeScrim", "screen.y * \${HomeScrim.BAND}" in rim)
        assertTrue("a preview has neither over its picture", "if (frame == null) LiquidGlassTuning.dim else 0f" in rim)
        assertTrue("with no Folio background the last picture is let go", "if (!launcherBackgroundEnabled(context)) { latest = null; return null }" in rim)
        assertTrue("and no edge is kept from it", "?: value.takeIf { LiquidGlassWallpaper.latest != null }" in rim)
    }

    @Test fun `any change ends Before, and Before keeps its starting point when the app is restarted under the sheet`() {
        val sheet = source("LiquidGlassSheet.kt")
        assertTrue("LiquidGlassPeek.value = null; onChange(it)" in sheet)
        assertTrue("val original = rememberSaveable(" in sheet)
        assertTrue("with nothing to compare it is said as dimmed", "if (!changed) disabled()" in sheet)
    }

    @Test fun `a Settings preview bends its own picture, or keeps the usual glass when it has none`() {
        val sheet = source("CustomizationSheet.kt").substringAfter("@Composable internal fun MiniHomePreview(").substringBefore("\n@Composable")
        assertTrue("the preview gives the glass its own frame", "LocalLiquidGlassFrame provides glassFrame" in sheet)
        assertTrue("no frame, no Liquid Glass in the preview", "if (glassFrame == null) it.copy(on = false) else it" in sheet)
        assertTrue("Android's wallpaper has no picture to give", "background && !state.systemWallpaper" in sheet)
        val rim = source("LiquidGlassRim.kt").substringAfter("internal fun Modifier.liquidGlassRim(")
        assertTrue("in a frame the edge is placed within the frame", "within.localPositionOf(mine, Offset.Zero)" in rim)
    }

    @Test fun `a surface switched off under Use On keeps its usual glass`() {
        val glass = LiquidGlass(on = true, unused = setOf(LiquidSurface.WIDGETS))
        assertFalse(glass.uses(LiquidSurface.WIDGETS))
        assertTrue(glass.uses(LiquidSurface.DOCK) && glass.uses(LiquidSurface.LIBRARY) && glass.uses(LiquidSurface.BUTTONS))
    }

    @Test fun `every setting survives a save`() {
        val glass = LiquidGlass(on = true, look = LiquidLook.COLOR, intensity = .8f, tint = 0xFFE09952L, strength = .6f, shine = .2f, edgeColor = .9f, darken = .45f,
            unused = setOf(LiquidSurface.LIBRARY, LiquidSurface.BUTTONS), side = PanelSide.LEFT, saved = listOf(0xFFFF6B63L, 0xFFFFD84DL), recent = listOf(0xFF4DB8FFL))
        assertEquals(glass, LiquidGlass.fromJson(JSONObject(glass.toJson().toString())))
        assertEquals(LiquidGlass(), LiquidGlass.fromJson(JSONObject(LiquidGlass().toJson().toString())))
    }

    @Test fun `it is saved with Home's settings and carried in a backup`() {
        val model = source("LauncherModel.kt")
        assertTrue(""".put("liquidGlass", s.liquidGlass.toJson())""" in model)
        assertTrue("""liquidGlass = LiquidGlass.fromJson(j.optJSONObject("liquidGlass"))""" in model)
        assertTrue("liquidGlass" in SETUP_STATE_KEYS)
    }

    @Test fun `a damaged save loads as far as it can and never throws`() {
        val odd = JSONObject().put("on", true).put("look", "MIRROR").put("intensity", 7).put("strength", -3).put("darken", 5).put("tint", 0x12E09952L)
            .put("unused", JSONArray(listOf("WIDGETS", "ROOF"))).put("side", "UP").put("saved", JSONArray(listOf(0xFF112233L, 0xFF112233L, -4, 1, 2, 3))).put("recent", "none")
        val glass = LiquidGlass.fromJson(odd)
        assertTrue(glass.on)
        assertEquals("an unknown look is Clear", LiquidLook.CLEAR, glass.look)
        assertEquals(1f, glass.intensity, 0f); assertEquals(0f, glass.strength, 0f); assertEquals(LiquidGlass.MAX_DARKEN, glass.darken, 0f)
        assertEquals("a tint is always opaque", 0xFFE09952L, glass.tint)
        assertEquals(setOf(LiquidSurface.WIDGETS), glass.unused)
        assertEquals(PanelSide.RIGHT, glass.side)
        assertEquals("no repeats, no negatives, no more than fit", LiquidGlass.MAX_SAVED, glass.saved.size)
        assertEquals(0xFF112233L, glass.saved.first())
        assertTrue(glass.recent.isEmpty())
    }

    @Test fun `Tinted and Color carry more of their color as Strength rises, and Clear ignores it`() {
        fun alpha(look: LiquidLook, strength: Float) = liquidFill(LiquidGlass(look = look, strength = strength), .04f, dusk, inkDark = false).alpha
        assertTrue(alpha(LiquidLook.TINTED, .9f) > alpha(LiquidLook.TINTED, .1f))
        assertTrue(alpha(LiquidLook.COLOR, .9f) > alpha(LiquidLook.COLOR, .1f))
        assertEquals(alpha(LiquidLook.CLEAR, .1f), alpha(LiquidLook.CLEAR, .9f), 0f)
        assertTrue("no look is ever fully opaque: it is still glass", alpha(LiquidLook.TINTED, 1f) < 1f && alpha(LiquidLook.COLOR, 1f) < 1f)
    }

    @Test fun `Tinted leans away from the text so the text reads on it`() {
        val underWhiteText = liquidTintedColor(dusk, inkDark = false)
        val underDarkText = liquidTintedColor(dusk, inkDark = true)
        assertTrue(contrastRatio(underWhiteText, white) > contrastRatio(dusk, white))
        assertTrue(contrastRatio(underDarkText, 0xFF1C1C1E.toInt()) > contrastRatio(dusk, 0xFF1C1C1E.toInt()))
        assertNotEquals("no background color yet is not a crash", 0, liquidTintedColor(null, inkDark = false))
    }

    @Test fun `the glass darkens only in Dark Appearance, and a tile on the panel a little more`() {
        val glass = LiquidGlass(darken = .30f)
        assertEquals(0f, liquidDarken(glass, dark = false), 0f)
        assertEquals(0f, liquidDarken(glass, dark = false, onGlass = true), 0f)
        assertEquals(.30f, liquidDarken(glass, dark = true), 1e-6f)
        assertEquals(.40f, liquidDarken(glass, dark = true, onGlass = true), 1e-6f)
        assertTrue(liquidDarken(LiquidGlass(darken = LiquidGlass.MAX_DARKEN), dark = true, onGlass = true) <= .75f)
    }

    @Test fun `white text on clear glass over a pale background is called hard to read`() {
        val clear = LiquidGlass(on = true)
        assertTrue(liquidContrast(clear, pale, dark = false, dim = 0f, inkDark = false, background = pale) < LIQUID_READABLE)
        assertTrue("the same glass over a dark background reads", liquidContrast(clear, dusk, dark = true, dim = .3f, inkDark = false, background = dusk) >= LIQUID_READABLE)
    }

    @Test fun `Fix makes it readable, changes as little as it can, and never touches the hue`() {
        fun reads(g: LiquidGlass, inkDark: Boolean = false) = liquidContrast(g, pale, dark = false, dim = 0f, inkDark = inkDark, background = pale) >= LIQUID_READABLE
        val clear = LiquidGlass(on = true)
        // A mid-gray background: Clear cannot read under white text, and Tinted can.
        val mid = 0xFF9AA0A8.toInt()
        assertTrue(liquidContrast(clear, mid, dark = false, dim = 0f, inkDark = false, background = mid) < LIQUID_READABLE)
        val fixedMid = liquidMadeReadable(clear, mid, dark = false, dim = 0f, inkDark = false, background = mid)
        assertTrue(liquidContrast(fixedMid, mid, dark = false, dim = 0f, inkDark = false, background = mid) >= LIQUID_READABLE)
        assertEquals("Clear cannot be made readable as Clear, so it becomes Tinted", LiquidLook.TINTED, fixedMid.look)
        assertEquals(clear.intensity, fixedMid.intensity, 0f)
        // A pale background under white text: even a full Tinted is too light, so it carries on from that color as a Color.
        val fixedClear = liquidMadeReadable(clear, pale, dark = false, dim = 0f, inkDark = false, background = pale)
        assertTrue(reads(fixedClear))
        assertEquals(LiquidLook.COLOR, fixedClear.look)
        assertEquals("its hue is the background's own", rgbToHsl(liquidTintedColor(pale, inkDark = false))[0], rgbToHsl(fixedClear.tint.toInt())[0], 6f)
        // Dark text on a dark glass is the same problem the other way round, and is fixed by going lighter.
        val darkGlass = LiquidGlass(on = true, look = LiquidLook.COLOR, tint = 0xFF203040L, strength = .9f)
        val fixedDark = liquidMadeReadable(darkGlass, pale, dark = false, dim = 0f, inkDark = true, background = pale)
        assertTrue(reads(fixedDark, inkDark = true))
        assertTrue(rgbToHsl(fixedDark.tint.toInt())[2] >= rgbToHsl(darkGlass.tint.toInt())[2])

        val yellow = LiquidGlass(on = true, look = LiquidLook.COLOR, tint = 0xFFFFE066L, strength = .2f)
        val fixedYellow = liquidMadeReadable(yellow, pale, dark = false, dim = 0f, inkDark = false, background = pale)
        assertTrue(reads(fixedYellow))
        assertEquals(LiquidLook.COLOR, fixedYellow.look)
        val before = rgbToHsl(yellow.tint.toInt()); val after = rgbToHsl(fixedYellow.tint.toInt())
        assertEquals("hue stays", before[0], after[0], 5f)
        assertTrue("lightness moves away from white text, not toward it", after[2] <= before[2])

        val fine = LiquidGlass(on = true, look = LiquidLook.COLOR, tint = 0xFF203040L, strength = .9f)
        assertEquals("already readable: nothing changes", fine, liquidMadeReadable(fine, pale, dark = false, dim = 0f, inkDark = false, background = pale))
    }

    @Test fun `suggestions are the background's main colors, far enough apart to tell`() {
        val red = 0xFFD03030.toInt(); val blue = 0xFF3050D0.toInt(); val nearRed = 0xFFD43434.toInt()
        val picture = IntArray(600) { i -> when { i < 300 -> red; i < 500 -> blue; else -> nearRed } }
        val found = backgroundSuggestions(picture)
        assertEquals("two colors, not three: the near-red is the red", 2, found.size)
        assertTrue(found.any { rgbDistance(it, red) < 12f } && found.any { rgbDistance(it, blue) < 12f })
        assertTrue(backgroundSuggestions(IntArray(0)).isEmpty())
        val rainbow = IntArray(360) { hslToRgb(it.toFloat(), .9f, .5f) }
        assertEquals(4, backgroundSuggestions(rainbow).size)
        assertEquals(2, backgroundSuggestions(rainbow, count = 2).size)
    }

    @Test fun `a vivid color outranks a larger patch of near-black`() {
        val picture = IntArray(1000) { i -> if (i < 600) 0xFF050505.toInt() else 0xFF20B070.toInt() }
        assertTrue(rgbDistance(backgroundSuggestions(picture).first(), 0xFF20B070.toInt()) < 12f)
    }

    @Test fun `the average of a picture`() {
        assertEquals(0xFF808080.toInt(), averageColor(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFF818181.toInt())) and 0xFFFEFEFE.toInt() or 0xFF000000.toInt())
        assertEquals("nothing to read is gray, not a crash", FolioColors.Value.Gray.toInt(), averageColor(IntArray(0)))
    }

    @Test fun `the readable check looks at the hard part of the picture, not its average`() {
        // Three quarters dark, one quarter nearly white: the average is dark, and white text over the light quarter is still unreadable.
        val picture = IntArray(400) { i -> if (i < 300) 0xFF102030.toInt() else 0xFFF0F0F0.toInt() }
        assertTrue("a light part", contrastRatio(backgroundTone(picture, .85f), 0xFFFFFFFF.toInt()) < 1.5f)
        assertTrue("a dark part", contrastRatio(backgroundTone(picture, .15f), 0xFFFFFFFF.toInt()) > 10f)
        assertTrue("the average would have called it fine", contrastRatio(averageColor(picture), 0xFFFFFFFF.toInt()) > LIQUID_READABLE)
        assertEquals(FolioColors.Value.Gray.toInt(), backgroundTone(IntArray(0), .5f))
        assertEquals(0xFF102030.toInt(), backgroundTone(picture, -3f)); assertEquals(0xFFF0F0F0.toInt(), backgroundTone(picture, 9f))
    }

    @Test fun `a color already offered is not offered twice`() {
        val offered = listOf(0xFF002443.toInt(), 0xFFE8995A.toInt())
        assertTrue(isNear(0xFF002443.toInt(), offered)); assertTrue("a shade off is the same swatch", isNear(0xFF042847.toInt(), offered))
        assertFalse(isNear(0xFF30D158.toInt(), offered)); assertFalse(isNear(0xFF002443.toInt(), emptyList()))
    }

    @Test fun `a wide window gets the panel beside Home, a narrow one the sheet along the bottom`() {
        assertFalse(liquidPanelBeside(360)); assertFalse(liquidPanelBeside(599))
        assertTrue(liquidPanelBeside(600)); assertTrue(liquidPanelBeside(932))
    }

    @Test fun `a dragged panel settles on the third of the window it is let go over`() {
        assertEquals(PanelSide.LEFT, panelSideAt(100f, 900f))
        assertEquals(PanelSide.MIDDLE, panelSideAt(450f, 900f))
        assertEquals(PanelSide.RIGHT, panelSideAt(800f, 900f))
        assertEquals(PanelSide.MIDDLE, panelSideAt(300f, 900f)); assertEquals(PanelSide.MIDDLE, panelSideAt(600f, 900f))
        assertEquals("no window measured yet", PanelSide.RIGHT, panelSideAt(10f, 0f))
    }

    @Test fun `each side puts the panel inside the window`() {
        assertEquals(0f, panelX(PanelSide.LEFT, 500f), 0f); assertEquals(250f, panelX(PanelSide.MIDDLE, 500f), 0f); assertEquals(500f, panelX(PanelSide.RIGHT, 500f), 0f)
        assertEquals("a window no wider than the panel", 0f, panelX(PanelSide.RIGHT, -40f), 0f)
    }

    @Test fun `recent and saved colors are kept short and never repeat`() {
        var glass = LiquidGlass()
        listOf(1L, 2L, 3L, 2L).forEach { glass = glass.remembering(0xFF000000L + it) }
        assertEquals(listOf(0xFF000002L, 0xFF000003L), glass.recent)
        glass = glass.saving(0xFF000002L)
        assertEquals(listOf(0xFF000002L), glass.saved)
        assertEquals("a saved color leaves the recent ones", listOf(0xFF000003L), glass.recent)
        assertEquals("a saved color is not remembered again as recent", glass, glass.remembering(0xFF000002L))
        repeat(6) { glass = glass.saving(0xFF000010L + it) }
        assertEquals(LiquidGlass.MAX_SAVED, glass.saved.size)
    }

    @Test fun `Reset puts the look back and keeps what was saved`() {
        val glass = LiquidGlass(on = true, look = LiquidLook.COLOR, intensity = .9f, strength = .1f, unused = setOf(LiquidSurface.DOCK), side = PanelSide.LEFT, saved = listOf(0xFF112233L))
        val reset = glass.reset()
        assertTrue("Reset does not turn it off", reset.on)
        assertTrue(reset.sameLookAs(LiquidGlass(on = true)))
        assertEquals(PanelSide.LEFT, reset.side); assertEquals(listOf(0xFF112233L), reset.saved)
    }

    @Test fun `moving the panel or saving a color is not a change to the look`() {
        val glass = LiquidGlass(on = true)
        assertTrue(glass.sameLookAs(glass.copy(side = PanelSide.LEFT, saved = listOf(0xFF112233L), recent = listOf(0xFF445566L))))
        assertFalse(glass.sameLookAs(glass.copy(intensity = .6f)))
    }

    @Test fun `Settings offers it by name and opens it on Home`() {
        val sheet = source("CustomizationSheet.kt")
        val card = sheet.substringAfter("private fun LiquidGlassCard(").substringBefore("\n}")
        assertTrue("the switch saves through the model", "model.setLiquidGlass(glass.copy(on = it))" in card)
        assertTrue("hidden before Android 13", "SDK_INT < 33" in card)
        assertTrue("Customize does nothing when the glass cannot draw", "if (can) onCustomize()" in card)
        assertTrue(SettingsEntries.any { it.first == R.string.liquid_glass && it.third == CustomizationPage.WALLPAPER })
        assertTrue("Customize can be found too", SettingsEntries.any { it.first == R.string.customize && it.third == CustomizationPage.WALLPAPER })
        assertTrue("""onCustomizeLiquidGlass = { sheet = ""; liquidGlassSheet = true }""" in source("LauncherScreen.kt"))
    }
}

/** The color math under the picker: these are the numbers its sliders, its hex field and the readable check stand on. */
class FolioColorMathTest {
    @Test fun `known colors`() {
        assertEquals(0xFFFF0000.toInt(), hslToRgb(0f, 1f, .5f))
        assertEquals(0xFF00FF00.toInt(), hslToRgb(120f, 1f, .5f))
        assertEquals(0xFF0000FF.toInt(), hslToRgb(240f, 1f, .5f))
        assertEquals(0xFFFFFFFF.toInt(), hslToRgb(200f, .5f, 1f)); assertEquals(0xFF000000.toInt(), hslToRgb(200f, .5f, 0f))
        assertEquals(0xFF808080.toInt(), hslToRgb(0f, 0f, .5f))
        assertEquals("360 is 0", hslToRgb(0f, 1f, .5f), hslToRgb(360f, 1f, .5f))
    }

    @Test fun `a color comes back from hue, saturation and lightness as itself`() {
        for (color in listOf(0xFFE09952, 0xFF367EE2, 0xFF30D158, 0xFF1C1C1E, 0xFFFFD84D, 0xFFBF5AF2, 0xFF010203, 0xFFFEFDFC)) {
            val hsl = rgbToHsl(color.toInt())
            assertTrue("${hexOf(color.toInt())} came back as ${hexOf(hslToRgb(hsl[0], hsl[1], hsl[2]))}", rgbDistance(color.toInt(), hslToRgb(hsl[0], hsl[1], hsl[2])) <= 2f)
        }
    }

    @Test fun `a gray has no hue and no saturation`() {
        val hsl = rgbToHsl(0xFF777777.toInt())
        assertEquals(0f, hsl[0], 0f); assertEquals(0f, hsl[1], 0f)
    }

    @Test fun `contrast is WCAG's`() {
        assertEquals(21f, contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), .01f)
        assertEquals(1f, contrastRatio(0xFF336699.toInt(), 0xFF336699.toInt()), 0f)
        assertEquals("either way round", contrastRatio(0xFF336699.toInt(), 0xFFFFFFFF.toInt()), contrastRatio(0xFFFFFFFF.toInt(), 0xFF336699.toInt()), 0f)
        assertEquals("the gray WCAG gives as 4.54 to 1 on white", 4.54f, contrastRatio(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), .01f)
    }

    @Test fun `mixing`() {
        assertEquals(0xFF000000.toInt(), mixRgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), mixRgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF808080.toInt(), mixRgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), .5f))
        assertEquals("out of range is held", 0xFFFFFFFF.toInt(), mixRgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 4f))
    }

    @Test fun `hex in and out`() {
        assertEquals("#E09952", hexOf(0xFFE09952.toInt()))
        assertEquals("#000A0B", hexOf(0xFF000A0B.toInt()))
        assertEquals(0xFFE09952.toInt(), parseHex("#E09952")); assertEquals(0xFFE09952.toInt(), parseHex("e09952")); assertEquals(0xFFE09952.toInt(), parseHex("  #e09952 "))
        for (bad in listOf("", "#", "#E0995", "#E099522", "E0995G", "#GGGGGG", "blue", "#-12345")) assertEquals("\"$bad\" is not a color", null, parseHex(bad))
    }
}
