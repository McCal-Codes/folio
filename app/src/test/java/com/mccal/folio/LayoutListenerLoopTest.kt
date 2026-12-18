package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A layout listener stores what it read, never a counter. A counter bumped on every layout (read while composing) makes each rebuild
 * ask for another layout and so another rebuild: on a folded Galaxy Z Fold with the island on, Home redrew 60 times a second with
 * nothing moving (found with Folio Dev's COMPOSE_TRACE, 17 Dec 2026).
 */
class LayoutListenerLoopTest {
    private val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "CHANGELOG.md").exists() }

    @Test fun `no layout listener bumps a counter`() {
        val counter = Regex("""OnGlobalLayoutListener\s*\{\s*\w+(\+\+|\s*\+=\s*1)\s*}""")
        val hits = java.io.File(root, "app/src/main/java/com/mccal/folio").listFiles { f -> f.extension == "kt" }!!.flatMap { file ->
            counter.findAll(file.readText()).map { "${file.name}: ${it.value}" }.toList()
        }
        assertEquals(emptyList<String>(), hits)
    }
}
