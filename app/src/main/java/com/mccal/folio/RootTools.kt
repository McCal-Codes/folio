package com.mccal.folio

import android.content.Context

/**
 * Root tools (0.7.1): the root hinge, AirPods battery with root and the root settings grant as one built-in tweak
 * ([ROOT_TOOLS_ID]). Every place root runs asks [active] first, so with the gate open nothing runs as root unless the
 * tweak is installed, and with it shut Folio behaves as before.
 *
 * Whether it is installed lives in the saved Home ([LauncherState.installedTweaks]), which the root code can't read cheaply,
 * so [LauncherModel] copies it here, beside the System Bridge switch. FoldTransition already listens to that file, so
 * removing Root tools stops the hinge feed at once.
 */
internal object RootTools {
    private const val INSTALLED = "rootToolsInstalled"

    /** The rule: with the gate shut root runs as it always has; once it is open, only while Root tools is installed. */
    fun active(gateOpen: Boolean, installed: Boolean): Boolean = !gateOpen || installed

    fun active(context: Context): Boolean = active(FeatureGate.ROOT_TOOLS.isOpen(context), installed(context))

    fun installed(context: Context): Boolean = prefs(context).getBoolean(INSTALLED, false)

    /** Written only when it changes, so a save that leaves it alone doesn't wake the hinge feed's listener. */
    fun setInstalled(context: Context, on: Boolean) {
        val p = prefs(context)
        if (p.getBoolean(INSTALLED, false) != on || !p.contains(INSTALLED)) p.edit().putBoolean(INSTALLED, on).apply()
    }

    /** Whether someone uses any of the three today: the root hinge, AirPods on the card, or the root grant. */
    fun inUse(useInFold: Boolean, allowRootGrant: Boolean, airPodsOnCard: Boolean): Boolean = useInFold || allowRootGrant || airPodsOnCard

    fun inUse(context: Context): Boolean =
        inUse(RootHingeStore.useInFold(context), RootHingeStore.allowRootGrant(context), AirPodsRoot.showOnCard(context))

    /** Removing Root tools: the three switches go off (the root test result and advanced options stay). */
    fun turnOff(context: Context) {
        RootHingeStore.setUseInFold(context, false)
        RootHingeStore.setAllowRootGrant(context, false)
        AirPodsRoot.setShowOnCard(context, false)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(SystemBridge.PREFS, Context.MODE_PRIVATE)
}

/**
 * Someone already using a root feature gets Root tools installed, with their settings as they are, so nothing stops working
 * when the gate opens. Adding to a set, so a second run changes nothing. Removing Root tools turns the three off, so this
 * never brings back a tweak the person removed. One LauncherState copy, kept out of line (app/proguard-rules.pro).
 */
internal fun LauncherState.withRootToolsMigrated(inUse: Boolean): LauncherState =
    if (!inUse || ROOT_TOOLS_ID in installedTweaks) this else copy(installedTweaks = installedTweaks + ROOT_TOOLS_ID)
