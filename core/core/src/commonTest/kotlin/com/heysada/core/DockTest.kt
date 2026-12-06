package com.heysada.core

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DockTest {
    @AfterTest
    fun clear() = Dock.clear()

    @Test
    fun anElementRestsAboveWhatRanksBelowItInItsOwnCornerOnly() {
        Dock.clear()
        Dock.claim("launcher", DockCorner.BottomRight, 76)
        Dock.claim("card", DockCorner.BottomRight, 300, rank = 1)
        assertEquals(76, Dock.below("card", DockCorner.BottomRight, rank = 1))
        assertEquals(0, Dock.below("launcher", DockCorner.BottomRight)) // a launcher keeps the edge
        assertEquals(0, Dock.below("card", DockCorner.BottomLeft, rank = 1)) // the other corner is free
    }

    @Test
    fun equalRanksKeepTheirOrderAndAReleaseFreesThePlace() {
        Dock.clear()
        Dock.claim("a", DockCorner.BottomLeft, 100, rank = 1)
        Dock.claim("b", DockCorner.BottomLeft, 250, rank = 1)
        assertEquals(100, Dock.below("b", DockCorner.BottomLeft, rank = 1))
        assertEquals(0, Dock.below("a", DockCorner.BottomLeft, rank = 1))
        Dock.release("a")
        assertEquals(0, Dock.below("b", DockCorner.BottomLeft, rank = 1))
    }

    @Test
    fun onlyARealChangeIsAnnounced() {
        Dock.clear()
        val before = Dock.changes.value
        Dock.claim("x", DockCorner.BottomRight, 50)
        Dock.claim("x", DockCorner.BottomRight, 50)
        Dock.release("nobody")
        assertEquals(before + 1, Dock.changes.value)
    }

    @Test
    fun theLogicalEndIsTheRightInALeftToRightApp() {
        assertEquals(DockCorner.BottomRight, Dock.cornerOf(end = true, rtl = false))
        assertEquals(DockCorner.BottomLeft, Dock.cornerOf(end = true, rtl = true))
        assertEquals(DockCorner.BottomLeft, Dock.cornerOf(end = false, rtl = false))
    }
}
