package com.mccal.folio

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Cabinet's replies, Harborline's letting go, Roll Call's menu, Flipbook's strength and Palette's own colors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TweakExtrasTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var view: View

    private fun icon(color: Int) = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    private val blue = 0xFF2F6BFF.toInt()
    private fun app(name: String, color: Int = blue, label: String = name.replaceFirstChar { it.uppercase() }) =
        AppEntry("com.example.$name/.Main", label, icon(color), ComponentName("com.example.$name", ".Main"))
    private fun note(key: String, pkg: String = "com.example.chat", reply: Boolean = false, read: Boolean = false, clearable: Boolean = true) =
        NotificationItem(key, pkg, "Chat", icon(blue), "Alex", "Lunch at noon?", 1, clearable, null, canReply = reply, canMarkRead = read)

    @After fun quiet() { IslandListenerService.notificationsMutable.value = emptyList() }

    /** What is on the screen now, kept as a picture when asked for: -Pfolio.clipsDir=<folder>. */
    private fun picture(name: String) {
        val dir = System.getProperty("folio.clipsDir") ?: return
        compose.waitForIdle()
        val root = view.rootView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1C1C1E.toInt()) }
        compose.runOnUiThread { root.draw(Canvas(picture)) }
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `Cabinet replies and marks as read only where the app offers it`() {
        IslandListenerService.notificationsMutable.value = listOf(note("a", reply = true, read = true), note("b"))
        compose.setContent { AppPanel(app("chat"), onDismiss = {}, onOpen = {}) }
        assertEquals(2, compose.onAllNodesWithText("Alex").fetchSemanticsNodes().size)
        assertEquals("only the first can be answered", 1, compose.onAllNodesWithText("Reply").fetchSemanticsNodes().size)
        compose.onNodeWithText("Mark as Read").assertIsDisplayed()
        compose.onNodeWithText("Reply").performClick()
        compose.onNode(hasSetTextAction()).assertExists()
        compose.onNodeWithText("Mark as Read").assertDoesNotExist()
    }

    private fun dock(opens: Boolean, launched: MutableList<String>) {
        val apps = listOf(app("a"), app("b"), app("c"))
        val ids = apps.map { it.id }
        compose.setContent {
            val slide = rememberDockSlide(3, 60f, 44f, .4f, 2f, 40f, 40f, busy = false)
            Box(Modifier.size(300.dp).testTag("home")) {
                Box(Modifier.width(68.dp)) {
                    DockAppColumn(ids, ids, apps.associateBy { it.id }, 60f, 44f, HomeDragState(), null, onLaunch = { it, _ -> launched += it.label }, onChoose = {},
                        slide = slide, letGoOpens = opens)
                }
            }
        }
    }

    private fun slideTo(x: Int, y: Int) = compose.onNodeWithTag("home").performTouchInput {
        down(Offset(34.dp.toPx(), 30.dp.toPx())); moveBy(Offset(0f, 20.dp.toPx())); moveTo(Offset(34.dp.toPx(), 90.dp.toPx()))
        moveTo(Offset(x.dp.toPx(), y.dp.toPx())); up()
    }

    @Test fun `letting go on the dock opens the app under the finger, and off it nothing`() {
        val launched = mutableListOf<String>()
        dock(opens = true, launched)
        slideTo(34, 150)
        compose.runOnIdle { assertEquals(listOf("C"), launched) }
        slideTo(200, 150)
        compose.runOnIdle { assertEquals("slid away", listOf("C"), launched) }
        compose.onNodeWithTag("dock-slot-1").performClick()
        compose.runOnIdle { assertEquals("a tap is still one", listOf("C", "B"), launched) }
    }

    @Test fun `letting go opens nothing until it is turned on`() {
        val launched = mutableListOf<String>()
        dock(opens = false, launched)
        slideTo(34, 150)
        compose.runOnIdle { assertEquals(emptyList<String>(), launched) }
        assertTrue(!TweakOptions.on(emptyMap(), "dockMagnify", "letGo"))
    }

    @Test fun `holding an app in Roll Call opens its menu and does not pick it`() {
        var chosen by mutableStateOf<String?>(null)
        var closed = 0
        val group = listOf(note("a"), note("b"), note("c", clearable = false))
        compose.setContent {
            Box(Modifier.padding(top = 40.dp).height(300.dp)) {
                NotificationAppRow(listOf(group), chosen, menu = { items, dismiss -> NotificationAppMenu(items, { closed++ }, dismiss) }) { chosen = it }
            }
        }
        compose.onNodeWithContentDescription("Chat").performTouchInput { longClick() }
        compose.onNodeWithTag("roll-call-menu").assertIsDisplayed()
        compose.runOnIdle { assertNull("a hold is not a tap", chosen) }
        compose.onNodeWithText("Clear 2").assertIsDisplayed()
        // Nothing to open: this app isn't on the phone.
        compose.onNodeWithTag("roll-call-open").assertDoesNotExist()
        compose.onNodeWithText("Notification Settings").performClick()
        compose.runOnIdle { assertEquals(1, closed) }
        assertEquals("com.example.chat", shadowOf(context).nextStartedActivity.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
        compose.onNodeWithTag("roll-call-menu").assertDoesNotExist()
        compose.onNodeWithContentDescription("Chat").performClick()
        compose.runOnIdle { assertEquals("com.example.chat", chosen) }
    }

    @Test fun `strength turns and moves an effect less and keeps a page at rest`() {
        val cube = PageEffect.CUBE.spec!!
        assertSame(cube, cube.atStrength(1f))
        assertEquals(cube.rotationY(1f) / 2, cube.atStrength(.5f).rotationY(1f), .001f)
        val made = PackagedPageEffect.of("x", "X", 0f, "center", 0f, 3f, org.json.JSONObject(
            """{"rotationZ":{"keys":[{"at":1,"value":40}]},"translateY":{"keys":[{"at":1,"value":0.2}]},"scale":{"keys":[{"at":1,"value":0.6}]},"pivotY":2}""")).spec
        val half = made.atStrength(.5f)
        assertEquals(20f, half.rotationZ(1f), .001f)
        assertEquals(.1f, half.translateY(1f), .001f)
        assertEquals("a shrink is halved, not the size", .8f, half.scale(1f), .001f)
        assertEquals(2f, half.pivotY, 0f)
        assertEquals(1f, half.scale(0f), 0f)
        val set = LauncherState(pageEffect = PageEffect.CUBE, tweakOptions = TweakOptions.set(emptyMap(), "pageEffects", "strength", "40"))
        assertEquals(cube.atStrength(.4f), set.pageEffectSpec())
        assertEquals("reset brings it all back", cube, set.withTweakReset("pageEffects").pageEffectSpec())
    }

    @Test fun `own colors are kept as packages and colors, and nothing else is`() {
        fun set(value: String) = TweakOptions.set(emptyMap(), PALETTE_ID, "colors", value)
        val two = "com.example.mail=#3366FF,com.example.chat=#00AA55"
        assertEquals(mapOf("com.example.mail" to 0xFF3366FF.toInt(), "com.example.chat" to 0xFF00AA55.toInt()), TweakOptions.appColors(two))
        assertEquals(two, TweakOptions.appColorsValue(TweakOptions.appColors(two)))
        assertEquals(two, TweakOptions.value(set(two), PALETTE_ID, "colors"))
        for (odd in listOf("mail=#3366FF", "com.example.mail=blue", "com.example.mail=3366FF", "com.example.mail", "com.example.mail=#3366FF,", "com.a.b=#111111,com.a.b=#222222"))
            assertEquals(odd, emptyMap<String, Map<String, String>>(), set(odd))
        assertEquals(100, TweakOptions.appColors(TweakOptions.appColorsValue((1..120).associate { "com.example.a$it" to blue })).size)
    }

    @Test fun `an app's own color comes before its icon's, and an app left plain has none`() {
        val seen = mutableMapOf<String, Color?>()
        compose.setContent {
            CompositionLocalProvider(LocalTintOptions provides TintOptions(plain = setOf("com.b.b"), own = mapOf("com.a.a" to 0xFF00AA55.toInt(), "com.b.b" to blue))) {
                for (id in listOf("com.a.a", "com.b.b")) seen[id] = rememberAppTint(icon(blue), id)
            }
        }
        compose.runOnIdle { assertEquals(Color(0xFF00AA55), seen["com.a.a"]); assertNull(seen["com.b.b"]) }
        // The brightest ones are the hardest to read white on.
        for (color in listOf(0xFFFFFF00, 0xFFFFFFFF, 0xFF00FFFF)) assertTrue(quietContrast(paletteTint(FolioGlass.card, Color(color), PALETTE_CARD * 1.75f)) >= 4.5f)
    }

    @Test fun `a color is picked under the app's name and can go back to the icon's`() {
        var colors by mutableStateOf(mapOf("com.example.mail" to 0xFFFFCC00.toInt()))
        val apps = listOf(app("calendar", 0xFFE5484D.toInt()), app("chat", 0xFF30A46C.toInt()), app("mail"), app("weather", 0xFF8E8E93.toInt()))
        compose.setContent {
            view = LocalView.current
            Column(Modifier.background(Color(0xFF1C1C1E))) {
                AppColorsSheet("App colors of your own", apps, colors, setOf("com.example.chat"), 1f, "t", {}) { app, color ->
                    colors = if (color == null) colors - app else colors + (app to color)
                }
            }
        }
        compose.onNodeWithText("#FFCC00").assertIsDisplayed()
        compose.onNodeWithTag("t-app-com.example.mail").performClick()
        compose.onNodeWithTag("color-hue").assertIsDisplayed()
        picture("palette colors")
        compose.onNodeWithTag("t-icon-color").performClick()
        compose.runOnIdle { assertEquals(emptyMap<String, Int>(), colors) }
        compose.onNodeWithTag("t-app-com.example.chat").performClick()
        compose.onNodeWithTag("color-hue").performTouchInput { down(center); moveBy(Offset(60f, 0f)); up() }
        compose.runOnIdle { assertEquals("one color, for the app that is open", setOf("com.example.chat"), colors.keys) }
    }

    @Test fun `Flipbook's strength is above its effects and changes them`() {
        var state by mutableStateOf(LauncherState(pageEffect = PageEffect.CUBE))
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Column { FlipbookEffects(state, {}, {}) { state = state.copy(tweakOptions = TweakOptions.set(state.tweakOptions, "pageEffects", "strength", it)) } }
            }
        }
        picture("flipbook full")
        compose.onNodeWithTag("tweak-option-pageEffects-strength").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.runOnIdle { assertEquals("40", TweakOptions.value(state.tweakOptions, "pageEffects", "strength")) }
        picture("flipbook 40")
    }

    // Their motion: each change takes a few frames instead of one, and none with Reduce Motion.
    private fun frames(n: Int) = repeat(n) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); compose.mainClock.advanceTimeByFrame() }
    private fun count(tag: String) = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test fun `a swap fades across while the room grows, and with Reduce Motion it is at once`() {
        var got by mutableStateOf(false)
        var reduce by mutableStateOf(false)
        var swapTop = { -1 }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduce) {
                Column {
                    Box(Modifier.size(10.dp, 30.dp))
                    ContentSwap(got, "test") { big -> // english-only
                        swapTop = LocalSwapTop.current
                        Box(Modifier.size(100.dp, if (big) 200.dp else 50.dp).testTag(if (big) "big" else "small"))
                    }
                    Box(Modifier.size(10.dp).testTag("below"))
                }
            }
        }
        frames(30)
        assertEquals(80.dp, bounds("below").top)
        got = true
        frames(3)
        assertEquals("only the new side is read while they cross", 1 to 0, count("big") to count("small"))
        val mid = bounds("below").top
        assertTrue("the room grows, $mid", mid > 80.dp && mid < 230.dp)
        frames(90)
        assertEquals(0, count("small"))
        assertEquals(230.dp, bounds("below").top)
        // A preview kept in view inside it measures from the swap, so the swap says how far down it is.
        compose.runOnIdle { assertEquals(with(compose.density) { 30.dp.roundToPx() }, swapTop()) }
        reduce = true
        got = false
        frames(2)
        assertEquals("at once", 0, count("big"))
        assertEquals(80.dp, bounds("below").top)
    }

    @Test fun `turning a tweak off dims its settings over a few frames`() {
        var on by mutableStateOf(true)
        var dim = 0f
        compose.mainClock.autoAdvance = false
        compose.setContent { dim = rememberTweakDim(on).value }
        frames(5)
        assertEquals(1f, dim)
        on = false
        frames(3)
        assertTrue("on its way, $dim", dim < 1f && dim > tweakDependentAlpha(false))
        frames(60)
        assertEquals(tweakDependentAlpha(false), dim)
    }

    @Test fun `a picker grows open under its app, the last one closes, and the list keeps it in view`() {
        val apps = listOf("calendar", "chat", "mail", "maps", "notes", "weather", "wallet").map { app(it) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            Box(Modifier.height(460.dp).background(Color(0xFF1C1C1E))) {
                AppColorsSheet("App colors of your own", apps, emptyMap(), emptySet(), 1f, "t", {}) { _, _ -> }
            }
        }
        frames(30)
        val sheet = bounds("t-sheet")
        // The lowest app that shows whole, so its picker would open below the sheet.
        val low = apps.map { "t-app-${it.packageName}" }.filter { count(it) > 0 }.last { bounds(it).bottom <= sheet.bottom }
        compose.onNodeWithTag(low).performClick()
        frames(3)
        assertEquals("opening", 1, count("color-hue"))
        frames(120)
        assertTrue("in view, ${bounds("color-hue")} in $sheet", bounds("color-hue").bottom <= sheet.bottom)
        picture("palette picker in view")
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasTestTag("t-app-com.example.calendar"))
        compose.onNodeWithTag("t-app-com.example.calendar").performClick()
        frames(3)
        assertEquals("one closing as the other opens", 2, count("color-hue"))
        frames(120)
        assertEquals(1, count("color-hue"))
    }

    @Test fun `an app cleared from Roll Call fades out and the next slides into its place`() {
        val mail = NotificationItem("m", "com.example.mail", "Mail", icon(blue), "Sam", "Invoice", 1, true, null)
        var groups by mutableStateOf(listOf(listOf(note("a")), listOf(mail)))
        compose.mainClock.autoAdvance = false
        compose.setContent { Box(Modifier.padding(top = 40.dp).height(300.dp)) { NotificationAppRow(groups, null) {} } }
        frames(30)
        val chatAt = compose.onNodeWithContentDescription("Chat").getUnclippedBoundsInRoot().left
        val mailAt = compose.onNodeWithContentDescription("Mail").getUnclippedBoundsInRoot().left
        groups = listOf(listOf(mail))
        frames(4)
        val sliding = compose.onNodeWithContentDescription("Mail").getUnclippedBoundsInRoot().left
        assertTrue("on its way, $mailAt to $sliding to $chatAt", sliding < mailAt && sliding > chatAt)
        frames(120)
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Chat")).fetchSemanticsNodes().size)
        assertEquals(chatAt, compose.onNodeWithContentDescription("Mail").getUnclippedBoundsInRoot().left)
    }

    @Test fun `Cabinet's buttons and its reply field cross over`() {
        IslandListenerService.notificationsMutable.value = listOf(note("a", reply = true, read = true))
        compose.mainClock.autoAdvance = false
        compose.setContent { AppPanel(app("chat"), onDismiss = {}, onOpen = {}) }
        frames(60)
        compose.onNodeWithText("Reply").performClick()
        frames(3)
        assertEquals("the buttons fading out can't be tapped or read", 0, compose.onAllNodesWithText("Mark as Read").fetchSemanticsNodes().size)
        compose.onNode(hasSetTextAction()).assertExists()
        frames(120)
        compose.onNodeWithText("Mark as Read").assertDoesNotExist()
    }
}

