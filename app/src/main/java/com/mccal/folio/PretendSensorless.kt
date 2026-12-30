package com.mccal.folio

/**
 * Makes this Fold act like one without a hinge sensor, so a Fold that has one can test what a sensorless Fold sees: the tent card,
 * teaching a tent and Read it with Shizuku. While on, [hasHinge] says no, and only a tent found through Shizuku counts as listed
 * ([tentStateListed]), not the list the phone itself reports. Only Folio Dev's SENSORLESS adb command (DevCommands,
 * docs/dev-mode.md) sets it, and nothing keeps it: it ends when Folio restarts. The release build has no way to set it.
 */
internal object PretendSensorless {
    @Volatile var on = false
}
