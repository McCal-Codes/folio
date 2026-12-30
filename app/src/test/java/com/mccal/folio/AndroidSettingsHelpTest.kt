package com.mccal.folio

import android.content.Context
import android.content.pm.PackageInstaller
import android.provider.Settings
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android's own settings that Folio explains: restricted settings for a copy installed from a file, and Don't keep activities. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidSettingsHelpTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `restricted settings apply only to a copy installed from a file, on Android 13 and later`() {
        assertTrue(AndroidSettingsHelp.restrictedSettingsApply(33, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE))
        assertTrue(AndroidSettingsHelp.restrictedSettingsApply(36, PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE))
        assertFalse(AndroidSettingsHelp.restrictedSettingsApply(32, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE))
        assertFalse(AndroidSettingsHelp.restrictedSettingsApply(34, PackageInstaller.PACKAGE_SOURCE_STORE))
        assertFalse(AndroidSettingsHelp.restrictedSettingsApply(34, PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED))
        assertFalse(AndroidSettingsHelp.restrictedSettingsApply(34, null))
    }

    @Test fun `usage access counts as restricted only from Android 15`() {
        assertFalse(AndroidSettingsHelp.usageAccessRestricted(34))
        assertTrue(AndroidSettingsHelp.usageAccessRestricted(35))
    }

    @Test fun `reading how Folio was installed never throws, and a copy with no file install is not flagged`() {
        assertFalse(AndroidSettingsHelp.restrictedSettingsApply(context))
    }

    @Test fun `Don't keep activities is read from Android's global setting`() {
        assertFalse(AndroidSettingsHelp.dontKeepActivities(context))
        Settings.Global.putInt(context.contentResolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 1)
        assertTrue(AndroidSettingsHelp.dontKeepActivities(context))
        Settings.Global.putInt(context.contentResolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 0)
        assertFalse(AndroidSettingsHelp.dontKeepActivities(context))
    }

    @Test fun `while it's on, setup lists turning it off as a required step`() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 1)
        var steps = emptyList<SetupStep>()
        compose.setContent { steps = rememberSetupSteps(isDefaultHome = true, onMakeDefault = {}, onShadeSetup = {}) }
        compose.waitForIdle()
        val step = steps.single { it.title == context.getString(R.string.turn_off_dont_keep_activities) }
        assertTrue(step.required)
        assertFalse(step.done)
    }

    @Test fun `while it's off, setup has no step for it`() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 0)
        var steps = emptyList<SetupStep>()
        compose.setContent { steps = rememberSetupSteps(isDefaultHome = true, onMakeDefault = {}, onShadeSetup = {}) }
        compose.waitForIdle()
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.none { it.title == context.getString(R.string.turn_off_dont_keep_activities) })
    }
}
