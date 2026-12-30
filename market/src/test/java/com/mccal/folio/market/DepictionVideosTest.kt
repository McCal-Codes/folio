package com.mccal.folio.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `videos` field of a screenshots block (0.7.0 beta 10): short silent clips with a required poster.
 *
 * It is a field, not a new block type, because Folio skips an unknown field but also an unknown block: a Folio from before
 * beta 10 reads a page with `videos` as a page without them, with every picture, where a new block type would have
 * dropped the pictures that sat in it.
 */
class DepictionVideosTest {
    private fun page(vararg blocks: JSONObject) =
        JSONObject().put("format", 1).put("blocks", JSONArray(blocks.toList())).toString()

    private fun shots(videos: JSONArray?, extra: JSONObject.() -> Unit = {}) = JSONObject().put("type", "screenshots")
        .put("images", JSONArray(listOf("assets/a.webp", "assets/b.webp"))).apply { videos?.let { put("videos", it) } }.apply(extra)

    private fun video(path: String = "assets/demo.mp4", poster: String = "assets/demo.webp", seconds: Any = 12) =
        JSONObject().put("video", path).put("poster", poster).put("seconds", seconds)

    private fun parse(text: String) = Depiction.parse(text)
    private fun screenshots(result: ParseResult<Depiction>) =
        ((result as ParseResult.Ok).value.blocks.single() as DepictionBlock.Screenshots)

    private fun invalid(text: String) = assertTrue(parse(text).toString(), parse(text) is ParseResult.Invalid)

    @Test fun `a page from before beta 10 has no videos`() {
        val block = screenshots(parse(page(shots(null))))
        assertEquals(listOf("assets/a.webp", "assets/b.webp"), block.images)
        assertEquals(emptyList<DepictionVideo>(), block.videos)
    }

    @Test fun `a video carries its poster and its length`() {
        val block = screenshots(parse(page(shots(JSONArray().put(video()).put(video("clips/b.MP4", "clips/b.png", 30))))))
        assertEquals(listOf(DepictionVideo("assets/demo.mp4", "assets/demo.webp", 12), DepictionVideo("clips/b.MP4", "clips/b.png", 30)), block.videos)
    }

    @Test fun `the pictures stay required, so an older Folio always has something to show`() {
        invalid(page(JSONObject().put("type", "screenshots").put("videos", JSONArray().put(video()))))
    }

    @Test fun `a video needs its poster and its length`() {
        invalid(page(shots(JSONArray().put(video().apply { remove("poster") }))))
        invalid(page(shots(JSONArray().put(video().apply { remove("seconds") }))))
        invalid(page(shots(JSONArray().put(video().apply { remove("video") }))))
    }

    @Test fun `a video is held to the length limit`() {
        for (bad in listOf<Any>(0, -3, Depiction.MAX_VIDEO_SECONDS + 1, 12.5, "12")) {
            invalid(page(shots(JSONArray().put(video(seconds = bad)))))
        }
        assertEquals(Depiction.MAX_VIDEO_SECONDS, screenshots(parse(page(shots(JSONArray().put(video(seconds = Depiction.MAX_VIDEO_SECONDS)))))).videos.single().seconds)
    }

    @Test fun `a page may name only so many videos`() {
        val ok = JSONArray((1..Depiction.MAX_VIDEOS).map { video("assets/v$it.mp4") })
        assertEquals(Depiction.MAX_VIDEOS, screenshots(parse(page(shots(ok)))).videos.size)
        invalid(page(shots(JSONArray((1..Depiction.MAX_VIDEOS + 1).map { video("assets/v$it.mp4") }))))
    }

    @Test fun `a video is a relative mp4 path on the source, never an address`() {
        for (bad in listOf("https://other.example/v.mp4", "http://a.b/v.mp4", "//a.b/v.mp4", "/abs/v.mp4", "../v.mp4", "assets/../v.mp4",
            "assets/v.webm", "assets/v.mp4.exe", "assets/v", "assets/v.mov", "assets/v .mp4")) {
            invalid(page(shots(JSONArray().put(video(path = bad)))))
        }
        for (bad in listOf("https://other.example/p.webp", "/abs/p.webp", "../p.webp")) {
            invalid(page(shots(JSONArray().put(video(poster = bad)))))
        }
    }

    @Test fun `a Folio that does not know videos skips the field and keeps the pictures`() {
        // What a Folio from before beta 10 does with `videos` is what this one does with a field it has not heard of yet.
        val result = parse(page(shots(null) { put("someFutureField", JSONArray().put(video())) })) as ParseResult.Ok
        assertEquals(listOf("assets/a.webp", "assets/b.webp"), (result.value.blocks.single() as DepictionBlock.Screenshots).images)
        assertEquals(listOf("blocks[0].someFutureField"), result.ignored)
    }

    @Test fun `a field a newer Folio adds to a video is skipped, not refused`() {
        val result = parse(page(shots(JSONArray().put(video().put("captions", "assets/c.vtt"))))) as ParseResult.Ok
        assertEquals(1, (result.value.blocks.single() as DepictionBlock.Screenshots).videos.size)
        assertTrue(result.ignored.any { "captions" in it })
    }
}
