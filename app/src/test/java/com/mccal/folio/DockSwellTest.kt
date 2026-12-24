package com.mccal.folio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Harborline's swell: the icons make room for each other, and none of them is ever covered or cut off. */
class DockSwellTest {
    private val pitch = 58f
    private val icon = 48f

    /** Each icon's first and last edge, with the row at rest running from 0 to count * pitch. */
    private fun edges(swell: DockSwell) = swell.scale.indices.map { swell.center(it, pitch).let { c -> c - icon * swell.scale[it] / 2 to c + icon * swell.scale[it] / 2 } }

    private fun everyFinger(check: (count: Int, at: Float, amount: Float, room: Pair<Float, Float>, swell: DockSwell) -> Unit) {
        for (count in 1..8) for (amount in listOf(.2f, .4f, .6f, 1f)) for (reach in 1..4)
            for (room in listOf(0f to 0f, 12f to 12f, 0f to 60f, 60f to 5f, 400f to 400f)) {
                var at = 0f
                while (at < count * pitch) {
                    check(count, at, amount, room, dockSwell(count, at, pitch, icon, amount, reach.toFloat(), room.first, room.second, 4f))
                    at += 7f
                }
            }
    }

    @Test fun `no icon ever covers another, wherever the finger is and however little room there is`() = everyFinger { count, at, amount, room, swell ->
        edges(swell).zipWithNext { a, b -> assertTrue("$count apps at $at, $amount, $room", b.first - a.second >= 4f - .01f) }
    }

    @Test fun `the dock grows around its icons and never past its room`() = everyFinger { count, at, amount, room, swell ->
        val rest = (pitch - icon) / 2
        val says = "$count apps at $at, $amount, $room"
        assertTrue(says, swell.before <= room.first + .01f && swell.after <= room.second + .01f)
        val edges = edges(swell)
        assertTrue(says, edges.first().first >= rest - swell.before - .01f)
        assertTrue(says, edges.last().second <= count * pitch - rest + swell.after + .01f)
    }

    @Test fun `with room, the icon under the finger is the full size and the spot touched stays under the finger`() {
        val at = 3.5f * pitch
        val swell = dockSwell(7, at, pitch, icon, .4f, 2f, 200f, 200f, 4f)
        assertEquals(1.4f, swell.scale[3], .001f)
        assertEquals(at, swell.center(3, pitch), .01f)
        assertEquals("both sides grow the same", swell.before, swell.after, .01f)
        val edge = 4 * pitch - 6f
        val there = dockSwell(7, edge, pitch, icon, .4f, 2f, 200f, 200f, 4f)
        assertEquals(edge, there.center(3, pitch) + (edge - 3.5f * pitch) * there.scale[3], .01f)
    }

    @Test fun `the app that swells most is the one the finger is on, with room on one side only too`() {
        val gap = pitch - icon
        for (count in 1..8) for (amount in listOf(.2f, .4f, 1f)) for (reach in 1..4) for (room in listOf(0f to 0f, 60f to 0f, 0f to 60f, 60f to 20f, 400f to 400f)) {
            var finger = 0f
            while (finger < count * pitch) {
                val swell = dockSwellUnder(count, finger, pitch, icon, amount, reach.toFloat(), room.first, room.second, 4f)
                val place = (swell.over / pitch).toInt().coerceIn(0, count - 1)
                val (start, end) = edges(swell)[place]
                // Past either end of the row there is no icon to be on, and the end one keeps it.
                assertTrue("$count apps, finger $finger, $amount, $reach, $room: app $place is $start to $end",
                    (finger >= start - gap || place == 0) && (finger <= end + gap || place == count - 1))
                finger += 7f
            }
        }
    }

    @Test fun `reach is how many apps on each side grow`() {
        for (reach in 1..4) {
            val swell = dockSwell(11, 5.5f * pitch, pitch, icon, .4f, reach.toFloat(), 400f, 400f, 4f)
            assertEquals(1 + 2 * reach, swell.scale.count { it > 1.001f })
            swell.scale.toList().drop(5).zipWithNext { a, b -> assertTrue("each is no larger than the one nearer the finger", b <= a) }
        }
    }

    @Test fun `a small step of the finger is a small step of the icons`() {
        var last = dockSwell(6, 0f, pitch, icon, .6f, 2f, 40f, 40f, 4f)
        for (at in 1 until (6 * pitch).toInt()) {
            val next = dockSwell(6, at.toFloat(), pitch, icon, .6f, 2f, 40f, 40f, 4f)
            next.shift.indices.forEach { assertTrue("app $it at $at", kotlin.math.abs(next.shift[it] - last.shift[it]) < 3f) }
            last = next
        }
    }

    @Test fun `no swell leaves every icon where it was`() {
        val still = dockSwell(4, 90f, pitch, icon, 0f, 2f, 50f, 50f, 4f)
        assertArrayEquals(FloatArray(4) { 1f }, still.scale, 0f)
        assertArrayEquals(FloatArray(4), still.shift, 0f)
        assertEquals(0, dockSwell(0, 0f, pitch, icon, .4f, 2f, 0f, 0f, 4f).scale.size)
    }
}
