package com.mccal.folio

import android.graphics.Matrix
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * A phone drawn in space: two halves on a hinge, each a thin slab with a screen on it. Every pose is five angles, so moving from one
 * pose to another folds the phone through everything between. It is Folio's own drawing, with no pictures in it.
 */

/** The kinds of phone there are, and the poses each can make. */
internal enum class PhoneKind(val postures: List<StandByPosture>) {
    FOLD(listOf(StandByPosture.LANDSCAPE, StandByPosture.PORTRAIT, StandByPosture.BOOK, StandByPosture.TENT, StandByPosture.TABLETOP)),
    FLIP(FOLD.postures),
    SLAB(listOf(StandByPosture.LANDSCAPE, StandByPosture.PORTRAIT));

    companion object {
        fun of(hinge: Boolean, flip: Boolean) = if (!hinge) SLAB else if (flip) FLIP else FOLD
    }
}

/**
 * One phone, in dp: [long] along the hinge, [half] from the hinge to the far edge, [thick] for one half, [corner] at the far edge, and
 * the camera holes in its screens. A phone that doesn't fold is drawn as two halves that are always flat. [phoneBodyOf] makes this
 * phone's own; the ones here are for when Android doesn't say.
 */
internal data class PhoneBody(val kind: PhoneKind, val long: Float, val half: Float, val thick: Float, val corner: Float = 48f,
    val cameras: List<PhoneCamera> = emptyList()) {
    val postures get() = kind.postures

    companion object {
        val FOLD = PhoneBody(PhoneKind.FOLD, 860f, 400f, 20f)
        val FLIP = PhoneBody(PhoneKind.FLIP, 412f, 470f, 18f)
        val SLAB = PhoneBody(PhoneKind.SLAB, 412f, 440f, 20f)
        val entries = listOf(FOLD, FLIP, SLAB)
        fun of(kind: PhoneKind) = entries.first { it.kind == kind }
    }
}

/** A camera hole, where it is in [PhoneView.onScreen]'s space. */
internal data class PhoneCamera(val screen: PhoneScreen, val x: Float, val y: Float, val radius: Float)

/**
 * Degrees. [cover] and [back] are where the two halves point from the hinge: 0 is up, 90 is toward you, 180 is down. [cover] is the
 * half with the outside screen on it. [roll] stands the hinge up, [yaw] turns the phone and [pitch] looks down on it.
 */
internal data class PhonePose(val roll: Float, val cover: Float, val back: Float, val yaw: Float, val pitch: Float)

internal fun phonePose(body: PhoneBody, posture: StandByPosture): PhonePose = when (posture) {
    StandByPosture.TENT -> PhonePose(0f, 151f, 209f, -34f, 15f)
    StandByPosture.TABLETOP -> PhonePose(0f, -17f, 90f, -27f, 24f)
    StandByPosture.BOOK -> PhonePose(90f, 25f, 155f, -17f, 10f)
    // A Fold shows its outside screen while it is closed. The others show the one screen they have, or their inside one, flat.
    StandByPosture.LANDSCAPE -> if (body.kind == PhoneKind.FOLD) PhonePose(0f, 168f, 168f, -26f, 9f) else PhonePose(90f, 0f, 180f, -26f, 9f)
    StandByPosture.PORTRAIT -> if (body.kind == PhoneKind.FOLD) PhonePose(90f, 180f, 180f, 26f, 8f) else PhonePose(0f, 0f, 180f, -26f, 8f)
}

/** [body] just opened, left half open or closed, the way it is held while that happens. */
internal fun phonePose(body: PhoneBody, state: FoldState): PhonePose {
    val upright = if (body.kind == PhoneKind.FOLD) 90f else 0f
    return when (state) {
        FoldState.UNFOLDED -> PhonePose(upright, 0f, 180f, -14f, 8f)
        FoldState.COVER -> PhonePose(upright, 180f, 180f, 26f, 8f)
        else -> if (body.kind == PhoneKind.FOLD) openPose(95f) else phonePose(body, StandByPosture.TABLETOP)
    }
}

