package com.mccal.folio

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource

/**
 * Flipbook's effects, on its own page: the built-in ones, then the ones Market packages added. Flipbook is their host,
 * the way jailbreak Cylinder is for its scripts. Choosing one turns Flipbook on; the Enabled switch above turns it off.
 *
 * A packaged effect whose curves oscillate ([PageEffectSpec.canOscillate]) says it may pulse or flash, and choosing it
 * asks first, in plain words, because flashing can affect people with photosensitive epilepsy (WCAG 2.3.1). Until the
 * person turns it on from that alert ([onConfirmOscillating]), Home draws it held one way; an update that changes its
 * curves asks again ([oscillationConfirmed]). Spin, Wave and the other built-ins never oscillate, so never ask.
 */
@Composable
internal fun FlipbookEffects(
    state: LauncherState, onEffect: (PageEffect) -> Unit, onPackaged: (String) -> Unit, onConfirmOscillating: (String) -> Unit,
) {
    // The same rule Home draws by (pageEffectSpec), so the checkmark can't disagree with the page turning.
    val packaged = state.activePackagedEffect
    var asking by remember { mutableStateOf<PackagedPageEffect?>(null) }
    SettingsCard(stringResource(R.string.page_effects)) {
        // The card draws the line between its rows itself.
        for (effect in PageEffect.CHOICES) {
            IosCheckRow(stringResource(effect.label), packaged == null && state.pageEffect == effect, { onEffect(effect) },
                "page-effect-${effect.name.lowercase()}")
        }
        CardNote(stringResource(R.string.home_pages_turn_in_3d_as_you_swipe_off_w))
    }
    if (state.packagedEffects.isNotEmpty()) SettingsCard(stringResource(R.string.from_packages)) {
        for (effect in state.packagedEffects) {
            val oscillates = effect.spec.canOscillate
            val confirmed = oscillates && state.oscillationConfirmed(effect)
            val selected = packaged?.id == effect.id
            IosCheckRow(effect.name, selected, { if (oscillates && !confirmed) asking = effect else onPackaged(effect.id) },
                "page-effect-package-${effect.id}",
                detail = when {
                    !oscillates -> null
                    confirmed -> stringResource(R.string.may_pulse_or_flash_allowed)
                    selected -> stringResource(R.string.may_pulse_or_flash_held)
                    else -> stringResource(R.string.may_pulse_or_flash)
                },
                detailColor = FolioColors.Warning, reselect = oscillates && !confirmed)
        }
        if (state.packagedEffects.any { it.spec.canOscillate }) CardNote(stringResource(R.string.pulse_or_flash_note))
        // A page channel steep near a full page out moves the thin strip of the next page sharply as a swipe lands.
        // One way, so not the alert above, but said here so it isn't a surprise.
        state.packagedEffects.filter { it.spec.steepAtEdge }.takeIf { it.isNotEmpty() }?.let { steep ->
            CardNote(stringResource(R.string.steep_at_edge_note, steep.joinToString(", ") { it.name }))
        }
    }
    asking?.let { effect ->
        AlertDialog(onDismissRequest = { asking = null },
            title = { Text(stringResource(R.string.pulse_or_flash_title)) },
            text = { Text(stringResource(R.string.pulse_or_flash_body, effect.name)) },
            confirmButton = { TextButton(onClick = { asking = null; onConfirmOscillating(effect.id) },
                modifier = Modifier.testTag("page-effect-flash-confirm")) { Text(stringResource(R.string.turn_on_anyway)) } },
            dismissButton = { TextButton(onClick = { asking = null },
                modifier = Modifier.testTag("page-effect-flash-cancel")) { Text(stringResource(R.string.cancel)) } })
    }
}
