package com.mccal.folio

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * The screen StandBy is on, as the lamp. In a tent lit inside the clock and the light each have a screen ([TentLight]); everywhere else
 * there is one screen to look at, and the lamp button makes it the light: on a charger, half open like a laptop, and in a tent stood up
 * from a shut phone. Android keeps the inner screen off in that last one and no app can turn it on: the window areas refuse, and the
 * device state that lights both screens is not open to apps (tried on a Fold8, 18 Dec 2026). It is the same light everywhere, with the
 * same color, brightness and time.
 */

/**
 * Whether the lamp button can make this screen the light: StandBy up, its light wanted, and the inside not lit already. Settings offers the
 * light only on a phone that [folds], so only there does StandBy. A [tent] keeps its layout until StandBy leaves, so it offers the light
 * only while the phone has not said the tent is over ([tentOver]).
 */
internal fun screenLampOffered(standByUp: Boolean, wanted: Boolean, innerLit: Boolean, folds: Boolean, tent: Boolean, tentOver: Boolean): Boolean =
    standByUp && wanted && !innerLit && if (tent) !tentOver else folds

/** Turns this screen into the lamp, where StandBy can ([screenLampOffered]). */
internal val LocalScreenLamp = compositionLocalOf<(() -> Unit)?> { null }

/**
 * This screen as the lamp, over the clock while [on]. A tap anywhere brings the clock back ([onOff]), and a finger sliding up or down
 * changes the brightness, as on the clock of a tent lit inside. It opens from the fold on the inner screen, and [inTent] says why it is this
 * screen that is lit. It always fades, also with Reduce Motion: a whole screen that jumped
 * between black and full light would flash the room (WCAG 2.3.1).
 */
@Composable
internal fun ScreenLamp(on: Boolean, inTent: Boolean, lamp: TentLamp, dimmer: TentDimmer, night: Boolean, nightColor: Color, reduceMotion: Boolean, onOff: () -> Unit) {
    AnimatedVisibility(on, enter = fadeIn(tween(LAMP_FADE_MS)), exit = fadeOut(tween(LAMP_FADE_MS))) {
        Box(Modifier.fillMaxSize().testTag("standby-screen-lamp")
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.standby2_lamp_off), role = Role.Button, onClick = onOff)
            .slidesLight(dimmer)) {
            TentLight(lamp, night, nightColor, reduceMotion)
            var tells by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(LAMP_NOTE_MS); tells = false }
            AnimatedVisibility(tells, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(FolioSpace.LARGE.dp), enter = fadeIn(tween(LAMP_FADE_MS)),
                exit = fadeOut(tween(LAMP_FADE_MS))) {
                // Its own dark card, so it reads on every color of light.
                Row(Modifier.widthIn(max = 480.dp).clip(RoundedCornerShape(FolioRadius.PANEL.dp)).background(Color.Black.copy(alpha = NOTE_SHADE)).padding(horizontal = FolioSpace.LARGE.dp, vertical = FolioSpace.COMPACT.dp),
                    Arrangement.spacedBy(FolioSpace.SMALL.dp), Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lightbulb, null, Modifier.size(18.dp), tint = Color.White)
                    Text(stringResource(if (inTent) R.string.standby2_lamp_note_tent else R.string.standby2_lamp_note), color = Color.White, fontSize = FolioType.SUBHEAD.sp)
                }
            }
        }
    }
}

/** The screen at full brightness while this screen is the lamp by day, so the lamp's own brightness setting is all that dims it. Given back after. */
@Composable
internal fun FullBrightness(on: Boolean, activity: Activity?) {
    DisposableEffect(on, activity) {
        val window = activity?.window
        val before = window?.attributes?.screenBrightness
        fun set(to: Float) { window?.attributes = window?.attributes?.apply { screenBrightness = to } }
        if (on) set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        onDispose { if (on && before != null) set(before) }
    }
}

private const val LAMP_FADE_MS = 600
/** Long enough to read why this screen is the light. */
private const val LAMP_NOTE_MS = 6_000L
private const val NOTE_SHADE = .72f
