package com.mccal.folio

import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dim Folio gives its wallpaper copy, so the copy is as dark as the real wallpaper the system has dimmed (PhoneWallpaperCopy.kt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WallpaperDimTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun samsungDimsWallpaper(on: Boolean) { Settings.System.putInt(context.contentResolver, SAMSUNG_DARK_WALLPAPER_KEY, if (on) 1 else 0) }

    @Test @Config(qualifiers = "notnight") fun `in Light mode the copy is left as it is, whatever the setting says`() {
        samsungDimsWallpaper(true)
        assertEquals(0f, wallpaperSystemDim(context), 0f)
    }

    @Test @Config(qualifiers = "night") fun `in Dark mode the copy is dimmed only where the system dims the wallpaper`() {
        samsungDimsWallpaper(false)
        assertEquals("a phone that leaves the wallpaper alone", 0f, wallpaperSystemDim(context), 0f)
        samsungDimsWallpaper(true)
        assertEquals(SAMSUNG_DARK_WALLPAPER_DIM, wallpaperSystemDim(context), 0f)
    }
}
