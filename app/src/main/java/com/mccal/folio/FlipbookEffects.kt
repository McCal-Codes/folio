package com.mccal.folio

import androidx.compose.foundation.layout.Box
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
 */
@Composable
internal fun FlipbookEffects(state: LauncherState, onEffect: (PageEffect) -> Unit, onPackaged: (String) -> Unit, onStrength: (String) -> Unit = {}) {
    val strength = pageEffectStrength(state.tweakOptions)
    val stops = TweakOptions.of("pageEffects").filterIsInstance<TweakOption.Choice>().single { it.id == "strength" }
    // The same rule Home draws by (pageEffectSpec), so the checkmark can't disagree with the page turning.
    val packaged = state.activePackagedEffect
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
            EffectRow(effect.name, effect.spec.atStrength(strength), packaged?.id == effect.id, { onPackaged(effect.id) }, "page-effect-package-${effect.id}")
        }
    }
}

/** One effect: its preview and name choose it; the play or pause button beside them is a control of its own. */
@Composable
private fun EffectRow(name: String, spec: PageEffectSpec, selected: Boolean, onClick: () -> Unit, tag: String) {
    val reduceMotion = LocalReduceMotion.current
    var playing by remember(reduceMotion) { mutableStateOf(PagePreview.startsPlaying(reduceMotion)) }
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).padding(vertical = FolioSpace.SMALL.dp)
                .selectable(selected, role = Role.RadioButton) { if (!selected) onClick() }.testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PageEffectPreview(spec, playing)
            Text(name, color = Color.White, fontSize = FolioType.BODY.sp, modifier = Modifier.weight(1f).padding(horizontal = FolioSpace.MEDIUM.dp))
            if (selected) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current.ink, modifier = Modifier.width(20.dp))
        }
        MediaButton(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            stringResource(if (playing) R.string.flipbook_preview_pause else R.string.flipbook_preview_play),
        ) { playing = !playing }
    }
}
