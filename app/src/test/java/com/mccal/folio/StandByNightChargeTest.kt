package com.mccal.folio

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Beta 9 QA: with the night face up, plugging in the charger swept a blue-gray background in behind it and out again.
 * The owner is epileptic (WCAG 2.3.1): a charger going in must not change the night face's brightness or background.
 */
class StandByNightChargeTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "CHANGELOG.md").exists() }
    private val nightRed = Color(0xFF8A1C1C)

    @Test fun `at night the vitals card keeps its color when the charger goes in`() {
        assertEquals(nightRed, standByVitalsTint(charging = false, night = true, accent = nightRed, idle = FolioColors.RedLight))
        assertEquals(nightRed, standByVitalsTint(charging = true, night = true, accent = nightRed, idle = FolioColors.RedLight))
    }

    @Test fun `by day a charger still turns it green`() {
        assertEquals(FolioColors.GreenLight, standByVitalsTint(charging = true, night = false, accent = nightRed, idle = FolioColors.RedLight))
        assertEquals(FolioColors.RedLight, standByVitalsTint(charging = false, night = false, accent = nightRed, idle = FolioColors.RedLight))
    }

    @Test fun `StandBy's windows are black behind it, never the theme's blue-gray`() {
        val theme = File(root, "app/src/main/res/values/styles.xml").readText()
        val standBy = File(root, "app/src/main/java/com/mccal/folio/StandBy.kt").readText()
        val saver = File(root, "app/src/main/java/com/mccal/folio/StandByScreenSaver.kt").readText()
        val black = "setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))"
        assertTrue("the overlay blacks out Home's window while it is up", "if (active) window?.$black" in standBy)
        assertTrue("the screen saver's window is black", "window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))" in saver)
        // Why: the app theme's window background is the blue-gray QA saw.
        assertTrue("#567587" in theme)
    }
}
