package com.mccal.folio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which photo each screen shows, and that a backup carries the cover photo without changing what it did before. */
class PhotoPerScreenTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
    private val jpegCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 9, 8, 7)
    private val empty = LauncherState(loading = false)

    @Test fun `with the switch off every screen shows the main photo, whatever else is saved`() {
        for (onCover in listOf(false, true)) for (coverExists in listOf(false, true)) {
            assertEquals(PhotoSlot.MAIN, photoSlotToShow(separate = false, onCover = onCover, coverExists = coverExists))
            assertEquals(PhotoSlot.MAIN, photoSlotToWrite(separate = false, onCover = onCover, mainExists = true))
        }
    }

    @Test fun `the inner screen always shows the main photo`() {
        assertEquals(PhotoSlot.MAIN, photoSlotToShow(separate = true, onCover = false, coverExists = true))
        assertEquals(PhotoSlot.MAIN, photoSlotToWrite(separate = true, onCover = false, mainExists = true))
    }

    @Test fun `the cover shows its own photo once it has one`() {
        assertEquals(PhotoSlot.COVER, photoSlotToShow(separate = true, onCover = true, coverExists = true))
    }

    @Test fun `a cover with no photo of its own falls back to the main one`() {
        assertEquals(PhotoSlot.MAIN, photoSlotToShow(separate = true, onCover = true, coverExists = false))
    }

    @Test fun `choosing a photo on the cover writes the cover photo, and only with the switch on`() {
        assertEquals(PhotoSlot.COVER, photoSlotToWrite(separate = true, onCover = true, mainExists = true))
        assertEquals(PhotoSlot.MAIN, photoSlotToWrite(separate = false, onCover = true, mainExists = true))
        assertEquals(PhotoSlot.MAIN, photoSlotToWrite(separate = true, onCover = false, mainExists = true))
    }

    @Test fun `the first photo is the main one even when picked on the cover, so the unfolded screen is never left empty`() {
        assertEquals(PhotoSlot.MAIN, photoSlotToWrite(separate = true, onCover = true, mainExists = false))
    }

    @Test fun `the switch is a backed-up wallpaper setting and nothing else new is`() {
        assertEquals("b", SetupPrefs.typeOf(SetupPrefs.BACKGROUND, PHOTO_COVER_SEPARATE))
        assertNull(SetupPrefs.typeOf(SetupPrefs.BACKGROUND, PHOTO_ID_COVER))
        assertNull(SetupPrefs.typeOf(SetupPrefs.BACKGROUND, "photoId"))
    }

    @Test fun `both photos and the switch round trip`() {
        val prefs = mapOf(SetupPrefs.BACKGROUND to mapOf(PHOTO_COVER_SEPARATE to true))
        val raw = encodeSetup(empty, prefs, BackgroundChoice.PHOTO, jpeg, emptyList(), jpegCover)
        val section = decodeSetup(JSONObject(raw.toString()))
        assertTrue(jpeg.contentEquals(section.photo))
        assertTrue(jpegCover.contentEquals(section.photoCover))
        assertEquals(mapOf(PHOTO_COVER_SEPARATE to true), section.prefs[SetupPrefs.BACKGROUND])
    }

    @Test fun `a backup with no cover photo is what it was before the field existed`() {
        val raw = encodeSetup(empty, emptyMap(), BackgroundChoice.PHOTO, jpeg, emptyList())
        assertFalse(raw.has("photoCover"))
        assertEquals(SETUP_BACKUP_VERSION, raw.getInt("version"))
        val section = decodeSetup(JSONObject(raw.toString()))
        assertNull(section.photoCover)
        assertTrue(jpeg.contentEquals(section.photo))
        assertNull(section.prefs[SetupPrefs.BACKGROUND]?.get(PHOTO_COVER_SEPARATE))
    }

    @Test fun `a cover photo must be a JPEG too`() {
        val raw = encodeSetup(empty, emptyMap(), BackgroundChoice.PHOTO, jpeg, emptyList(), jpegCover)
        raw.put("photoCover", java.util.Base64.getEncoder().encodeToString("not a picture".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { decodeSetup(JSONObject(raw.toString())) }
    }

    @Test fun `a restore journal remembers the cover photo, and an older one reads as having none`() {
        val journal = RestoreJournal(emptyMap(), "photo", true, "photo-7", null, hadCoverPhoto = true, coverPhotoId = "cover-3")
        val read = decodeRestoreJournal(JSONObject(encodeRestoreJournal(journal).toString()))
        assertTrue(read.hadCoverPhoto)
        assertEquals("cover-3", read.coverPhotoId)
        val older = JSONObject(encodeRestoreJournal(RestoreJournal(emptyMap(), "photo", true, "photo-7", null)).toString())
        assertFalse(older.has("hadCoverPhoto"))
        assertFalse(decodeRestoreJournal(older).hadCoverPhoto)
        assertNull(decodeRestoreJournal(older).coverPhotoId)
    }
}
