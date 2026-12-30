package com.mccal.folio

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit

/*
 * What Settings leaves out on a phone that doesn't fold. Every page, Settings search and the Tweak Library ask here, so none of them offers
 * something that could never do anything. Only the offer changes: what is saved stays saved, for a backup that moves to a phone that folds.
 */

/**
 * Whether this phone folds: it has a hinge sensor, Android's window API has reported its fold, or Folio has timed it unfolding. A phone
 * can fold without listing the sensor (an Oppo Find N on Android 14 lost every fold row in 0.7.0), so the reported fold counts too.
 */
internal fun phoneFolds(context: Context): Boolean = hasHinge(context) || foldSeen(context) || context.getSharedPreferences("folio", 0).contains("fold_open_ms")

/** Saved once Android has reported a fold on this phone ([noteFoldSeen]). Only on this phone: a setup backup leaves it out. */
private const val FOLD_SEEN = "fold_seen"

/** Whether Android has ever reported a fold here. Focus kept its own mark ("sawFold") before 0.7.1, and a phone it marked still counts. */
internal fun foldSeen(context: Context): Boolean =
    context.getSharedPreferences("folio", 0).getBoolean(FOLD_SEEN, false) || context.getSharedPreferences("focus_rules", 0).getBoolean("sawFold", false)

/** Remembers that Android's window API reported a fold here, from Home or a Focus trigger. Written once and never taken back. */
internal fun noteFoldSeen(context: Context) {
    val prefs = context.getSharedPreferences("folio", 0)
    if (!prefs.getBoolean(FOLD_SEEN, false)) prefs.edit { putBoolean(FOLD_SEEN, true) }
}

/** Whether Home has a second, wider layout here: on the open screen of a Fold, or on a tablet. A Flip opens to a screen as narrow as any phone's. */
internal fun hasInnerScreen(context: Context): Boolean =
    (phoneFolds(context) && !FlipPhone.known(context)) || context.resources.configuration.smallestScreenWidthDp >= ANDROID_MEDIUM_WIDTH_DP

@Composable
internal fun rememberPhoneFolds(): Boolean { val context = LocalContext.current; return remember { phoneFolds(context) } }

@Composable
internal fun rememberHasInnerScreen(): Boolean {
    val context = LocalContext.current
    return remember(LocalConfiguration.current.smallestScreenWidthDp) { hasInnerScreen(context) }
}

/** The laptop pose is Android's own half-open fold, so it needs a fold and not the sensor. */
private val FOLD_ROWS = setOf(R.string.fold_displays, R.string.fold_animation, R.string.reset_fold_timing, R.string.stay_awake_on_the_cover_screen,
    R.string.focus_trigger_folding, R.string.standby_half_open_like_a_laptop)
/**
 * StandBy knows a tent by the hinge's own angle, a device state some phones name, or an angle the person taught it, and a tent is on the
 * cover, where Android reports no fold. So these need one of those ([tentReadable]): without them a tent can't be told from a closed phone,
 * and the switch and its light would do nothing.
 */
private val TENT_ROWS = setOf(R.string.standby_standing_as_a_tent, R.string.standby2_tent_light)

/** Teaching StandBy a tent, only on a Fold that can't tell one by itself ([tentTeachable]). */
private val TEACH_ROWS = setOf(R.string.standby_tent_title)
private val INNER_ROWS = setOf(R.string.when_unfolded, R.string.unfolded_seamless_spacing, R.string.also_on_the_unfolded_screen, R.string.separate_upright_layout)

/**
 * Whether Settings has the row [title] on [page], on a phone that [folds], can tell a [tent], has an [inner] screen and could be taught a
 * tent ([teach]), or not.
 */
internal fun settingFits(title: Int, page: CustomizationPage, folds: Boolean, tent: Boolean, inner: Boolean, teach: Boolean = false): Boolean =
    (folds || (title !in FOLD_ROWS && page != CustomizationPage.FOLD_TWEAK)) && (tent || title !in TENT_ROWS) && (inner || title !in INNER_ROWS) &&
        (teach || title !in TEACH_ROWS)

/** The page's name on this phone. Without a fold, only StandBy is left of Fold & Displays. */
internal fun CustomizationPage.titleOn(folds: Boolean): Int = if (this == CustomizationPage.FOLD && !folds) R.string.standby else title