/** A phone that folds like a book, standing with its inside toward you and its hinge at [degrees]: 180 is flat. */
internal fun openPose(degrees: Float): PhonePose = ((180f - degrees) / 2f).let { PhonePose(90f, it, 180f - it, -16f, 8f) }

/** The three screens. The inside ones are the two halves of one screen. */
internal enum class PhoneScreen { OUTSIDE, INSIDE_COVER, INSIDE_BACK }

private const val CAMERA = 2_700f
private const val LAYERS = 9

/** [body] in [pose], as large as fits in [size] (px) with [margin] (px) on every side. */
internal class PhoneView(private val body: PhoneBody, pose: PhonePose, size: Size, margin: Float) {
    private val angles = floatArrayOf(pose.cover, pose.back).map { it.rad() }
    private val rollSin = sin(pose.roll.rad()); private val rollCos = cos(pose.roll.rad())
    private val yawSin = sin(pose.yaw.rad()); private val yawCos = cos(pose.yaw.rad())
    private val pitchSin = sin(pose.pitch.rad()); private val pitchCos = cos(pose.pitch.rad())
    private val middle = FloatArray(3)
    private val floor: Float
    private var scale = 1f
    private var shift = Offset.Zero

    /** Where the phone stands on the table, and how wide it is there, in px. */
    val bounds: Rect

    init {
        val corners = corners()
        for (axis in 0..2) middle[axis] = (corners.minOf { it[axis] } + corners.maxOf { it[axis] }) / 2f
        floor = corners.minOf { it[1] }
        val seen = corners.map { project(it) }
        val rough = Rect(seen.minOf { it.x }, seen.minOf { it.y }, seen.maxOf { it.x }, seen.maxOf { it.y })
        scale = minOf((size.width - margin * 2) / rough.width, (size.height - margin * 2) / rough.height).coerceAtLeast(0f)
        shift = Offset(size.width / 2f, size.height / 2f) - rough.center * scale
        bounds = Rect(rough.topLeft * scale + shift, rough.size * scale)
    }

    /** How many px one dp of the phone is, where it is nearest the middle. */
    val unit: Float get() = scale

    private fun corners() = buildList {
        for (half in 0..1) for (u in floatArrayOf(0f, body.long)) for (v in floatArrayOf(0f, body.half)) for (t in floatArrayOf(0f, body.thick)) add(place(half, u, v, t))
    }

    /** A point of one half in the room: [u] along the hinge, [v] away from it, [t] from the inside screen toward the outside. */
    private fun place(half: Int, u: Float, v: Float, t: Float): FloatArray {
        val a = angles[half]
        val inward = a + (if (half == 0) 1 else -1) * (PI / 2).toFloat()
        val x = u - body.long / 2
        val y = v * cos(a) - t * cos(inward)
        val z = v * sin(a) - t * sin(inward)
        return floatArrayOf(x * rollCos - y * rollSin, x * rollSin + y * rollCos, z)
    }

    private fun project(p: FloatArray): Offset {
        val x = p[0] - middle[0]; val y = p[1] - middle[1]; val z = p[2] - middle[2]
        val turned = x * yawCos + z * yawSin
        val far = z * yawCos - x * yawSin
        val up = y * pitchCos - far * pitchSin
        val near = CAMERA / (CAMERA - (y * pitchSin + far * pitchCos))
        return Offset(turned * near * scale + shift.x, -up * near * scale + shift.y)
    }

    private fun corners(half: Int, t: Float) = listOf(project(place(half, 0f, 0f, t)), project(place(half, body.long, 0f, t)),
        project(place(half, body.long, body.half, t)), project(place(half, 0f, body.half, t)))

