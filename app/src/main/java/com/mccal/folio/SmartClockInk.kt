package com.mccal.folio

import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * Reads what is behind the Big Clock when Android's own wallpaper is behind Home, whose pixels no app can read any other
 * way. A picture of the screen is taken only while Smart clock ink is on (the service is), only while Folio's Home is in
 * front, at most once every two seconds; the part under the clock is measured straight away and the picture is thrown
 * away. Only the numbers in the sample are kept, and nothing is saved or sent. The same picture is also measured behind Home's
 * text when Text color is Automatic ([sampleHome]).
 */
internal object SmartClockInk {
    private const val MIN_INTERVAL_MS = 2_000L
    private val shared = SharedCapture<Rect, ClockInkSample>(MIN_INTERVAL_MS) { android.os.SystemClock.elapsedRealtime() }

    /**
     * [box] is the clock's box as fractions of the window, which is the screen on Home. Null when nothing could be measured.
     *
     * Every Big Clock on Home asks on the same tick, but only one picture may be taken per interval. That picture is
     * measured under every clock that has asked, and each gets its own result from it, so no clock is left on the
     * wallpaper-color estimate because another one happened to ask first. A clock that asks for the first time gets its
     * result from the next picture.
     */
    suspend fun sample(box: Rect, displayId: Int): ClockInkSample? {
        shared.register(box)
        if (shared.claim()) captureAndMeasure(displayId)
        return shared.cached(box)
    }

    /**
     * Home's text (labels, status, page controls) with Text color on Automatic: while [rememberHomeInk] wants it, every picture
     * taken here, the clock's included, is also measured where Home's text sits, and the result lands in [homeReading]. With a
     * Big Clock on Home no extra picture is taken; without one this asks for a picture on the same terms as the clock (Home in
     * front, at most one every two seconds, the one shared interval), and only when Home asks: shortly after it comes to the
     * front, when the wallpaper's tone changes or following starts, and once more to confirm a reading that wants a change
     * ([rememberHomeInk]).
     */
    suspend fun sampleHome(displayId: Int) {
        homeWanted = true
        if (shared.claim()) captureAndMeasure(displayId)
    }

    /** Home's ink no longer follows the picture: stop measuring for it and forget the last number. */
    fun stopHome() { homeWanted = false; homeReading.value = null }

    @Volatile private var homeWanted = false

    /** The last brightness measured behind Home's text, with when (elapsed realtime). Only this number is kept. */
    val homeReading = MutableStateFlow<HomeInkReading?>(null)

    private suspend fun captureAndMeasure(displayId: Int) {
        val shot = SmartInkService.capture(displayId) ?: return
        try {
            // Off the main thread: each strip scales the full-screen picture and walks its pixels.
            withContext(Dispatchers.Default) {
                shared.store(shared.keys().associateWith { clock ->
                    runCatching {
                        // The picture has the clock on it, so the clock's own digits are never measured: the wallpaper just above and just
                        // below it is, and the stricter of the two decides (docs/audits/2026-10-08-smart-ink-capture-research.md, section 3).
                        val (above, below) = wallpaperBesideClock(clock)
                        listOfNotNull(above, below).map { sampleClockRegion(shot, it) }.reduceOrNull(::strictest)
                    }.getOrNull()
                }.mapNotNull { (k, v) -> v?.let { k to it } }.toMap())
                if (homeWanted) runCatching { homeTextLuminance(shot) }.getOrNull()?.let {
                    homeReading.value = HomeInkReading(it, android.os.SystemClock.elapsedRealtime())
                }
            }
        } finally { shot.recycle() }
    }
}

/** What Smart clock ink measured behind Home's text: one brightness (relative luminance, 0 to 1) and when it was taken. */
internal data class HomeInkReading(val luminance: Float, val at: Long)

/**
 * Where Home's text sits, as fractions of the screen: a grid of tiles from the status area down past the last row of labels
 * and the page controls, stopping above the dock's glass. Home's icons and labels are in the picture, so no single pixel is
 * trusted: each tile gives its median and Home's ink follows the median of the tiles, which thin text and the few tiles an icon
 * fills cannot move far.
 */
internal val HomeTextTiles: List<Rect> = buildList {
    val cols = 4; val rows = 8; val left = .04f; val right = .96f; val top = 0f; val bottom = .9f
    for (r in 0 until rows) for (c in 0 until cols) add(Rect(left + (right - left) * c / cols, top + (bottom - top) * r / rows,
        left + (right - left) * (c + 1) / cols, top + (bottom - top) * (r + 1) / rows))
}

/** The median of [values], or null when there are none. */
internal fun median(values: List<Float>): Float? {
    if (values.isEmpty()) return null
    val sorted = values.sorted(); val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2f
}

