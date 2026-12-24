package com.mccal.folio

import android.media.AudioAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When StandBy comes on by itself, and how it looks on its first frame. */
class StandByStartTest {
    @Test fun `a playing video holds StandBy back`() {
        assertTrue(standByVideoPlaying(musicActive = true, contentTypes = listOf(AudioAttributes.CONTENT_TYPE_MOVIE)))
        assertTrue("music beside a video", standByVideoPlaying(true, listOf(AudioAttributes.CONTENT_TYPE_MUSIC, AudioAttributes.CONTENT_TYPE_MOVIE)))
    }

    @Test fun `music alone still lets StandBy come on, since it shows Now Playing`() {
        assertFalse(standByVideoPlaying(true, listOf(AudioAttributes.CONTENT_TYPE_MUSIC)))
        assertFalse("podcast", standByVideoPlaying(true, listOf(AudioAttributes.CONTENT_TYPE_SPEECH)))
        assertFalse("untagged player", standByVideoPlaying(true, listOf(AudioAttributes.CONTENT_TYPE_UNKNOWN)))
        assertFalse("nothing", standByVideoPlaying(false, emptyList()))
    }

    // A paused video player can stay listed; with nothing playing it must not keep StandBy away.
    @Test fun `a paused video does not hold StandBy back`() {
        assertFalse(standByVideoPlaying(musicActive = false, contentTypes = listOf(AudioAttributes.CONTENT_TYPE_MOVIE)))
    }

    @Test fun `a dark reading starts StandBy at night even when the schedule says day`() {
        assertTrue(roomLightStartsNight(lastLux = 0f, ageMs = 0L, scheduleNight = false))
        assertTrue(roomLightStartsNight(RoomLightTracker.ENTER_DARK_LUX, 60_000L, scheduleNight = false))
    }

    @Test fun `a bright reading starts StandBy by day even when the schedule says night`() {
        assertFalse(roomLightStartsNight(lastLux = 300f, ageMs = 0L, scheduleNight = true))
        assertFalse(roomLightStartsNight(RoomLightTracker.EXIT_DARK_LUX, 0L, scheduleNight = true))
    }

    @Test fun `no reading, an old one or one in between keeps the schedule`() {
        for (schedule in listOf(true, false)) {
            val opposite = if (schedule) 300f else 0f
            assertEquals(schedule, roomLightStartsNight(null, 0L, schedule))
            assertEquals(schedule, roomLightStartsNight(Float.NaN, 0L, schedule))
            assertEquals("deadband", schedule, roomLightStartsNight(5f, 0L, schedule))
            assertEquals("too old", schedule, roomLightStartsNight(opposite, ROOM_LIGHT_START_MAX_AGE_MS + 1, schedule))
            assertEquals("clock went back", schedule, roomLightStartsNight(opposite, -1L, schedule))
        }
    }
}
