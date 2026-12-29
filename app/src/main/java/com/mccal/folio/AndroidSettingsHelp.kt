package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Android's own settings that change how well Folio works. Folio only reads them, says what they do and opens the right
 * Settings screen: it never changes one itself (the owner's choice, 29 Dec 2026). iDroid's setup guide gave the idea, with
 * its step for Android's child-process limit.
 */
internal object AndroidSettingsHelp {
    /**
     * Android 13 and later hold back notification access and accessibility (Android 15 adds usage access and a few more) from
     * an app installed from a downloaded or local file, until the person allows restricted settings in the app's App info.
     * An app can't read that choice, so this only says the install is the kind Android restricts.
     */
    fun restrictedSettingsApply(sdk: Int, packageSource: Int?): Boolean =
        sdk >= Build.VERSION_CODES.TIRAMISU &&
            (packageSource == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || packageSource == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)

    fun restrictedSettingsApply(context: Context): Boolean = restrictedSettingsApply(Build.VERSION.SDK_INT, packageSource(context))

    /** Usage access joined the restricted list in Android 15; on 13 and 14 it turns on as usual. */
    fun usageAccessRestricted(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** How this copy of Folio was installed, as Android recorded it, or null before Android 13 or when it can't say. */
    private fun packageSource(context: Context): Int? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null
        else runCatching { context.packageManager.getInstallSourceInfo(context.packageName).packageSource }.getOrNull()

    /**
     * Developer options › Don't keep activities. While it's on, Android closes each screen as soon as it's out of sight,
     * Home included, so Folio starts over every time someone comes back from an app.
     */
    fun dontKeepActivities(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES, 0) }.getOrDefault(0) == 1

    /** What the setup list watches, so the step clears while Developer options is open beside Folio. */
    fun dontKeepActivitiesUri(): Uri = Settings.Global.getUriFor(Settings.Global.ALWAYS_FINISH_ACTIVITIES)

    fun developerOptionsIntent() = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
}