/** The brightness behind Home's text in [bitmap] (the screen): the median over [HomeTextTiles] of each tile's median luminance. */
internal fun homeTextLuminance(bitmap: android.graphics.Bitmap): Float? {
    val cw = 72; val ch = 128
    val small = android.graphics.Bitmap.createScaledBitmap(bitmap, cw, ch, true)
    val pixels = IntArray(cw * ch)
    small.getPixels(pixels, 0, cw, 0, 0, cw, ch)
    if (small !== bitmap) small.recycle()
    val lums = FloatArray(pixels.size) { i -> val p = pixels[i]
        luminance((p shr 16 and 0xFF).toFloat(), (p shr 8 and 0xFF).toFloat(), (p and 0xFF).toFloat()) }
    return median(HomeTextTiles.mapNotNull { tile -> tileMedian(lums, cw, ch, tile) })
}

/** The median of [lums] (a [cw] by [ch] grid) inside [tile], fractions of the grid. */
internal fun tileMedian(lums: FloatArray, cw: Int, ch: Int, tile: Rect): Float? {
    val x0 = (tile.left * cw).toInt().coerceIn(0, cw - 1); val x1 = (tile.right * cw).toInt().coerceIn(x0 + 1, cw)
    val y0 = (tile.top * ch).toInt().coerceIn(0, ch - 1); val y1 = (tile.bottom * ch).toInt().coerceIn(y0 + 1, ch)
    return median(buildList { for (y in y0 until y1) for (x in x0 until x1) add(lums[y * cw + x]) })
}

/**
 * One capture per [minIntervalMs] shared by everything that asks for a measurement: callers register what they want
 * measured, whoever [claim]s the interval takes the picture and [store]s a result for every registered key, and the rest read
 * theirs from [cached]. At most [MAX_KEYS] keys are kept, the oldest dropped first.
 */
internal class SharedCapture<K, V>(private val minIntervalMs: Long, private val now: () -> Long) {
    private val wanted = LinkedHashSet<K>()
    private val results = HashMap<K, V>()
    private var lastAt = Long.MIN_VALUE

    @Synchronized fun register(key: K) {
        wanted.remove(key); wanted.add(key)
        while (wanted.size > MAX_KEYS) { val oldest = wanted.first(); wanted.remove(oldest); results.remove(oldest) }
    }

    /** True for the first caller in each interval, and marks the interval taken. */
    @Synchronized fun claim(): Boolean {
        val t = now()
        if (lastAt != Long.MIN_VALUE && t - lastAt < minIntervalMs) return false
        lastAt = t
        return true
    }

    @Synchronized fun keys(): List<K> = wanted.toList()
    @Synchronized fun store(measured: Map<K, V>) { results.putAll(measured) }
    @Synchronized fun cached(key: K): V? = results[key]

    companion object { const val MAX_KEYS = 8 }
}

/** Strips of the same width right above and right below [box] (fractions of the window), half its height each; null when there is no room. */
internal fun wallpaperBesideClock(box: Rect): Pair<Rect?, Rect?> {
    val h = box.bottom - box.top
    val above = Rect(box.left, (box.top - h * .5f).coerceAtLeast(0f), box.right, box.top).takeIf { it.bottom - it.top > .01f }
    val below = Rect(box.left, box.bottom, box.right, (box.bottom + h * .5f).coerceAtMost(1f)).takeIf { it.bottom - it.top > .01f }
    return above to below
}

/** The harder case of two samples: the brightest bright end, the darkest dark end, the average of the rest. */
internal fun strictest(first: ClockInkSample, second: ClockInkSample): ClockInkSample {
    fun RegionStats.with(o: RegionStats) = RegionStats((mean + o.mean) / 2f, minOf(p15, o.p15), maxOf(p85, o.p85), (this.r + o.r) / 2f, (this.g + o.g) / 2f, (this.b + o.b) / 2f)
    return first.copy(under = first.under.with(second.under))
}

/**
 * The picture is of Home with the clock drawn on it, so the ink chosen from one picture changes the next one. To stop a
 * near tie from flipping back and forth every few seconds, a new sample that would switch the ink is only taken when the
 * other ink wins by [FLIP_MARGIN] times the contrast the current ink would still have. A sample that keeps the same
 * ink always replaces the old one.
 */
internal const val FLIP_MARGIN = 1.5f

internal fun keepOrSwap(previous: ClockInkSample?, next: ClockInkSample): ClockInkSample {
    if (previous == null) return next
    val (previousDark, _) = pickInk(previous.under)
    val (nextDark, nextBest) = pickInk(next.under)
    if (previousDark == nextDark) return next
    // What the previous ink would still hold against the new picture.
    val keptRatio = if (previousDark) contrastRatio(.006f, next.under.p15) else contrastRatio(1f, next.under.p85)
    return if (nextBest >= keptRatio * FLIP_MARGIN) next else previous
}
