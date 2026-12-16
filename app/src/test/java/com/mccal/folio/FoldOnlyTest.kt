package com.mccal.folio

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Settings offers on a phone that folds, one that doesn't, and a tablet (FoldOnly.kt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp")
class FoldOnlyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun rows() = availableSettingsEntries(context).map { it.first }
    private fun hinge() = shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE, true)
    private val foldRows = listOf(R.string.fold_animation, R.string.reset_fold_timing, R.string.standby2_tent_light, R.string.standby_standing_as_a_tent, R.string.fold_motion_ripple)

    @Test fun aPhoneThatDoesNotFoldIsOfferedNothingThatNeedsAFold() {
        assertEquals(emptyList<Int>(), rows().filter { it in foldRows || it == R.string.unfolded_seamless_spacing })
        assertFalse(visibleTweaks(context).any { it.id == DUET_ID })
        assertTrue("StandBy on the charger needs no fold", R.string.standby in rows())
        assertEquals(R.string.standby, CustomizationPage.FOLD.titleOn(phoneFolds(context)))
        assertEquals(R.string.standby, settingsBackLabel(CustomizationPage.FOLD_TWEAK, columns = 1, phoneFolds(context)))
    }

    @Test fun aFoldIsOfferedAllOfIt() {
        hinge()
        assertEquals(foldRows.toSet() + R.string.unfolded_seamless_spacing, rows().filter { it in foldRows || it == R.string.unfolded_seamless_spacing }.toSet())
        assertTrue(visibleTweaks(context).any { it.id == DUET_ID })
        assertEquals(R.string.fold_displays, CustomizationPage.FOLD.titleOn(phoneFolds(context)))
    }

    @Test fun aPhoneSeenUnfoldingCountsWithoutTheSensor() {
        assertFalse(phoneFolds(context))
        context.getSharedPreferences("folio", 0).edit().putFloat("fold_open_ms", 480f).commit()
        assertTrue(phoneFolds(context) && hasInnerScreen(context))
        assertTrue(R.string.fold_animation in rows())
        assertFalse("StandBy can't see a tent without the hinge's angle", R.string.standby2_tent_light in rows())
    }

    @Test fun aFlipHasNoInnerLayout() {
        hinge()
        FlipPhone.learned(context)
        assertTrue(phoneFolds(context))
        assertFalse(hasInnerScreen(context))
    }

    @Test @Config(qualifiers = "w900dp-h1200dp") fun aTabletKeepsTheWideLayoutsSettings() {
        assertFalse(phoneFolds(context))
        assertTrue(R.string.unfolded_seamless_spacing in rows())
        assertFalse(R.string.reset_fold_timing in rows())
    }
}
