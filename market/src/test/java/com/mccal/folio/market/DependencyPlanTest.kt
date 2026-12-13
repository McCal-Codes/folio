package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The resolver behind "Also installs": what it picks, from where, and everything that stops a plan whole. */
class DependencyPlanTest {
    private val community = "https://community.example/"
    private val other = "https://other.example/"
    private val supporter = "https://supporter.example/"

    private fun manifest(
        id: String,
        version: String = "1.0",
        depends: List<String> = emptyList(),
        conflicts: List<String> = emptyList(),
        breaks: List<String> = emptyList(),
        kind: String = "theme",
        requires: List<String> = listOf("theme"),
        minSdk: Int? = null,
        slot: Boolean = false,
    ): PackageManifest {
        fun list(xs: List<String>) = xs.joinToString(",", "[", "]") { "\"$it\"" }
        val via = if (kind == "externalApp") ""","via":[{"store":"playStore","id":"com.example.app"}]""" else ""
        val sdk = minSdk?.let { ""","minSdk":$it""" }.orEmpty() + (if (slot) ""","slot":"theme"""" else "")
        val json = """{"format":1,"id":"$id","name":"${id.substringAfterLast('.')}","version":"$version",
            "author":{"name":"Someone"},"minFolio":"0.6.6","section":"themes","kind":["$kind"],"permissions":[],
            "depends":${list(depends)},"conflicts":${list(conflicts)},"breaks":${list(breaks)},
            "requires":{"features":${list(requires)}}$via$sdk}"""
        val parsed = PackageManifest.parse(json)
        assertTrue("$parsed", parsed is ParseResult.Ok)
        return (parsed as ParseResult.Ok).value
    }

    private fun listing(
        manifest: PackageManifest,
        source: String = community,
        kind: Source.Kind = if (source == supporter) Source.Kind.SUPPORTER else Source.Kind.ADDED,
        unavailable: String? = null,
    ) = PlanListing(
        IndexPackage(manifest.id, manifest.version, "p/${manifest.id}.foliopkg", "ab".repeat(32), 100, null, manifest),
        source, source.removePrefix("https://").trimEnd('/'), kind, unavailable,
    )

    private fun installed(id: String, version: String = "1.0", enabled: Boolean = true) =
        InstalledPackage(id, DebVersion.parse(version)!!, id.substringAfterLast('.'), InstalledPackage.Origin.FOLIO_SOURCE, community, 0, emptyList(), enabled)

    private fun context(installed: List<InstalledPackage> = emptyList(), sdk: Int? = null) =
        CompatContext(Capability.entries.toSet(), null, installed, { true }, androidSdk = sdk)

    private fun ready(plan: DependencyPlan): DependencyPlan.Ready {
        assertTrue("expected a plan, got $plan", plan is DependencyPlan.Ready)
        return plan as DependencyPlan.Ready
    }

    private fun blocked(plan: DependencyPlan): List<PlanProblem> {
        assertTrue("expected a block, got $plan", plan is DependencyPlan.Blocked)
        return (plan as DependencyPlan.Blocked).problems
    }

    @Test fun `a package with nothing missing is a plan of one`() {
        val target = listing(manifest("dev.a.target"))
        val plan = ready(DependencyPlan.resolve(target, listOf(target), context()))
        assertEquals(listOf("dev.a.target"), plan.steps.map { it.id })
        assertTrue(plan.alsoInstalls.isEmpty())
    }

    @Test fun `missing dependencies go on first, deepest first, and say who needs them`() {
        val base = listing(manifest("dev.a.base"))
        val mid = listing(manifest("dev.a.mid", depends = listOf("dev.a.base")))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.mid (>= 1.0)")))
        val plan = ready(DependencyPlan.resolve(target, listOf(base, mid, target), context()))
        assertEquals(listOf("dev.a.base", "dev.a.mid", "dev.a.target"), plan.steps.map { it.id })
        assertEquals(listOf("mid", "target"), plan.alsoInstalls.map { it.neededBy })
    }

    @Test fun `a dependency already on and new enough is left alone`() {
        val base = listing(manifest("dev.a.base", "2.0"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base (>= 1.0)")))
        val plan = ready(DependencyPlan.resolve(target, listOf(base, target), context(listOf(installed("dev.a.base", "1.5")))))
        assertEquals(listOf("dev.a.target"), plan.steps.map { it.id })
    }

    // Cabinet 1.0.1 from Folio's tweaks source is on; the only listing a relation fits is the 1.0.0 built into Folio.
    @Test fun `a dependency is never met by putting an older listing over the newer one on the phone`() {
        val bundled = listing(manifest("dev.a.base", "1.0.0"), source = "folio://built-in/", kind = Source.Kind.BUILT_IN)
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base (<< 1.0.1)")))
        val problems = blocked(DependencyPlan.resolve(target, listOf(bundled, target), context(listOf(installed("dev.a.base", "1.0.1")))))
        assertEquals(listOf(PlanProblem.Older("base", DebVersion.parse("1.0.1")!!, DebVersion.parse("1.0.0")!!)), problems)
    }

    @Test fun `a queued Get of an older listing than the one installed stops with both versions named`() {
        val bundled = listing(manifest("dev.a.base", "1.0.0"), source = "folio://built-in/", kind = Source.Kind.BUILT_IN)
        val problems = blocked(DependencyPlan.resolveAll(listOf(bundled), listOf(bundled), context(listOf(installed("dev.a.base", "1.0.1")))))
        assertTrue("$problems", problems.single() is PlanProblem.Older)
    }

    @Test fun `a dependency on at too old a version is updated in the plan`() {
        val base = listing(manifest("dev.a.base", "2.0"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base (>= 2.0)")))
        val plan = ready(DependencyPlan.resolve(target, listOf(base, target), context(listOf(installed("dev.a.base", "1.0")))))
        val update = plan.steps.first()
        assertEquals("dev.a.base", update.id)
        assertEquals("1.0", update.replaces?.version.toString())
    }

    @Test fun `the target's own source comes first, then Folio's, then the newest elsewhere`() {
        val own = listing(manifest("dev.a.base", "1.0"), source = community)
        val newerElsewhere = listing(manifest("dev.a.base", "3.0"), source = other)
        val folio = listing(manifest("dev.a.base", "2.0"), source = "folio://built-in/", kind = Source.Kind.BUILT_IN)
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")), source = community)
        assertEquals(community, ready(DependencyPlan.resolve(target, listOf(newerElsewhere, folio, own, target), context())).steps.first().listing.sourceUrl)
        assertEquals("folio://built-in/", ready(DependencyPlan.resolve(target, listOf(newerElsewhere, folio, target), context())).steps.first().listing.sourceUrl)
        val third = listing(manifest("dev.a.base", "2.5"), source = other)
        assertEquals("3.0", ready(DependencyPlan.resolve(target, listOf(third, newerElsewhere, target), context())).steps.first().listing.version.toString())
    }

    // A source could list a higher version of someone else's id to be the one picked. Two sources offering the same
    // id is two packages wearing one name, so the plan stops and names both instead of taking the newest.
    @Test fun `two other sources offering a dependency is the person's call, not a newest-wins guess`() {
        val third = "https://third.example/"
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")), source = community)
        val fromOther = listing(manifest("dev.a.base", "1.0"), source = other)
        val higherFromThird = listing(manifest("dev.a.base", "9.0"), source = third)
        val problem = blocked(DependencyPlan.resolve(target, listOf(fromOther, higherFromThird, target), context())).single() as PlanProblem.Ambiguous
        assertEquals("dev.a.base", problem.relation.id)
        assertEquals(listOf("other.example", "third.example"), problem.sourceLabels.sorted())
        // The package's own source still settles it, whatever the others list.
        val own = listing(manifest("dev.a.base", "1.0"), source = community)
        assertEquals(community, ready(DependencyPlan.resolve(target, listOf(fromOther, higherFromThird, own, target), context())).steps.first().listing.sourceUrl)
    }

    @Test fun `an unsigned local source fills only what its own packages need`() {
        val local = "http://127.0.0.1:8080/"
        val base = listing(manifest("dev.a.base"), source = local, kind = Source.Kind.LOCAL_DEV)
        val fromElsewhere = listing(manifest("dev.a.target", depends = listOf("dev.a.base")), source = community)
        assertTrue(blocked(DependencyPlan.resolve(fromElsewhere, listOf(base, fromElsewhere), context())).single() is PlanProblem.NotInSources)
        val fromLocal = listing(manifest("dev.a.target", depends = listOf("dev.a.base")), source = local, kind = Source.Kind.LOCAL_DEV)
        assertEquals(local, ready(DependencyPlan.resolve(fromLocal, listOf(base, fromLocal), context())).steps.first().listing.sourceUrl)
    }

    @Test fun `a version outside the relation is never picked`() {
        val tooOld = listing(manifest("dev.a.base", "0.9"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base (>= 1.0)")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(tooOld, target), context())).single()
        assertTrue("$problem", problem is PlanProblem.NotInSources)
    }

    @Test fun `nothing in the person's sources is a plain not-found, and no source is added`() {
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.nowhere")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(target), context())).single() as PlanProblem.NotInSources
        assertEquals("dev.a.nowhere", problem.relation.id)
        assertEquals("target", problem.neededBy)
    }

    @Test fun `a supporter-only dependency is never added for someone`() {
        val paid = listing(manifest("dev.a.base"), source = supporter)
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(paid, target), context())).single() as PlanProblem.SupporterOnly
        assertEquals("supporter.example", problem.sourceLabel)
    }

    @Test fun `an app dependency is never installed, it becomes a get-it-first step`() {
        val app = listing(manifest("dev.a.app", kind = "externalApp", requires = emptyList()))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.app")))
        assertTrue(blocked(DependencyPlan.resolve(target, listOf(app, target), context())).single() is PlanProblem.ExternalApp)
    }

    @Test fun `a pulled dependency blocks with its reason`() {
        val pulled = listing(manifest("dev.a.base"), unavailable = "it crashed Home")
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(pulled, target), context())).single() as PlanProblem.Unavailable
        assertEquals("it crashed Home", problem.reason)
    }

    @Test fun `a dependency that is on the phone but off stops the plan`() {
        val base = listing(manifest("dev.a.base"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(base, target), context(listOf(installed("dev.a.base", enabled = false))))).single()
        assertTrue("$problem", problem is PlanProblem.TurnedOff)
    }

    @Test fun `a dependency that conflicts with something installed blocks the whole plan and names both`() {
        val base = listing(manifest("dev.a.base", conflicts = listOf("dev.a.rival")))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(base, target), context(listOf(installed("dev.a.rival"))))).single()
        assertEquals(PlanProblem.Conflict("base", "rival"), problem)
    }

    @Test fun `two packages in the plan that conflict block it, in either direction`() {
        val base = listing(manifest("dev.a.base"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base"), conflicts = listOf("dev.a.base")))
        assertTrue(blocked(DependencyPlan.resolve(target, listOf(base, target), context())).any { it is PlanProblem.Conflict })
        val breaker = listing(manifest("dev.a.base", breaks = listOf("dev.a.target (<< 2.0)")))
        val needs = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        assertTrue(blocked(DependencyPlan.resolve(needs, listOf(breaker, needs), context())).any { it is PlanProblem.Conflict })
    }

    @Test fun `an installed package that conflicts with a planned one blocks, when its manifest is known`() {
        val base = listing(manifest("dev.a.base"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val rival = manifest("dev.a.rival", conflicts = listOf("dev.a.base"))
        val plan = DependencyPlan.resolve(target, listOf(base, target), context(listOf(installed("dev.a.rival")))) { if (it.id == rival.id) rival else null }
        assertEquals(PlanProblem.Conflict("base", "rival"), blocked(plan).single())
    }

    @Test fun `breaking an installed version names the update to get first, when a source has one`() {
        val target = listing(manifest("dev.a.target", breaks = listOf("dev.a.base (<< 2.0)")))
        val ctx = context(listOf(installed("dev.a.base", "1.0")))
        assertEquals(PlanProblem.UpdateFirst("base", "target"), blocked(DependencyPlan.resolve(target, listOf(listing(manifest("dev.a.base", "2.0")), target), ctx)).single())
        // No update in a source, or only one the target still breaks, or one from another source: the plain conflict.
        assertEquals(PlanProblem.Conflict("target", "base 1.0"), blocked(DependencyPlan.resolve(target, listOf(target), ctx)).single())
        assertEquals(PlanProblem.Conflict("target", "base 1.0"), blocked(DependencyPlan.resolve(target, listOf(listing(manifest("dev.a.base", "1.5")), target), ctx)).single())
        assertEquals(PlanProblem.Conflict("target", "base 1.0"), blocked(DependencyPlan.resolve(target, listOf(listing(manifest("dev.a.base", "2.0"), source = other), target), ctx)).single())
        assertEquals(PlanProblem.Conflict("target", "base 1.0"), blocked(DependencyPlan.resolve(target, listOf(listing(manifest("dev.a.base", "2.0"), unavailable = "pulled"), target), ctx)).single())
    }

    @Test fun `an update this phone couldn't take is never the one to get first`() {
        val target = listing(manifest("dev.a.target", breaks = listOf("dev.a.base (<< 2.0)")))
        val ctx = context(listOf(installed("dev.a.base", "1.0")), sdk = 30)
        for (update in listOf(manifest("dev.a.base", "2.0", slot = true), manifest("dev.a.base", "2.0", minSdk = 99))) {
            assertEquals(PlanProblem.Conflict("target", "base 1.0"), blocked(DependencyPlan.resolve(target, listOf(listing(update), target), ctx)).single())
        }
        assertEquals(PlanProblem.UpdateFirst("base", "target"), blocked(DependencyPlan.resolve(target, listOf(listing(manifest("dev.a.base", "2.0")), target), ctx)).single())
    }

    @Test fun `an installed package that breaks a planned one names itself as the update to get first`() {
        val target = listing(manifest("dev.a.target"))
        val ctx = context(listOf(installed("dev.a.old")))
        val breaker = manifest("dev.a.old", breaks = listOf("dev.a.target (<< 2.0)"))
        val known = { p: InstalledPackage -> if (p.id == breaker.id) breaker else null }
        val fixed = listing(manifest("dev.a.old", "1.1"))
        assertEquals(PlanProblem.UpdateFirst("old", "target"), blocked(DependencyPlan.resolve(target, listOf(fixed, target), ctx, known)).single())
        val stillBreaks = listing(manifest("dev.a.old", "1.1", breaks = listOf("dev.a.target (<< 2.0)")))
        assertEquals(PlanProblem.Conflict("target", "old"), blocked(DependencyPlan.resolve(target, listOf(stillBreaks, target), ctx, known)).single())
        assertEquals(PlanProblem.Conflict("target", "old"), blocked(DependencyPlan.resolve(target, listOf(target), ctx, known)).single())
    }

    @Test fun `a dependency that can't run on this Android blocks the plan`() {
        val base = listing(manifest("dev.a.base", minSdk = 99))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val problem = blocked(DependencyPlan.resolve(target, listOf(base, target), context(sdk = 36))).single() as PlanProblem.CannotInstall
        assertEquals(CompatReason.ANDROID_VERSION, problem.verdict.reason)
    }

    @Test fun `packages that need each other are refused`() {
        val a = listing(manifest("dev.a.one", depends = listOf("dev.a.two")))
        val b = listing(manifest("dev.a.two", depends = listOf("dev.a.one")))
        val problem = blocked(DependencyPlan.resolve(a, listOf(a, b), context())).single() as PlanProblem.Cycle
        assertEquals(listOf("dev.a.one", "dev.a.two", "dev.a.one"), problem.ids)
    }

    @Test fun `a chain longer than the cap stops`() {
        val chain = (0..DependencyPlan.MAX_DEPTH + 1).map { i ->
            listing(manifest("dev.a.p$i", depends = if (i <= DependencyPlan.MAX_DEPTH) listOf("dev.a.p${i + 1}") else emptyList()))
        }
        assertTrue(blocked(DependencyPlan.resolve(chain.first(), chain, context())).single() is PlanProblem.TooDeep)
    }

    @Test fun `a queue shares one dependency, and a target another target needs goes first`() {
        val base = listing(manifest("dev.a.base"))
        val one = listing(manifest("dev.a.one", depends = listOf("dev.a.base", "dev.a.two")))
        val two = listing(manifest("dev.a.two", depends = listOf("dev.a.base")), source = other)
        val plan = ready(DependencyPlan.resolveAll(listOf(one, two), listOf(base, one, two), context()))
        assertEquals(listOf("dev.a.base", "dev.a.two", "dev.a.one"), plan.steps.map { it.id })
        // Two was asked for, so it is not an extra, and it comes from the source it was queued from.
        assertEquals(listOf("dev.a.base"), plan.alsoInstalls.map { it.id })
        assertEquals(other, plan.steps[1].listing.sourceUrl)
    }

    @Test fun `removing what something staying needs is blocked, and naming the remover is enough to see why`() {
        val needsBase = manifest("dev.a.user", depends = listOf("dev.a.base"))
        val ctx = context(listOf(installed("dev.a.base"), installed("dev.a.user")))
        val plan = DependencyPlan.resolveAll(emptyList(), emptyList(), ctx, removing = setOf("dev.a.base")) { if (it.id == "dev.a.user") needsBase else null }
        assertEquals(PlanProblem.StillNeeded("base", "user"), blocked(plan).single())
        // Removing both together is fine.
        val both = DependencyPlan.resolveAll(emptyList(), emptyList(), ctx, removing = setOf("dev.a.base", "dev.a.user")) { if (it.id == "dev.a.user") needsBase else null }
        assertEquals(listOf("dev.a.base", "dev.a.user"), ready(both).removing.map { it.id })
    }

    @Test fun `a removal clears the way for a package that replaces it`() {
        val target = listing(manifest("dev.a.target", conflicts = listOf("dev.a.old")))
        val ctx = context(listOf(installed("dev.a.old")))
        assertTrue(blocked(DependencyPlan.resolve(target, listOf(target), ctx)).single() is PlanProblem.Conflict)
        assertEquals(listOf("dev.a.target"), ready(DependencyPlan.resolveAll(listOf(target), listOf(target), ctx, removing = setOf("dev.a.old"))).steps.map { it.id })
    }

    @Test fun `a target queued alongside its own removal of a dependency is told, not quietly given it back`() {
        val base = listing(manifest("dev.a.base"))
        val target = listing(manifest("dev.a.target", depends = listOf("dev.a.base")))
        val plan = DependencyPlan.resolveAll(listOf(target), listOf(base, target), context(listOf(installed("dev.a.base"))), removing = setOf("dev.a.base"))
        assertEquals(PlanProblem.StillNeeded("base", "target"), blocked(plan).single())
    }

    @Test fun `a dependency on the phone that a later target replaces doesn't count as met`() {
        // B needs C below 2, A needs C 2 or newer, and C 1.0 is on the phone. In either order the plan says so.
        val c2 = listing(manifest("dev.a.c", "2.0"))
        val b = listing(manifest("dev.a.b", depends = listOf("dev.a.c (<< 2.0)")))
        val a = listing(manifest("dev.a.a", depends = listOf("dev.a.c (>= 2.0)")))
        val ctx = context(listOf(installed("dev.a.c", "1.0")))
        for (order in listOf(listOf(b, a), listOf(a, b))) {
            val problems = blocked(DependencyPlan.resolveAll(order, listOf(c2, a, b), ctx))
            assertTrue("$order: $problems", PlanProblem.Conflict("b", "c 2.0") in problems)
        }
    }

    @Test fun `an update a package staying on the phone can't use is stopped and named`() {
        val pins = manifest("dev.a.user", depends = listOf("dev.a.base (<< 2.0)"))
        val update = listing(manifest("dev.a.base", "2.0"))
        val ctx = context(listOf(installed("dev.a.base", "1.0"), installed("dev.a.user")))
        val problems = blocked(DependencyPlan.resolveAll(listOf(update), listOf(update), ctx) { if (it.id == "dev.a.user") pins else null })
        assertEquals(listOf(PlanProblem.Conflict("user", "base 2.0")), problems)
    }

    @Test fun `a target the person picked is never swapped for another listing of the same id`() {
        // A from community needs X 2 or newer; the person also queued X 1.0 from another source.
        val x2 = listing(manifest("dev.a.x", "2.0"))
        val x1 = listing(manifest("dev.a.x", "1.0"), source = other)
        val a = listing(manifest("dev.a.a", depends = listOf("dev.a.x (>= 2.0)")))
        val problems = blocked(DependencyPlan.resolveAll(listOf(a, x1), listOf(x2, x1, a), context()))
        assertEquals(listOf(PlanProblem.Conflict("a", "x 1.0")), problems)
        // The same listing asked for twice is still one step, the person's own.
        val plan = ready(DependencyPlan.resolveAll(listOf(a, x2), listOf(x2, a), context()))
        assertEquals(listOf("dev.a.x", "dev.a.a"), plan.steps.map { it.id })
        assertTrue(plan.alsoInstalls.isEmpty())
    }

    @Test fun `a plan never goes past the step limit, counting the chain still being walked`() {
        // Singles planned first, then a chain of six whose links are only planned on the way back up: the limit counts them.
        fun singles(count: Int) = (0 until count).map { listing(manifest("dev.a.s$it")) }
        val chain = (0 until 6).map { i -> listing(manifest("dev.a.c$i", depends = if (i < 5) listOf("dev.a.c${i + 1}") else emptyList())) }
        val over = singles(DependencyPlan.MAX_STEPS - 4) + chain.first()
        assertEquals(listOf(PlanProblem.TooMany), blocked(DependencyPlan.resolveAll(over, over + chain, context())))
        val fits = singles(DependencyPlan.MAX_STEPS - 6) + chain.first()
        assertEquals(DependencyPlan.MAX_STEPS, ready(DependencyPlan.resolveAll(fits, fits + chain, context())).steps.size)
    }

    @Test fun `a diamond whose second branch is met by what's on the phone adds the shared dependency once`() {
        val base = listing(manifest("dev.a.base", "2.0"))
        val left = listing(manifest("dev.a.left", depends = listOf("dev.a.base (>= 2.0)")))
        val right = listing(manifest("dev.a.right", depends = listOf("dev.a.base (>= 1.0)")))
        val plan = ready(DependencyPlan.resolveAll(listOf(left, right), listOf(base, left, right), context(listOf(installed("dev.a.base", "1.0")))))
        assertEquals(listOf("dev.a.base", "dev.a.left", "dev.a.right"), plan.steps.map { it.id })
        assertEquals("1.0", plan.steps.first().replaces?.version.toString())
    }
}
