package com.mccal.folio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether a package uses Shizuku or root, in its author's words. */
class PackageSystemAccessTest {
    private fun parse(extra: String) = PackageManifest.parse(
        """{"format":1,"id":"dev.maya.thing","name":"Thing","version":"1.0","author":{"name":"Maya"},"minFolio":"0.7.0",
            "section":"tweaks","kind":["tweakBundle"],"permissions":[]$extra}""",
    )

    private fun access(extra: String) = (parse(extra) as ParseResult.Ok).value.systemAccess

    @Test fun `a package that says nothing uses neither`() {
        assertEquals(emptySet<AccessTool>(), access("").all)
    }

    @Test fun `what it needs and what it can use are told apart`() {
        val both = access(""", "systemAccess":{"needs":["shizuku"],"supports":["root"]}""")
        assertEquals(setOf(AccessTool.SHIZUKU), both.needs)
        assertEquals(setOf(AccessTool.ROOT), both.supports)
    }

    @Test fun `something it needs is not listed again as something it can use`() {
        assertEquals(setOf(AccessTool.ROOT), access(""", "systemAccess":{"needs":["shizuku"],"supports":["shizuku","root"]}""").supports)
    }

    @Test fun `a tool from a later Folio is skipped, and the package still installs`() {
        assertEquals(setOf(AccessTool.ROOT), access(""", "systemAccess":{"needs":["root","dhizuku"]}""").all)
        assertEquals(emptySet<AccessTool>(), access(""", "systemAccess":{"supports":["dhizuku"]}""").all)
    }

    @Test fun `an empty list is an error, as for screens`() {
        assertTrue(parse(""", "systemAccess":{"needs":[]}""") is ParseResult.Invalid)
    }
}
