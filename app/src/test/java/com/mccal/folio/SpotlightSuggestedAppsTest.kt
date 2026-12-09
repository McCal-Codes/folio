package com.mccal.folio

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The order Spotlight fills its suggestions in while nothing is typed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpotlightSuggestedAppsTest {
    private val icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private fun app(id: String) = AppEntry("com.example.$id/.Main", id, icon)
    private val apps = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j").map(::app)
    private val byId = apps.associateBy { it.id }
    private fun id(name: String) = "com.example.$name/.Main"

    @Test
    fun `the ranking comes first, then the most used, the recent and the dock, each app once`() {
        val shown = suggestedApps(
            timely = listOf(app("c")),
            frecency = mapOf(id("a") to 1.0, id("b") to 3.0, id("c") to 2.0),
            recentIds = listOf(id("d"), id("a")),
            dock = listOf(id("e"), null, id("b")),
            byId = byId,
        )
        assertEquals(listOf("c", "b", "a", "d", "e"), shown.map { it.label })
    }

    @Test
    fun `apps that are hidden or gone are left out`() {
        val shown = suggestedApps(emptyList(), mapOf("gone" to 9.0), listOf("hidden", id("a")), listOf("missing"), byId)
        assertEquals(listOf("a"), shown.map { it.label })
    }

    @Test
    fun `no more than the limit`() {
        val shown = suggestedApps(emptyList(), emptyMap(), apps.map { it.id }, emptyList(), byId)
        assertEquals(8, shown.size)
        assertEquals(apps.take(8), shown)
    }
}
