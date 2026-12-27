package com.mccal.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.RoundedCorner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/*
 * The shape of this phone, for [PhoneView] to draw: the size and corners of its screens and where their cameras are. Android tells any app
 * these, so there is no list of models and nothing is asked for. Where it doesn't say, the phone is drawn as the usual one of its kind.
 */

/** One screen, held the way its maker calls upright: px, with [density] px to a dp. */
internal data class ScreenShape(val width: Int, val height: Int, val density: Float, val corner: Float = 0f, val camera: Rect? = null)

/** A [kind] of phone with these [screens]. One screen is enough for its size; a camera is drawn only on a screen that was seen. */
internal fun phoneBodyOf(kind: PhoneKind, screens: List<ScreenShape>): PhoneBody {
    val usual = PhoneBody.of(kind)
    val sized = screens.filter { it.width > 0 && it.height > 0 && it.density > 0f }.sortedBy { it.width.toLong() * it.height }
    // A Fold opens across its width and a Flip across its height. Closed, a Fold's outside screen is the size of one half.
    val fold = kind == PhoneKind.FOLD
    val inside = sized.lastOrNull()?.takeIf { !fold || sized.size > 1 || minOf(it.width, it.height) / it.density >= ANDROID_MEDIUM_WIDTH_DP }
    val outside = if (fold) sized.firstOrNull()?.takeIf { it !== inside } else null
    val from = outside ?: inside ?: return usual
    val long = (if (fold) from.height else from.width) / from.density
    val half = when { outside != null -> from.width; fold -> from.width / 2; else -> from.height / 2 } / from.density
    if (half / long !in .35f..1.6f || long !in 240f..1_400f) return usual
    val cameras = listOfNotNull(
        outside?.camera?.let { cameraOn(it, outside, PhoneScreen.OUTSIDE, long, half, fold) },
        inside?.camera?.let { camera ->
            val far = if (fold) camera.exactCenterX() > inside.width / 2f else camera.exactCenterY() > inside.height / 2f
            cameraOn(camera, inside, if (far) PhoneScreen.INSIDE_BACK else PhoneScreen.INSIDE_COVER, long, half, fold)
        },
    )
    return usual.copy(long = long, half = half, corner = if (from.corner > 0f) from.corner / from.density + BEZEL else usual.corner, cameras = cameras)
}

/** Where [camera] is on the drawing of [screen], which has the hinge along its top or foot: a Fold's is upright, so it lies on its side there. */
private fun cameraOn(camera: Rect, shape: ScreenShape, screen: PhoneScreen, long: Float, half: Float, fold: Boolean): PhoneCamera {
    val halves = if (screen == PhoneScreen.OUTSIDE) 1 else 2
    val across = (if (fold) camera.exactCenterX() / shape.width else camera.exactCenterY() / shape.height) * halves - if (screen == PhoneScreen.INSIDE_BACK) 1 else 0
    val along = if (fold) 1f - camera.exactCenterY() / shape.height else camera.exactCenterX() / shape.width
    return PhoneCamera(screen, BEZEL + along * (long - BEZEL * 2), across * half, minOf(camera.width(), camera.height()) / 2f / shape.density)
}

/** This phone, as far as Android says. It is read again when the phone folds, for a phone that shows an app only the screen in use. */
@Composable
internal fun rememberPhoneBody(): PhoneBody {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        val kind = PhoneKind.of(phoneFolds(context), FlipPhone.known(context))
        phoneBodyOf(kind, screenShapes(context))
    }
}

/** This phone, small, in [pose]: the picture at the start of a row about folding. The row's words say the same, so it is silent. */
@Composable
internal fun PhoneRowPicture(pose: (PhoneBody) -> PhonePose) {
    val body = rememberPhoneBody()
    Canvas(Modifier.padding(end = FolioSpace.MEDIUM.dp).size(38.dp, 30.dp)) { phoneGlyph(body, pose(body), ROW_INK, lerp(Color.Black, ROW_INK, .3f)) }
}

