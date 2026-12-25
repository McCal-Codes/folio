package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setup pages size their top from the room they have, so the choices stay on screen on short and wide screens. */
class SetupRoomTest {
    @Test fun `a tall phone page keeps the full look`() {
        assertEquals(SetupRoom.TALL, setupRoom(widthDp = 360f, heightDp = 640f, hasContent = true))
    }

    @Test fun `a sideways phone puts the question beside its choices`() {
        assertEquals(SetupRoom.SIDE, setupRoom(widthDp = 830f, heightDp = 220f, hasContent = true))
    }

    @Test fun `a cover screen drops the symbol so the title and choices show`() {
        assertEquals(SetupRoom.TINY, setupRoom(widthDp = 310f, heightDp = 190f, hasContent = true))
    }

    @Test fun `a page with nothing under the title keeps a smaller symbol where it fits`() {
        assertEquals(SetupRoom.SHORT, setupRoom(widthDp = 830f, heightDp = 220f, hasContent = false))
    }

    @Test fun `each smaller look is shorter than the one before`() {
        assertTrue(setupHeadDp(SetupRoom.TALL) > setupHeadDp(SetupRoom.SHORT))
        assertTrue(setupHeadDp(SetupRoom.SHORT) > setupHeadDp(SetupRoom.TINY))
    }
}
