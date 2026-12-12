package com.mccal.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Afterglow's Now Playing card takes the album's color, visibly, and keeps white words readable on it. */
class MediaCardColorTest {
    private val clearTile = Color(1f, 1f, 1f, .14f)

    @Test fun `no artwork color leaves the tile as it is`() {
        assertEquals(clearTile, mediaCardColor(clearTile, null))
    }

    @Test fun `a see-through tile becomes the album's color, not a hint of it`() {
        val card = mediaCardColor(clearTile, Color(0xFFE8553B))
        assertTrue("alpha ${card.alpha}", card.alpha >= MEDIA_TINT_ALPHA)
        assertTrue("still reads as red: $card", card.red > card.green * 1.5f && card.red > card.blue * 1.5f)
    }

    @Test fun `white words stay readable on any artwork, over the brightest wallpaper`() {
        // The card is see-through, so what counts is the color on screen: the card over white, not the card alone.
        for (accent in listOf(Color(0xFFFFE14D), Color(0xFFFFD1DC), Color.White, Color(0xFF9BE7FF), Color.Green, Color.Red, Color(0xFF1565C0))) {
            val shown = mediaCardColor(clearTile, accent).compositeOver(Color.White)
            assertTrue("$accent gives ${whiteContrast(shown)}:1", whiteContrast(shown) >= 4.5f)
        }
    }

    @Test fun `dark artwork keeps its color as it is`() {
        val navy = Color(0xFF1B2A6B)
        assertEquals(navy.copy(alpha = MEDIA_TINT_ALPHA), mediaCardColor(clearTile, navy))
    }

    @Test fun `a tile that is already more solid keeps its alpha`() {
        assertEquals(1f, mediaCardColor(Color(.2f, .2f, .2f, 1f), Color(0xFFE8553B)).alpha)
    }
}
