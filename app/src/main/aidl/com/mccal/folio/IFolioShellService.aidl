// The one thing Folio's Shizuku user service does (ADR 0011): typed calls, no command strings. It runs Folio's own code
// (FolioShellService in ShizukuDeviceState.kt) as the shell user, and only while Folio is reading.
package com.mccal.folio;

interface IFolioShellService {
    /**
     * The ids of this phone's device states named TENT, read from the device_state service's dump. Empty when the states
     * were read and none is a tent; null when they could not be read.
     */
    int[] tentStateIds() = 1;

    /** Shizuku calls this when Folio lets go of the service (transaction 16777114, which Shizuku reserves), so its process ends. */
    void destroy() = 16777114;
}
