package com.mccal.folio

import org.junit.Assume.assumeTrue

/**
 * Skips a test on a real phone instead of failing it. These tests change the window size, system settings, the Home app
 * or the shade, which a throwaway emulator can lose and a phone someone uses should not. A failed check() counted them as
 * failures on a phone and hid the real ones among them.
 */
internal fun assumeEmulator(reason: String = "Runs only on a throwaway emulator") =
    assumeTrue(reason, android.os.Build.HARDWARE in listOf("ranchu", "goldfish"))
