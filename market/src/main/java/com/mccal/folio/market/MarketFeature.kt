package com.mccal.folio.market

/**
 * Who sees the Market.
 *
 * 0.7.0 gives it to Folio Dev and to supporters with a code, while everyone else keeps every feature they already
 * had. The tweaks and themes the Market hands out are all still in Settings, so nobody on the stable release loses
 * anything by not seeing the store yet.
 *
 * Beta Updates used to open it too. It doesn't any more (McCal, 2026-09-19): the store is what a supporter gets for
 * supporting, and a switch anyone can flick is not that. It goes the other way round now — redeeming a code turns
 * the beta channel on, so a supporter gets the builds as well as the store.
 *
 * [RELEASED] became true in 0.7.0-beta.10, the release candidate (McCal, 14 Dec 2026), so the gate stops mattering:
 * the candidate has to be the stable in everything but its version number.
 */
object MarketFeature {
    /** True once the Market ships to everyone. */
    const val RELEASED = true

    /** Folio Dev (debug and fast builds) always has it, so it can be tested beside the signed release. */
    fun isDevBuild(packageName: String) = packageName.endsWith(".dev")

    /** [hasEarlyCode] is a supporter's code carrying the beta scope. It isn't needed once the Market is released. */
    fun isEnabled(packageName: String, hasEarlyCode: Boolean = false): Boolean =
        RELEASED || isDevBuild(packageName) || hasEarlyCode
}