/**
 * This phone lying on its side with [content] on its screen: a Fold's outside screen, or the one screen of any other phone. The content is
 * the size it is drawn at, so text and icons in it stay sharp; it is a picture, so a screen reader passes over it.
 */
@Composable
internal fun PhonePicture(modifier: Modifier = Modifier, wallpaper: Bitmap? = null, content: @Composable BoxScope.() -> Unit) {
    val body = rememberPhoneBody()
    val frame = remember(body) { phoneFrame(body) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(FolioRadius.GROUPED_CARD.dp)).background(FolioColors.StandByBg)
        .background(Brush.verticalGradient(listOf(FolioColors.SecondaryBackground, Color.Transparent))).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val scale = minOf((maxWidth.value - 2 * FolioSpace.MEDIUM) / frame.width, (maxHeight.value - 2 * FolioSpace.MEDIUM) / frame.height).coerceAtLeast(0f)
        val edge = (BEZEL * scale).coerceAtLeast(3f)
        val corner = body.corner * scale
        val inside = RoundedCornerShape((corner - edge).coerceAtLeast(2f).dp)
        Box(Modifier.size((frame.width * scale).dp, (frame.height * scale).dp).background(Color.Black, RoundedCornerShape(corner.dp))
            .border(1.5.dp, FolioColors.PhoneEdge, RoundedCornerShape(corner.dp)).padding(edge.dp)) {
            Box(Modifier.fillMaxSize().clip(inside).background(Brush.linearGradient(listOf(WALLPAPER_TOP, WALLPAPER_FOOT)))) {
                if (wallpaper != null) {
                    Image(wallpaper.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)))
                }
                // A picture's words don't grow with the phone's text size; the settings beside it do.
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) { content() }
            }
            frame.camera?.let { hole ->
                val r = (hole.radius * scale).coerceAtLeast(2f)
                Box(Modifier.offset((hole.x * scale - edge - r).dp, (hole.y * scale - edge - r).dp).size((r * 2).dp).background(Color.Black, CircleShape))
            }
        }
    }
}

/** A phone lying on its side, in dp: how wide and tall it is, and where the camera hole of the screen you see is. */
internal data class PhoneFrame(val width: Float, val height: Float, val camera: PhoneCamera?)

internal fun phoneFrame(body: PhoneBody): PhoneFrame {
    if (body.kind == PhoneKind.FOLD) return PhoneFrame(body.long, body.half, body.cameras.firstOrNull { it.screen == PhoneScreen.OUTSIDE })
    // The halves of any other phone are its top and its foot, so on its side its width is both of them.
    val hole = body.cameras.firstOrNull { it.screen != PhoneScreen.OUTSIDE }
    return PhoneFrame(body.half * 2, body.long, hole?.copy(x = hole.y + if (hole.screen == PhoneScreen.INSIDE_BACK) body.half else 0f, y = body.long - hole.x))
}

private val WALLPAPER_TOP = lerp(FolioColors.SecondaryBackground, FolioColors.Blue, .22f)
private val WALLPAPER_FOOT = lerp(Color.Black, FolioColors.Blue, .16f)

private val ROW_INK = lerp(Color.Black, Color.White, .8f)

/** The phone's own screens. A TV or monitor it is plugged into has no rounded corners, which is how it is told apart. */
private fun screenShapes(context: Context): List<ScreenShape> = runCatching {
    context.getSystemService(DisplayManager::class.java).displays
        .filter { it.displayId == Display.DEFAULT_DISPLAY || it.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT) != null }
        .map { display ->
            @Suppress("DEPRECATION") val density = DisplayMetrics().also(display::getRealMetrics).density
            val turned = display.rotation % 2 != 0
            val (wide, tall) = display.mode.run { physicalWidth to physicalHeight }
            // Android gives the camera for the way the screen is held now, so it is turned back to upright.
            val camera = islandCamera(display.cutout, display, density)
                ?.let { CameraArea.rotate(it, if (turned) tall else wide, if (turned) wide else tall, (4 - display.rotation) % 4) }
            ScreenShape(wide, tall, density, display.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f, camera)
        }
}.getOrDefault(emptyList())
