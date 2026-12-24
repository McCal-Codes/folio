package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which phones a package is for: what its author says, or what the package itself shows when they don't. */
class PackageDevicesTest {
    private val both = setOf(Device.FOLDABLE, Device.PHONE)

    private fun parse(extra: String, permissions: String = "[]") = PackageManifest.parse(
        """{"format":1,"id":"dev.maya.thing","name":"Thing","version":"1.0","author":{"name":"Maya"},"minFolio":"0.7.0",
            "section":"tweaks","kind":["tweakBundle"],"permissions":$permissions$extra}""",
    )

    private fun devices(extra: String = "", permissions: String = "[]") = (parse(extra, permissions) as ParseResult.Ok).value.devices

    @Test fun `a package that says nothing works on any phone`() {
        assertEquals(both, devices())
        assertEquals(both, devices(""", "screens":["cover","inner"]"""))
    }

    @Test fun `one that needs the fold is for foldables, said or not`() {
        assertEquals(setOf(Device.FOLDABLE), devices(""", "requires":{"features":["tweaks.foldTransition"]}"""))
        assertEquals(setOf(Device.FOLDABLE), devices(""", "screens":["inner"]"""))
        assertEquals(setOf(Device.FOLDABLE), devices(permissions = """["fold.state"]"""))
    }

    @Test fun `what the author says wins`() {
        assertEquals(setOf(Device.FOLDABLE), devices(""", "devices":["foldable"]"""))
        assertEquals(both, devices(""", "devices":["foldable","phone"],"requires":{"features":["tweaks.foldTransition"]}"""))
    }

    @Test fun `a kind of phone from a later Folio is skipped, and the package still installs`() {
        assertEquals(setOf(Device.PHONE), devices(""", "devices":["phone","tablet"]"""))
        assertEquals(both, devices(""", "devices":["tablet"]"""))
    }

    @Test fun `an empty list is an error, as for screens`() {
        assertTrue(parse(""", "devices":[]""") is ParseResult.Invalid)
    }
}
