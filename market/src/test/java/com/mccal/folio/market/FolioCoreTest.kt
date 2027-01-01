package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folio as a package (0.7.0 beta 9): the running build is `com.mccal.folio` at its versionName in Debian order, so a
 * package can say `depends: com.mccal.folio (>= 0.7.0~beta.9)`, betas included.
 */
class FolioCoreTest {
    private fun v(text: String) = requireNotNull(DebVersion.parse(text))
    private fun folio(name: String) = requireNotNull(FolioCore.version(name)) { name }

    private fun manifest(
        depends: List<String>,
        kind: String = "theme",
        requires: List<String> = listOf("theme"),
        id: String = "dev.example.thing",
        version: String = "1.0.0",
    ): PackageManifest {
        fun list(xs: List<String>) = xs.joinToString(",", "[", "]") { "\"$it\"" }
        val via = if (kind == "externalApp") ""","via":[{"store":"obtainium","repoUrl":"https://github.com/example/app"}]""" else ""
        val section = if (kind == "externalApp") "apps" else "themes"
        val json = """{"format":1,"id":"$id","name":"Thing","version":"$version",
            "author":{"name":"Someone"},"minFolio":"0.7.0","section":"$section","kind":["$kind"],"permissions":[],
            "depends":${list(depends)},"requires":{"features":${list(requires)}}$via}"""
        val parsed = PackageManifest.parse(json)
        assertTrue("$parsed", parsed is ParseResult.Ok)
        return (parsed as ParseResult.Ok).value
    }

    private fun context(folio: DebVersion?, installed: List<InstalledPackage> = emptyList()) =
        CompatContext(Capability.entries.toSet(), FolioVersion(0, 7, 0), installed, { true }, folioPackage = folio)

    private fun listing(manifest: PackageManifest) = PlanListing(
        IndexPackage(manifest.id, manifest.version, "p/${manifest.id}.foliopkg", "ab".repeat(32), 100, null, manifest),
        "https://community.example/", "community.example", Source.Kind.ADDED, null,
    )

    @Test fun `a beta, a release, a hotfix, a rollback and a dev build map to Debian order`() {
        assertEquals("0.7.0~beta.9", folio("0.7.0-beta.9").text)
        assertEquals("0.7.0", folio("0.7.0").text)
        assertEquals("0.6.9.2", folio("0.6.9.2").text)
        assertEquals("0.6.9~rollback.1", folio("0.6.9-rollback.1").text)
        assertEquals("0.7.0~dev", folio("0.7.0-dev").text)
        assertEquals("0.7.0~dev", folio("0.7.0.dev").text)
        assertEquals("0.7.0~dev.3", folio("0.7.0-dev.3").text)
        assertEquals("0.7.1~beta.1", folio("0.7.1-beta.1+1425").text)
        assertNull(FolioCore.version("beta"))
        assertNull(FolioCore.version(""))
    }

    @Test fun `prereleases sort below their release, and beta numbers compare as numbers`() {
        assertTrue(folio("0.7.0-beta.8") < folio("0.7.0-beta.9"))
        assertTrue(folio("0.7.0-beta.9") < folio("0.7.0-beta.10"))
        assertTrue(folio("0.7.0-beta.10") < folio("0.7.0"))
        assertTrue(folio("0.7.0-dev") < folio("0.7.0"))
        assertTrue(folio("0.6.9-rollback.1") < folio("0.6.9"))
        assertTrue(folio("0.6.9.2") < folio("0.7.0-beta.1"))
    }

    @Test fun `a version reads the way a person says it`() {
        assertEquals("0.7.0 beta 9", FolioCore.display(v("0.7.0~beta.9")))
        assertEquals("0.7.0 beta 9", FolioCore.display(v("0.7.0~beta9")))
        assertEquals("0.7.0 dev", FolioCore.display(v("0.7.0~dev")))
        assertEquals("0.7.0", FolioCore.display(v("0.7.0")))
    }

