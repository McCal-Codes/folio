package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageVersionsTest {
    private fun v(text: String) = requireNotNull(DebVersion.parse(text))
    private fun head(betas: Boolean, vararg versions: String) = PackageVersions.head(versions.toList(), betas) { v(it) }

    @Test fun `a beta is only a beta when its version says so`() {
        assertTrue(PackageVersions.isBeta(v("1.1~beta1")))
        assertFalse(PackageVersions.isBeta(v("1.1")))
        assertTrue("a beta sorts below its release", v("1.1~beta1") < v("1.1"))
    }

    @Test fun `the listing in a list is the newest, with betas only when asked for`() {
        assertEquals("1.0", head(false, "1.1~beta1", "1.0", "0.9"))
        assertEquals("1.1~beta1", head(true, "1.1~beta1", "1.0", "0.9"))
        assertEquals("1.1", head(true, "1.1~beta1", "1.1", "1.0"))
        assertEquals("a package with only betas is still listed", "1.0~beta2", head(false, "1.0~beta1", "1.0~beta2"))
        assertNull(head(false))
    }

    @Test fun `an update is newer, not a beta unless asked for, and newer than a version gone back from`() {
        val installed = v("1.0")
        assertTrue(PackageVersions.offered(v("1.1"), installed, betas = false, wentBackFrom = null))
        assertFalse("not newer", PackageVersions.offered(v("1.0"), installed, false, null))
        assertFalse("older", PackageVersions.offered(v("0.9"), installed, true, null))
        assertFalse("a beta, betas off", PackageVersions.offered(v("1.1~beta1"), installed, false, null))
        assertTrue("a beta, betas on", PackageVersions.offered(v("1.1~beta1"), installed, true, null))
        assertFalse("nothing installed, nothing to update", PackageVersions.offered(v("1.1"), null, true, null))
    }

    @Test fun `the version gone back from is not offered again until a newer one exists`() {
        val installed = v("1.0.1")
        val from = v("1.1")
        assertFalse(PackageVersions.offered(v("1.1"), installed, false, from))
        assertFalse("nor anything between", PackageVersions.offered(v("1.0.2"), installed, false, from))
        assertTrue(PackageVersions.offered(v("1.2"), installed, false, from))
    }

    @Test fun `turning betas off offers nothing older, so it never downgrades`() {
        // A tester on a beta is offered the release by an ordinary update; a beta newer than the release stays hidden.
        assertTrue(PackageVersions.offered(v("1.1"), v("1.1~beta2"), betas = false, wentBackFrom = null))
        assertFalse(PackageVersions.offered(v("1.1~beta1"), v("1.1~beta2"), betas = false, wentBackFrom = null))
        assertFalse(PackageVersions.offered(v("1.2~beta1"), v("1.1"), betas = false, wentBackFrom = null))
    }

    /** A trailing "!" marks a version that cannot be installed here. */
    private fun listed(vararg versions: String) = versions.map { PackageVersions.Listed(v(it.removeSuffix("!")), !it.endsWith("!")) }

    @Test fun `the Versions list marks Newest and Installed and offers Go back on older ones`() {
        val rows = PackageVersions.rows(listed("1.0.1", "1.1", "1.0.2"), v("1.0.2"), betas = false)
        assertEquals(listOf("1.1", "1.0.2", "1.0.1"), rows.map { it.version.text })
        assertEquals(listOf(true, false, false), rows.map { it.newest })
        assertEquals(listOf(false, true, false), rows.map { it.installed })
        assertEquals(listOf(false, false, true), rows.map { it.goBack })
        assertEquals("a version left behind can be had again", listOf(true, false, false), rows.map { it.update })
    }

    @Test fun `a version that cannot be installed here has no Go back, and betas show only when on`() {
        val rows = PackageVersions.rows(listed("1.0", "0.9!", "1.1~beta1"), v("1.0"), betas = false)
        assertEquals(listOf("1.0", "0.9"), rows.map { it.version.text })
        assertFalse(rows.single { it.version == v("0.9") }.goBack)
        val withBetas = PackageVersions.rows(listed("1.0", "1.1~beta1"), v("1.0"), betas = true)
        assertEquals(listOf("1.1~beta1", "1.0"), withBetas.map { it.version.text })
        assertTrue(withBetas.first().beta && withBetas.first().newest)
        assertEquals("an installed beta stays in the list with betas off", 1, PackageVersions.rows(listed("1.1~beta1"), v("1.1~beta1"), false).size)
    }

    @Test fun `nothing is installed, no Go back anywhere, and a repeated version is one row`() {
        assertTrue(PackageVersions.rows(listed("1.0", "0.9"), null, false).none { it.goBack || it.installed })
        assertEquals(1, PackageVersions.rows(listed("1.0", "1.0"), null, false).size)
    }

    @Test fun `settings are kept only where an update moves them in place`() {
        assertTrue(PackageVersions.settingsKept(setOf(PackageKind.TWEAK_BUNDLE)))
        assertTrue(PackageVersions.settingsKept(setOf(PackageKind.PAGE_EFFECT)))
        assertFalse(PackageVersions.settingsKept(setOf(PackageKind.THEME)))
        assertFalse(PackageVersions.settingsKept(setOf(PackageKind.WALLPAPER, PackageKind.LAYOUT_PRESET)))
    }
}
