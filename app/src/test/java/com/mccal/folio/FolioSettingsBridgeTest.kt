package com.mccal.folio

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolioSettingsBridgeTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun `with Home not loaded there is no live state and the saved state answers`() {
        FolioSettingsBridge.liveModel = null
        context.getSharedPreferences(SettingKeys.PREFS, 0).edit().putString(SettingKeys.STATE, "{\"reduceMotion\":true}").commit()
        assertNull(FolioSettingsBridge.liveState())
        assertTrue(FolioSettingsBridge.reduceMotion(context))
    }

    @Test fun `nothing saved reads as off`() {
        FolioSettingsBridge.liveModel = null
        context.getSharedPreferences(SettingKeys.PREFS, 0).edit().clear().commit()
        assertFalse(FolioSettingsBridge.reduceMotion(context))
    }
}