    /** Puts a flat drawing of one half, [PhoneBody.long] by [PhoneBody.half], onto that half at depth [t]. */
    fun onHalf(half: Int, t: Float): Matrix = onto(corners(half, t), body.long, body.half)

    /** Whether you see the side of [half] with the inside screen. */
    fun insideSeen(half: Int): Boolean {
        val c = corners(half, 0f)
        val turn = c.indices.sumOf { i -> val a = c[i]; val b = c[(i + 1) % 4]; (a.x * b.y - b.x * a.y).toDouble() }
        return if (half == 0) turn < 0 else turn > 0
    }

    fun seen(screen: PhoneScreen): Boolean = if (screen == PhoneScreen.OUTSIDE) !insideSeen(0) else insideSeen(screen.half)

    /** Puts a drawing [PhoneBody.long] by [PhoneBody.half], the right way up for that pose, onto [screen]. */
    fun onScreen(screen: PhoneScreen): Matrix = onHalf(screen.half, if (screen == PhoneScreen.OUTSIDE) body.thick else 0f).apply {
        // The inside of the cover half has the hinge at its foot.
        if (screen == PhoneScreen.INSIDE_COVER) { preTranslate(0f, body.half); preScale(1f, -1f) }
    }

    /** Puts a square of 2 by 2 around 0 onto the table under the phone, [radius] dp out from the middle. */
    fun onTable(radius: Float): Matrix {
        fun at(x: Int, z: Int) = project(floatArrayOf(middle[0] + x * radius, floor, middle[2] + z * radius))
        return onto(listOf(at(-1, -1), at(1, -1), at(1, 1), at(-1, 1)), 2f, 2f).apply { preTranslate(1f, 1f) }
    }

    private fun onto(to: List<Offset>, width: Float, height: Float) = Matrix().apply {
        setPolyToPoly(floatArrayOf(0f, 0f, width, 0f, width, height, 0f, height), 0, FloatArray(8) { i -> to[i / 2].let { if (i % 2 == 0) it.x else it.y } }, 0, 4)
    }
}

internal val PhoneScreen.half: Int get() = if (this == PhoneScreen.INSIDE_BACK) 1 else 0

private fun Float.rad() = this * (PI / 180).toFloat()

private fun slab(body: PhoneBody, inset: Float, hingeInset: Float, hingeRadius: Float, upsideDown: Boolean = false): Path {
    val outer = CornerRadius((body.corner - inset).coerceAtLeast(SCREEN_CORNER))
    val hinge = CornerRadius(hingeRadius)
    val top = if (upsideDown) inset else hingeInset
    val bottom = body.half - if (upsideDown) hingeInset else inset
    val (first, last) = if (upsideDown) outer to hinge else hinge to outer
    return Path().apply { addRoundRect(RoundRect(Rect(inset, top, body.long - inset, bottom), first, first, last, last)) }
}

internal const val BEZEL = 9f
private const val SCREEN_CORNER = 6f

/** The lit part of [screen], in the same space as [PhoneView.onScreen]. */
internal fun phoneScreenShape(body: PhoneBody, screen: PhoneScreen): Path =
    if (screen == PhoneScreen.OUTSIDE) slab(body, BEZEL, BEZEL, (body.corner - BEZEL).coerceAtLeast(SCREEN_CORNER))
    else slab(body, BEZEL, -1f, 0f, upsideDown = screen == PhoneScreen.INSIDE_COVER)

/** Runs [draw] with [matrix] in force. */
internal inline fun Canvas.within(matrix: Matrix, draw: () -> Unit) {
    save()
    nativeCanvas.concat(matrix)
    draw()
    restore()
}

