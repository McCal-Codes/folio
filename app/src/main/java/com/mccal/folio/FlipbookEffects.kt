package com.mccal.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Flipbook's effects, on its own page: the built-in ones, then the ones Market packages added. Flipbook is their host,
 * the way jailbreak Cylinder is for its scripts. Choosing one turns Flipbook on; the Enabled switch above turns it off.
 *
 * Each row shows the effect at work on two stand-in pages ([PageEffectPreview]), drawn from the same [PageEffectSpec]
 * Home draws with. The previews move slowly, only while on screen, and not at all with Reduce Motion on until the
 * person presses play; every one has a pause button. They show the strength set above them.
 *
 * A packaged effect whose curves oscillate ([PageEffectSpec.canOscillate]) says it may pulse or flash, and choosing it
 * asks first, in plain words, because flashing can affect people with photosensitive epilepsy (WCAG 2.3.1). Until the
 * person turns it on from that alert ([onConfirmOscillating]), Home and its preview draw it held one way; an update
 * that changes its curves asks again ([oscillationConfirmed]). Spin, Wave and the other built-ins never oscillate, so
 * never ask.
 */
@Composable
internal fun FlipbookEffects(
    state: LauncherState, onEffect: (PageEffect) -> Unit, onPackaged: (String) -> Unit,
    onConfirmOscillating: (String) -> Unit = {}, onStrength: (String) -> Unit = {},
) {
    val strength = pageEffectStrength(state.tweakOptions)
    val stops = TweakOptions.of("pageEffects").filterIsInstance<TweakOption.Choice>().single { it.id == "strength" }
    // The same rule Home draws by (pageEffectSpec), so the checkmark can't disagree with the page turning.
    val packaged = state.activePackagedEffect
    var asking by remember { mutableStateOf<PackagedPageEffect?>(null) }
    SettingsCard(stringResource(R.string.page_effects)) {
        TweakSliderRow(stringResource(stops.label), stops.choices.map { (stored, text) -> stored to stringResource(text) },
            TweakOptions.value(state.tweakOptions, "pageEffects", stops.id), "tweak-option-pageEffects-${stops.id}", onSet = onStrength)
        // The card draws the line between its rows itself.
        for (effect in PageEffect.CHOICES) {
            val spec = effect.spec ?: continue
            EffectRow(stringResource(effect.label), spec.atStrength(strength), packaged == null && state.pageEffect == effect, { onEffect(effect) },
                "page-effect-${effect.name.lowercase()}")
        }
        CardNote(stringResource(R.string.home_pages_turn_in_3d_as_you_swipe_off_w))
    }
    if (state.packagedEffects.isNotEmpty()) SettingsCard(stringResource(R.string.from_packages)) {
        for (effect in state.packagedEffects) {
            val oscillates = effect.spec.canOscillate
            val confirmed = oscillates && state.oscillationConfirmed(effect)
            val selected = packaged?.id == effect.id
            // The preview draws what Home would: held one way until the person allows it (packagedEffectSpec).
            EffectRow(effect.name, state.packagedEffectSpec(effect).atStrength(strength), selected,
                { if (oscillates && !confirmed) asking = effect else onPackaged(effect.id) }, "page-effect-package-${effect.id}",
                detail = when {
                    !oscillates -> null
                    confirmed -> stringResource(R.string.may_pulse_or_flash_allowed)
                    selected -> stringResource(R.string.may_pulse_or_flash_held)
                    else -> stringResource(R.string.may_pulse_or_flash)
                },
                reselect = oscillates && !confirmed)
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

/**
 * One effect: its preview and name choose it; the play or pause button beside them is a control of its own. [detail]
 * is a warning line under the name, in [FolioColors.Warning]. Tapping the chosen row does nothing unless [reselect]
 * says it still has something to ask (as [IosCheckRow]).
 */
@Composable
private fun EffectRow(
    name: String, spec: PageEffectSpec, selected: Boolean, onClick: () -> Unit, tag: String,
    detail: String? = null, reselect: Boolean = false,
) {
    val reduceMotion = LocalReduceMotion.current
    var playing by remember(reduceMotion) { mutableStateOf(PagePreview.startsPlaying(reduceMotion)) }
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).padding(vertical = FolioSpace.SMALL.dp)
                .selectable(selected, role = Role.RadioButton) { if (!selected || reselect) onClick() }.testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PageEffectPreview(spec, playing)
            if (detail == null) Text(name, color = Color.White, fontSize = FolioType.BODY.sp, modifier = Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp))
            else Column(Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp)) {
                Text(name, color = Color.White, fontSize = FolioType.BODY.sp)
                Text(detail, color = FolioColors.Warning, fontSize = FolioType.FOOTNOTE.sp)
            }
            if (selected) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current.ink, modifier = Modifier.width(20.dp))
        }
        MediaButton(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (playing) R.string.flipbook_preview_pause else R.string.flipbook_preview_play),
        ) { playing = !playing }
    }
}
