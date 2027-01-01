# DiscoverBounds resolves the public Window Extensions API by class and member name so it can
# retain the split-host fallback on devices whose extension implementation differs. R8 cannot
# infer these references from the strings used by Class.forName/getMethod/Proxy.
-keep class androidx.window.extensions.** { *; }

# Android manifest components and directly constructed widget-host classes are traced by AGP/R8.
# Layout and backup persistence use org.json with explicit keys, so there are no model classes
# that require broad reflection or serialization keep rules.

# The root hinge helper (ADR 0012) is only ever started by name, as `app_process ... com.mccal.folio.RootHingeHelper`, from the
# installed APK, so nothing in the app refers to it and R8 would remove it.
-keep class com.mccal.folio.RootHingeHelper { public static void main(java.lang.String[]); }

# Each of these returns a LauncherState.copy(...), and a copy passes every field (about 150 registers in one range). They
# have one caller, MainActivity's setContent lambda, and R8 inlined all three there; on 27 Oct 2026 the copies stopped
# sharing registers and that lambda needed 307 (over 256, where R8 has written broken moves; tools/check-dex-registers.py).
# Kept out of line, each copy stays in a method of its own. Renaming and removal stay allowed.
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.FocusPages {
    com.mccal.folio.LauncherState effective(com.mccal.folio.LauncherState);
}
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.SafeMode {
    com.mccal.folio.LauncherState effective(com.mccal.folio.LauncherState);
}
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.LauncherModelKt {
    com.mccal.folio.LauncherState withSolidGlass(com.mccal.folio.LauncherState);
}
# Beta 9's Battery Saver look added two more copies with the same one caller; inlined, that lambda needed 349 on 14 Dec 2026.
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.PowerLook {
    com.mccal.folio.LauncherState effective(com.mccal.folio.LauncherState, float, boolean);
    com.mccal.folio.LauncherState forSettings(com.mccal.folio.LauncherState, com.mccal.folio.LauncherState, float, boolean);
}
# Two settings rows had the same problem on 23 Dec 2026: Gestures' action menu and a tweak's Reset are each the only caller
# of a model call that copies LauncherState, and inlined, their lambdas needed 335 and 331. Kept out of line like the above.
# For Reset the copies are in withTweakReset (kept out of resetTweak alone, resetTweak needed the 331 itself), so each
# of its copies is a function of its own, kept out of line here.
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.LauncherModel {
    void setTriggerAction(com.mccal.folio.FolioTrigger, com.mccal.folio.FolioAction);
}
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.LauncherModelKt {
    com.mccal.folio.LauncherState withTweakSettingsCleared(com.mccal.folio.LauncherState, java.lang.String);
    com.mccal.folio.LauncherState withDuetLookReset(com.mccal.folio.LauncherState);
    com.mccal.folio.LauncherState withPageEffectChoiceReset(com.mccal.folio.LauncherState);
    com.mccal.folio.LauncherState withPageEffectOn(com.mccal.folio.LauncherState, boolean);
}
# The Root tools migration (RootTools.kt), one copy called from LauncherModel.load.
-keepclassmembers,allowobfuscation,allowshrinking class com.mccal.folio.RootToolsKt {
    com.mccal.folio.LauncherState withRootToolsMigrated(com.mccal.folio.LauncherState, boolean);
}

# Folio's Shizuku user service (ShizukuDeviceState.kt) is started by Shizuku in a process of its own, by the class name
# Folio passes and through its no-argument constructor, so nothing in the app constructs it and R8 would remove it.
-keep class com.mccal.folio.FolioShellService { public <init>(); }
