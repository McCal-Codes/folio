package com.mccal.folio

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The color taken from album art follows the song: it used to stay on the first album for as long as the card was up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumAccentTest {
    @get:Rule val compose = createComposeRule()

    private fun cover(color: Int) = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    /** Waits with the main loop running: waitUntil alone only moves the clock here, so a changed cover is never drawn. */
    private fun until(done: () -> Boolean) = compose.waitUntil(5_000) { compose.waitForIdle(); done() }

    @Test fun `the next album's color replaces the last one, and a gray cover clears it`() {
        var art by mutableStateOf(cover(0xFFC62828.toInt()))
        var accent: Color? = null
        compose.setContent { accent = rememberAccent(art) }
        until { accent.let { it != null && it.red > it.blue } }
        compose.runOnIdle { art = cover(0xFF1565C0.toInt()) }
        until { accent.let { it != null && it.blue > it.red } }
        compose.runOnIdle { art = cover(0xFF808080.toInt()) }
        until { accent == null }
    }
}
