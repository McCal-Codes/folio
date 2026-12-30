package com.mccal.folio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mccal.folio.market.DebVersion
import com.mccal.folio.market.DependencyPlan
import com.mccal.folio.market.IndexPackage
import com.mccal.folio.market.InstalledPackage
import com.mccal.folio.market.MarketQueue
import com.mccal.folio.market.PackageManifest
import com.mccal.folio.market.PackageRelation
import com.mccal.folio.market.ParseResult
import com.mccal.folio.market.PlanListing
import com.mccal.folio.market.PlanProblem
import com.mccal.folio.market.PlanStep
import com.mccal.folio.market.Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The queue bar, the Review sheet and "Also installs": what they show, what TalkBack hears, and that a fold keeps the queue. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MarketQueueUiTest {
    @get:Rule val compose = createComposeRule()

    @After fun emptyQueue() { MarketQueueHolder.queue = MarketQueue() }

    private val headings = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun manifest(id: String, depends: List<String> = emptyList()): PackageManifest {
        val json = """{"format":1,"id":"$id","name":"${id.substringAfterLast('.').replaceFirstChar(Char::uppercase)}","version":"1.0",
            "author":{"name":"Someone"},"minFolio":"0.6.6","section":"themes","kind":["theme"],"permissions":[],
            "depends":${depends.joinToString(",", "[", "]") { "\"$it\"" }},"requires":{"features":["theme"]}}"""
        return (PackageManifest.parse(json) as ParseResult.Ok).value
    }

    private fun step(id: String, neededBy: String? = null) = manifest(id).let { m ->
        PlanStep(PlanListing(IndexPackage(m.id, m.version, "p/$id.foliopkg", "ab".repeat(32), 100, null, m), "https://s.example/", "Ava's Source", Source.Kind.ADDED), neededBy, null)
    }

    private fun change(op: MarketQueue.Op, id: String) =
        MarketQueue.QueuedChange(op, id, id.substringAfterLast('.').replaceFirstChar(Char::uppercase), "https://s.example/\n$id")

    @Test fun `the bar is one button saying how many changes wait, and opens Review`() {
        var reviewed = 0
        compose.setContent { MarketQueueBar(count = 3, onReview = { reviewed++ }) }
        compose.onNodeWithContentDescription("3 changes queued. Review").assertIsDisplayed().performClick()
        assertEquals(1, reviewed)
        // One node for TalkBack, not a count, a label and a word read one by one.
        compose.onAllNodesWithContentDescription("3 changes queued. Review").assertCountEquals(1)
    }

    @Test fun `with nothing queued there is no bar`() {
        compose.setContent { MarketQueueBar(count = 0, onReview = {}) }
        compose.onNodeWithTag("market-queue-bar").assertDoesNotExist()
    }

    @Test fun `with Reduce Motion the bar is simply there, with no slide to wait for`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalReduceMotion provides true) { MarketQueueBar(count = 1, onReview = {}) } }
        // Not a single frame of animation is allowed to pass, and the bar is already in place.
        compose.onNodeWithContentDescription("1 change queued. Review").assertIsDisplayed()
    }

    @Test fun `Review groups the queue under headings, with what comes along, and Confirm sends the whole plan`() {
        val queue = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.dock")).add(change(MarketQueue.Op.REMOVE, "dev.a.labels"))
        val plan = DependencyPlan.Ready(listOf(step("dev.a.blur", neededBy = "Dock"), step("dev.a.dock")))
        var confirmed: DependencyPlan.Ready? = null
        compose.setContent {
            MarketReviewSheet(queue, plan, emptyList(), emptyMap(), versionOf = { "1.0" }, onTakeOut = {}, onClear = {}, onConfirm = { confirmed = it })
        }
        compose.onNodeWithText("Installs".uppercase()).assertIsDisplayed()
        compose.onNodeWithText("Also installs".uppercase()).assertIsDisplayed()
        // Who needs it, and the source it comes from: that can be one other than the package's own.
        compose.onNodeWithText("Dock needs it · Ava's Source").assertIsDisplayed()
        compose.onNodeWithText("Removals".uppercase()).assertIsDisplayed()
        // The title and each group are headings, so TalkBack can jump between them.
        assertEquals(4, compose.onAllNodes(headings).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Take Dock out of the queue").assertIsDisplayed()
        compose.onNodeWithTag("market-review-confirm").assertIsEnabled().performClick()
        assertSame(plan, confirmed)
    }

    @Test fun `taking a change out shrinks its row away, then takes it out of the queue once`() {
        var queue by androidx.compose.runtime.mutableStateOf(MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.dock")).add(change(MarketQueue.Op.INSTALL, "dev.a.blur")))
        val takenOut = mutableListOf<String>()
        compose.setContent {
            MarketReviewSheet(queue, DependencyPlan.Ready(listOf(step("dev.a.dock"), step("dev.a.blur"))), emptyList(), emptyMap(), versionOf = { "1.0" },
                onTakeOut = { id -> takenOut += id; queue = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.blur")) }, onClear = {}, onConfirm = {})
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Take Dock out of the queue").performClick()
        compose.mainClock.advanceTimeByFrame()
        // Still leaving: the queue keeps it until the row has shrunk away.
        assertTrue(takenOut.isEmpty())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf("dev.a.dock"), takenOut)
        compose.onAllNodesWithContentDescription("Take Dock out of the queue").assertCountEquals(0)
        compose.onNodeWithContentDescription("Take Blur out of the queue").assertIsDisplayed()
    }

    @Test fun `a blocked plan says why first and Confirm stays off`() {
        val queue = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.dock"))
        val plan = DependencyPlan.Blocked(listOf(PlanProblem.Conflict("Dock", "Solid Dock")))
        val problems = listOf(planProblemText(ApplicationProvider.getApplicationContext(), plan.problems.single()) { it })
        compose.setContent {
            MarketReviewSheet(queue, plan, problems, emptyMap(), versionOf = { null }, onTakeOut = {}, onClear = {}, onConfirm = { error("must not confirm") })
        }
        compose.onNodeWithText("Dock and Solid Dock can't be on together").assertIsDisplayed()
        compose.onNodeWithTag("market-review-confirm").assertIsNotEnabled()
    }

    @Test fun `every problem has its own sentence, naming packages rather than ids`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val names = mapOf("dev.a.blur" to "Blur Kit")
        fun say(p: PlanProblem) = planProblemText(context, p) { names[it] ?: it }
        val blur = PackageRelation("dev.a.blur", null, null)
        assertEquals("Dock needs Blur Kit, and none of your sources has a version that fits", say(PlanProblem.NotInSources(blur, "Dock")))
        assertTrue(say(PlanProblem.SupporterOnly(blur, "Dock", "Supporter")).contains("never adds a supporter package"))
        assertEquals("Old Labels can't be removed while Dock needs it", say(PlanProblem.StillNeeded("Old Labels", "Dock")))
        assertEquals(
            "Dock needs Blur Kit, and more than one of your sources offers it (One, Two). Get it first from the one you trust",
            say(PlanProblem.Ambiguous(blur, "Dock", listOf("One", "Two"))),
        )
        assertEquals("That's more than 16 packages at once. Confirm fewer", say(PlanProblem.TooMany))
        assertEquals("Blur Kit, Dock need each other, so Folio can't tell which goes on first", say(PlanProblem.Cycle(listOf("dev.a.blur", "Dock", "dev.a.blur"))))
        assertEquals("Update Blur Kit first. The installed version doesn't work with Dock.", say(PlanProblem.UpdateFirst("Blur Kit", "Dock")))
        val slot = com.mccal.folio.market.CompatCheck.Slot(com.mccal.folio.market.Capability.THEME)
        assertEquals(
            "This package requires exclusive-slot support, which this version of Folio doesn't support yet.",
            say(PlanProblem.CannotInstall("dev.a.dock", "Dock", com.mccal.folio.market.CompatVerdict.CannotInstall(com.mccal.folio.market.CompatReason.EXCLUSIVE_SLOT, slot))),
        )
    }

    @Test fun `the install sheet names what comes along before Get, and Get says how many`() {
        var queued = 0
        compose.setContent {
            val m = manifest("dev.a.dock", depends = listOf("dev.a.blur"))
            MarketInstallSheet(
                entry = IndexPackage(m.id, m.version, "p/dock.foliopkg", "ab".repeat(32), 100, null, m), builtIn = false,
                onGet = {}, onCancel = {}, alsoInstalls = listOf(step("dev.a.blur", neededBy = "Dock")), onQueue = { queued++ },
            )
        }
        compose.onNodeWithTag("install-also").assertIsDisplayed()
        compose.onNodeWithText("Blur 1.0").assertIsDisplayed()
        compose.onNodeWithTag("market-install-confirm").assertIsEnabled()
        compose.onNodeWithText("Get 2").assertIsDisplayed()
        compose.onNodeWithTag("market-install-queue").performClick()
        assertEquals(1, queued)
    }

    @Test fun `when the plan is blocked the sheet says why and Get is off`() {
        compose.setContent {
            val m = manifest("dev.a.dock", depends = listOf("dev.a.blur"))
            MarketInstallSheet(
                entry = IndexPackage(m.id, m.version, "p/dock.foliopkg", "ab".repeat(32), 100, null, m), builtIn = false,
                onGet = {}, onCancel = {}, blocked = listOf("Dock and Solid Dock can't be on together"), onQueue = {},
            )
        }
        compose.onNodeWithTag("install-blocked").assertIsDisplayed()
        compose.onNodeWithTag("install-also").assertDoesNotExist()
        compose.onNodeWithTag("market-install-confirm").assertIsNotEnabled()
        compose.onNodeWithTag("market-install-queue").assertIsNotEnabled()
    }

    // A fold rebuilds the activity and keeps the process, so the holder alone keeps the queue then. When Android ends
    // the process instead, the holder starts empty and the queue comes back from saved state.
    @Test fun `a fold keeps the queue, and so does Android ending the process`() {
        // A fold: the activity's state is saved and restored, and the process (with the holder) lives on.
        val fold = StateRestorationTester(compose)
        val queue = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.dock")).add(change(MarketQueue.Op.UPDATE, "dev.a.sunset"))
        MarketQueueHolder.queue = queue
        fold.setContent { SaveMarketQueue() }
        fold.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(queue, MarketQueueHolder.queue)
    }

    @Test fun `when Android ends the process, the queue comes back from saved state`() {
        val queue = MarketQueue().add(change(MarketQueue.Op.INSTALL, "dev.a.dock")).add(change(MarketQueue.Op.REMOVE, "dev.a.labels"))
        MarketQueueHolder.queue = queue
        val first = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        var registry by androidx.compose.runtime.mutableStateOf(first)
        compose.setContent {
            androidx.compose.runtime.key(registry) {
                CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides registry) { SaveMarketQueue() }
            }
        }
        compose.waitForIdle()
        val saved = first.performSave()
        // A new process: the holder starts empty, and the screen is built again from what was saved.
        compose.runOnIdle {
            MarketQueueHolder.queue = MarketQueue()
            registry = androidx.compose.runtime.saveable.SaveableStateRegistry(saved) { true }
        }
        compose.waitForIdle()
        assertEquals(queue, MarketQueueHolder.queue)
    }

    @Test fun `an installed record's version shows as from and to in Updates`() {
        val queue = MarketQueue().add(change(MarketQueue.Op.UPDATE, "dev.a.sunset"))
        val installed = mapOf("dev.a.sunset" to InstalledPackage("dev.a.sunset", DebVersion.parse("1.0")!!, "Sunset", InstalledPackage.Origin.FOLIO_SOURCE, "https://s.example/", 0, emptyList(), true))
        compose.setContent {
            MarketReviewSheet(queue, DependencyPlan.Ready(listOf(step("dev.a.sunset"))), emptyList(), installed, versionOf = { "1.1" }, onTakeOut = {}, onClear = {}, onConfirm = {})
        }
        compose.onNodeWithText("1.0 to 1.1").assertIsDisplayed()
    }
}
