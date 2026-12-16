package com.mccal.folio

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/*
 * What Settings leaves out on a phone that doesn't fold. Every page, Settings search and the Tweak Library ask here, so none of them offers
 * something that could never do anything. Only the offer changes: what is saved stays saved, for a backup that moves to a phone that folds.
 */

/** Whether this phone folds: it has a hinge sensor, or Folio has timed it unfolding, for one that folds without listing the sensor. */
internal fun phoneFolds(context: Context): Boolean = hasHinge(context) || context.getSharedPreferences("folio", 0).contains("fold_open_ms")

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

private val FOLD_ROWS = setOf(R.string.fold_displays, R.string.fold_animation, R.string.reset_fold_timing, R.string.stay_awake_on_the_cover_screen,
    R.string.focus_trigger_folding)
/** StandBy knows these poses by the hinge's own angle, so here the sensor itself is needed. */
private val HINGE_ROWS = setOf(R.string.standby_half_open_like_a_laptop, R.string.standby_standing_as_a_tent, R.string.standby2_tent_light)
private val INNER_ROWS = setOf(R.string.when_unfolded, R.string.unfolded_seamless_spacing, R.string.also_on_the_unfolded_screen, R.string.separate_upright_layout)

/** Whether Settings has the row [title] on [page], on a phone that [folds], has a [hinge] sensor and has an [inner] screen, or not. */
internal fun settingFits(title: Int, page: CustomizationPage, folds: Boolean, hinge: Boolean, inner: Boolean): Boolean =
    (folds || (title !in FOLD_ROWS && page != CustomizationPage.FOLD_TWEAK)) && (hinge || title !in HINGE_ROWS) && (inner || title !in INNER_ROWS)

/** The page's name on this phone. Without a fold, only StandBy is left of Fold & Displays. */
internal fun CustomizationPage.titleOn(folds: Boolean): Int = if (this == CustomizationPage.FOLD && !folds) R.string.standby else title