    @Test fun `a met Folio dependency passes, and an unmet one needs a newer Folio, not a package`() {
        val needs = manifest(listOf("com.mccal.folio (>= 0.7.0~beta.9)"))
        val met = PackageCompatibility.check(needs, context(folio("0.7.0-beta.9")))
        assertEquals(CompatState.OK, met.filterIsInstance<CompatCheck.FolioNeeds>().single().state)
        assertTrue("never a package to install first", met.none { it is CompatCheck.Needs })
        assertEquals(CompatVerdict.Works, PackageCompatibility.verdict(met))
        assertEquals(CompatVerdict.Works, PackageCompatibility.verdict(needs, context(folio("0.7.0"))))

        for (older in listOf("0.7.0-beta.8", "0.6.9.2", "0.6.9-dev", "0.7.0-beta.8-rollback.1")) {
            val verdict = PackageCompatibility.verdict(needs, context(folio(older)))
            assertTrue("$older: $verdict", verdict is CompatVerdict.CannotInstall)
            assertEquals(CompatReason.NEEDS_NEWER_FOLIO, (verdict as CompatVerdict.CannotInstall).reason)
            assertTrue(verdict.stopsGet)
        }
        // A build whose version couldn't be read meets nothing.
        assertTrue(PackageCompatibility.verdict(needs, context(null)) is CompatVerdict.CannotInstall)
        // A package built into Folio ships with the build it runs on.
        assertEquals(CompatVerdict.Works, PackageCompatibility.verdict(needs, context(folio("0.7.0-beta.8")), builtIn = true))
        assertEquals("0.7.0 beta 9", FolioCore.display(FolioCore.floor(needs.depends)!!))
    }

    @Test fun `an installed package that claims Folio's id does not meet the dependency`() {
        val needs = manifest(listOf("com.mccal.folio (>= 0.7.0~beta.9)"))
        val impostor = InstalledPackage("com.mccal.folio", v("9.0.0"), "Folio", InstalledPackage.Origin.FILE, null, 0, emptyList())
        assertTrue(PackageCompatibility.verdict(needs, context(folio("0.7.0-beta.8"), listOf(impostor))) is CompatVerdict.CannotInstall)
    }

    @Test fun `an app of its own can depend on Folio and require the Home picture link`() {
        val app = manifest(listOf("com.mccal.folio (>= 0.7.0~beta.9)"), kind = "externalApp", requires = listOf("link.homeSnapshot"))
        assertTrue(PackageKind.EXTERNAL_APP in app.kinds)
        assertEquals(CompatVerdict.Works, PackageCompatibility.verdict(app, context(folio("0.7.0-beta.9"))))
        assertTrue(PackageCompatibility.verdict(app, context(folio("0.7.0-beta.8"))).stopsGet)
        // A Folio without the link says it needs a newer one, too.
        val noLink = CompatContext(
            Capability.entries.toSet() - Capability.LINK_HOME_SNAPSHOT, FolioVersion(0, 7, 0), emptyList(), { true },
            folioPackage = folio("0.7.0-beta.9"),
        )
        assertEquals(CompatReason.MISSING_CAPABILITY, (PackageCompatibility.verdict(app, noLink) as CompatVerdict.CannotInstall).reason)
    }

    @Test fun `the planner never looks for a listing of Folio, even one a source offers`() {
        val needs = manifest(listOf("com.mccal.folio (>= 0.7.0~beta.9)"))
        val target = listing(needs)
        val offered = listing(manifest(emptyList(), id = "com.mccal.folio", version = "9.0.0"))

        val met = DependencyPlan.resolve(target, listOf(target, offered), context(folio("0.7.0-beta.9")))
        assertTrue("$met", met is DependencyPlan.Ready)
        assertEquals(listOf(needs.id), (met as DependencyPlan.Ready).steps.map { it.id })

        val unmet = DependencyPlan.resolve(target, listOf(target, offered), context(folio("0.7.0-beta.8")))
        assertTrue("$unmet", unmet is DependencyPlan.Blocked)
        val problem = (unmet as DependencyPlan.Blocked).problems.single()
        assertTrue("$problem", problem is PlanProblem.CannotInstall)
        assertEquals(CompatReason.NEEDS_NEWER_FOLIO, (problem as PlanProblem.CannotInstall).verdict.reason)
    }
}