/** The metal edges of [halves], far side first, so each layer covers the one before and only the rim stays in view. */
private fun DrawScope.phoneRim(view: PhoneView, body: PhoneBody, halves: List<Int>, edge: Color) {
    val shape = slab(body, 0f, 0f, body.hingeCorner)
    drawIntoCanvas { canvas ->
        for (half in halves) for (layer in 0 until LAYERS) {
            val part = layer / LAYERS.toFloat()
            canvas.within(view.onHalf(half, body.thick * if (view.insideSeen(half)) 1f - part else part)) {
                drawPath(shape, lerp(lerp(Color.Black, edge, .45f), edge, sin(part * PI.toFloat())))
            }
        }
    }
}

/**
 * One half of the phone, without what is on its screen: the metal edge and the dark glass over the side you see. Draw half 1 first.
 * [edge] is the metal at its brightest.
 */
internal fun DrawScope.phoneHalf(view: PhoneView, body: PhoneBody, half: Int, edge: Color = FolioColors.PhoneEdge, glass: Color = Color.Black) {
    // While both insides show, neither half covers the other: both edges and both glasses go first, so nothing is drawn between the screens.
    val open = view.insideSeen(0) && view.insideSeen(1)
    if (open && half == 0) return
    val halves = if (open) listOf(1, 0) else listOf(half)
    phoneRim(view, body, halves, edge)
    val shape = slab(body, 0f, if (body.kind == PhoneKind.SLAB) -1f else 0f, body.hingeCorner)
    for (one in halves) drawIntoCanvas { it.within(view.onHalf(one, if (view.insideSeen(one)) 0f else body.thick)) { drawPath(shape, glass) } }
}

private val PhoneBody.hingeCorner get() = if (kind == PhoneKind.SLAB) 0f else 7f

/** The camera holes in [screen], drawn in [PhoneView.onScreen]'s space: a dark lens with a faint ring, so it shows on a dark screen too. */
internal fun Canvas.phoneCameras(body: PhoneBody, screen: PhoneScreen) = body.cameras.filter { it.screen == screen }.forEach { camera ->
    val at = Offset(camera.x, camera.y)
    drawCircle(at, camera.radius, Paint().apply { color = lerp(Color.Black, Color.White, .16f) })
    drawCircle(at, camera.radius * .74f, Paint().apply { color = Color.Black })
}

/** A soft pool of [color] on the table, [radius] dp out from under the phone. */
internal fun DrawScope.tablePool(view: PhoneView, radius: Float, color: Color) {
    if (color.alpha <= 0f) return
    val light = Brush.radialGradient(0f to color, .45f to color.copy(alpha = color.alpha * .5f), .75f to color.copy(alpha = color.alpha * .14f),
        1f to color.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
    drawIntoCanvas { it.within(view.onTable(radius)) { drawCircle(light, 1f, Offset.Zero) } }
}

/** The phone alone, small, for a button: [ink] is its outline and [screen] fills its screens. */
internal fun DrawScope.phoneGlyph(body: PhoneBody, posture: StandByPosture, ink: Color, screen: Color) = phoneGlyph(body, phonePose(body, posture), ink, screen)

internal fun DrawScope.phoneGlyph(body: PhoneBody, pose: PhonePose, ink: Color, screen: Color) {
    val view = PhoneView(body, pose, size, 0f)
    for (half in listOf(1, 0)) {
        phoneHalf(view, body, half, ink, ink)
        val side = PhoneScreen.entries.firstOrNull { it.half == half && view.seen(it) } ?: continue
        val shape = slab(body, GLYPH_EDGE, when { side == PhoneScreen.OUTSIDE -> GLYPH_EDGE; body.kind == PhoneKind.SLAB -> -1f; else -> GLYPH_EDGE / 3 },
            if (body.kind == PhoneKind.SLAB) 0f else 6f, upsideDown = side == PhoneScreen.INSIDE_COVER)
        drawIntoCanvas { it.within(view.onScreen(side)) { drawPath(shape, screen) } }
    }
}

/** How thick a glyph's outline is, in dp of the phone: wide enough to still be a line when the phone is drawn this small. */
private const val GLYPH_EDGE = 30f
