package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * After two refusals Android stops showing its permission dialog, and a bare RequestPermission launcher then does
 * nothing when tapped. [rememberPermissionAsker] opens Folio's page in Android Settings instead, so new prompts use it.
 * The places listed here ask in their own way and already handle that case; a new one fails this test.
 */
class PermissionAskerGuardTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val raw = Regex("""ActivityResultContracts\.RequestPermission\(\)""")
    private val allowed = mapOf(
        "FolioEmptyState.kt" to 1, // rememberPermissionAsker itself
        "AirPodsBleCard.kt" to 1, // opens Settings after "Don't allow" twice
        "WeatherWidget.kt" to 1, // opens Settings after "Don't allow" twice
        "MainActivity.kt" to 1, // the appearance location ask, registered on the activity
    )

    @Test fun `permission prompts go through rememberPermissionAsker`() {
        val found = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath && "/build/" !in it.invariantSeparatorsPath }
            .associate { it.name to raw.findAll(it.readText()).count() }
            .filterValues { it > 0 }
        assertEquals("Use rememberPermissionAsker for a new permission prompt (or list it here with why)", allowed, found)
    }
}
