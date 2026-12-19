package com.mccal.folio

import com.mccal.folio.market.DepictionBlock
import com.mccal.folio.market.Source

/**
 * What a package page's media row holds, and the rules that decide whether any of it moves (0.7.0 beta 10).
 *
 * Everything here is a pure function, so the safety rules are tested rather than hoped for ([TST-1]). The pictures and
 * clips themselves are drawn by `MarketGallery.kt`.
 *
 * The rules, in one place:
 * - Media from a source the person added never starts by itself. It shows its first frame, or the poster, and a play
 *   button. Only Folio's own packages, which ship inside the app, may start on their own ([mayAutoplay]).
 * - With Reduce Motion on, nothing starts by itself, bundled or not, and the person can still press play.
 * - A video is always muted, and nothing of it is downloaded until the person taps play ([MAX_VIDEO_BYTES] and
 *   [MAX_VIDEO_MS] bound what is then fetched and played).
 * - Everything is fetched from the source's own host, through the same client as the rest of the Market
 *   ([MarketImages.urlFor]).
 */
internal object MarketMedia {
    /** The most a video may weigh. A short clip of a gesture is well under this; a phone is not for downloading films. */
    const val MAX_VIDEO_BYTES = 8 * 1024 * 1024

    /**
     * The longest a clip may run when it is opened, in milliseconds. The page promises at most
     * [com.mccal.folio.market.Depiction.MAX_VIDEO_SECONDS]; the file is held to that plus a second for rounding.
     */
    const val MAX_VIDEO_MS = (com.mccal.folio.market.Depiction.MAX_VIDEO_SECONDS + 1) * 1000

    /** The tallest decoded side of a still picture in the gallery, so a 4 MB source file never becomes a 100 MB bitmap. */
    const val MAX_STILL_SIDE = 2048

    /**
     * The most pixels a picture may declare, 16 million: a 4K screen's worth and then some, about 64 MB decoded. A file of
     * a few hundred kilobytes can declare far more, so this is checked on the header ([withinPixelBudget]) before anything
     * is allocated, for stills, moving pictures, posters and the viewer alike.
     */
    const val MAX_PIXELS = 16_000_000L

    /** Whether a picture that declares [width] by [height] may be decoded. The product is a Long, so it cannot overflow an Int. */
    fun withinPixelBudget(width: Int, height: Int): Boolean = width > 0 && height > 0 && width.toLong() * height.toLong() <= MAX_PIXELS

    /** How many fetched pictures' bytes are kept, in total, so the viewer opens on what the row already downloaded. */
    const val BYTE_CACHE = 12 * 1024 * 1024

    /** One thing in the media row, in the order the row shows them: pictures first, then videos. */
    sealed interface Item {
        /** A still or moving picture at [path], a path on the source. */
        data class Picture(val path: String) : Item

        /** A clip: [video] on the source, [poster] shown until it is played, [seconds] the page promises it runs. */
        data class Video(val video: String, val poster: String, val seconds: Int) : Item
    }

    fun items(block: DepictionBlock.Screenshots): List<Item> =
        block.images.map { Item.Picture(it) } + block.videos.map { Item.Video(it.video, it.poster, it.seconds) }

    /**
     * Whether a moving picture may start without being asked: only one that ships inside Folio, and only with Reduce
     * Motion off. A source's own pictures wait for the person, whoever the source is ([Source.Kind.BUILT_IN] is the one
     * kind whose files are in the APK and were reviewed with it).
     */
    fun mayAutoplay(kind: Source.Kind, reduceMotion: Boolean): Boolean = kind == Source.Kind.BUILT_IN && !reduceMotion

    /** Whether a source's video can be played at all: Folio's own source holds no videos, so it has no address to fetch. */
    fun videoUrl(source: Source, path: String): String? =
        MarketImages.urlFor(source, path)?.takeIf { path.endsWith(".mp4", ignoreCase = true) }

    /** Whether a fetched file is small enough to play: the response cap and the page's own promise agree on the number. */
    fun videoFitsLimits(bytes: Int, durationMs: Int): Boolean = bytes in 1..MAX_VIDEO_BYTES && durationMs in 1..MAX_VIDEO_MS

    /** Whether [bytes] are a moving picture Folio will play: it moves, and is small enough that a page stays cheap. */
    fun playsAsAnimation(bytes: ByteArray): Boolean = bytes.size <= MarketImages.MAX_ANIMATION_BYTES && MarketImages.isAnimated(bytes)

    /** The size to decode a [width] by [height] still at: its own when the longest side fits [MAX_STILL_SIDE], else scaled down to it. */
    fun stillTargetSize(width: Int, height: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= MAX_STILL_SIDE || width <= 0 || height <= 0) return width to height
        val scale = MAX_STILL_SIDE.toFloat() / longest
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }
}
