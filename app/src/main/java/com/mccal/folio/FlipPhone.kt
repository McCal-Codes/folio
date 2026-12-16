package com.mccal.folio

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Whether this phone folds across its short side, like a Galaxy Z Flip: learned from the phone, not from a list of models.
 *
 * Android shows an app the fold only inside the app's own window. Seen in a phone-sized window it can only be a Flip's inside
 * screen, because a book-style phone's cover has no fold in it and its inside screen is not phone-sized. The screen saver has no
 * such window to ask, so the answer is kept for it. Until Home has once been half folded, a Flip is treated as any other phone.
 */
internal object FlipPhone {
    fun known(context: Context): Boolean = context.getSharedPreferences(SettingKeys.PREFS, 0).getBoolean(SettingKeys.FOLD_IS_FLIP, false)

    fun learned(context: Context) = context.getSharedPreferences(SettingKeys.PREFS, 0).edit().putBoolean(SettingKeys.FOLD_IS_FLIP, true).apply()
}

/** [FlipPhone.known], learned the first time [foldInPhoneSizedWindow] is true. */
@Composable
internal fun rememberFlipPhone(context: Context, foldInPhoneSizedWindow: Boolean): Boolean {
    var flip by remember { mutableStateOf(FlipPhone.known(context)) }
    LaunchedEffect(foldInPhoneSizedWindow) {
        if (foldInPhoneSizedWindow && !flip) {
            FlipPhone.learned(context)
            flip = true
        }
    }
    return flip
}
