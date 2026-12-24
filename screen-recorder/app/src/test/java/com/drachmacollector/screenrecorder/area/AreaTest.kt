package com.drachmacollector.screenrecorder.area

import com.drachmacollector.screenrecorder.area.Area.Edges
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AreaTest {
    private val w = 1080
    private val h = 2340
    private val area = Area(100, 200, 600, 800)

    @Test fun movingStopsAtEveryScreenEdge() {
        assertEquals(Area(0, 0, 600, 800), area.moved(-999, -999, w, h))
        assertEquals(Area(480, 1540, 600, 800), area.moved(9_999, 9_999, w, h))
    }

    @Test fun draggingACornerKeepsTheOppositeCorner() {
        val all = area.resized(Edges(left = true, top = true), -50, -60, w, h, 240)
        assertEquals(Area(50, 140, 650, 860), all)
        assertEquals(area.right to area.bottom, all.right to all.bottom)
        assertEquals(Area(100, 200, 640, 850), area.resized(Edges(right = true, bottom = true), 40, 50, w, h, 240))
    }

    @Test fun cannotGetTooSmallOrLeaveTheScreen() {
        assertEquals(240, area.resized(Edges(left = true), 5_000, 0, w, h, 240).width)
        assertEquals(240, area.resized(Edges(bottom = true), 0, -5_000, w, h, 240).height)
        assertEquals(w, area.resized(Edges(right = true), 5_000, 0, w, h, 240).right)
        assertEquals(0, area.resized(Edges(top = true), 0, -5_000, w, h, 240).top)
    }

    @Test fun fittedAreaIsEvenAndOnScreen() {
        val odd = Area(901, 2_001, 601, 801).fitted(w, h, 240)
        assertEquals(0, odd.width % 2 + odd.height % 2)
        assertTrue(odd.right <= w && odd.bottom <= h)
    }

    @Test fun fullScreenUsesTheWholePicture() =
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), Area(0, 0, w, h).textureCorners(w, h), 0f)

    @Test fun topLeftQuarterIsAtTheTopOfThePicture() =
        assertArrayEquals(floatArrayOf(0f, .5f, .5f, .5f, 0f, 1f, .5f, 1f), Area(0, 0, w / 2, h / 2).textureCorners(w, h), 1e-6f)

    private fun place(a: Area) = BarPlace.find(a, w, h, 80, 120, 600, 120, 30)

    @Test fun barGoesBelowThenAboveThenBeside() {
        assertEquals(BarPlace(100, 1_030, false), place(area))
        assertEquals(BarPlace(240, 350, false), place(Area(0, 500, w, 1_800)))
        val tall = place(Area(0, 0, 800, h))!!
        assertTrue(tall.upright && tall.left == 830)
        assertEquals(130, place(Area(280, 0, 800, h))!!.left)
    }

    @Test fun barIsHiddenWhenThereIsNoRoom() = assertNull(place(Area(0, 0, w, h)))

    @Test fun barNeverCoversTheArea() {
        for (l in 0..800 step 80) for (t in 0..1_900 step 95) for (ww in 240..1_080 step 120) for (hh in 240..2_340 step 150) {
            val a = Area(l, t, ww, hh)
            if (a.right > w || a.bottom > h) continue
            val p = place(a) ?: continue
            val bw = if (p.upright) 120 else 600
            val bh = if (p.upright) 600 else 120
            assertFalse("$a $p", p.left < a.right && p.left + bw > a.left && p.top < a.bottom && p.top + bh > a.top)
            assertTrue("$a $p", p.left >= 0 && p.left + bw <= w && p.top >= 80 && p.top + bh <= h - 120)
        }
    }
}
