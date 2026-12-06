package com.heysada.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// The screen's bottom corners, shared by every SDK's floating element (a support launcher, an
// in-app message's floating card, a chat button). Two SDKs in one app each placed theirs in the
// same corner and one covered the other (490: one SDK's launcher over another's floating card).
// Each element claims the space it takes from the bottom edge of its corner; an element asks how
// much of its corner is taken below it and rests above that. The web core's dock, for KMP: one
// object per app, since every product SDK builds on this one core. Nothing here draws. Heights are
// in dp (points on iOS), as every SDK places its views.

/** A bottom corner of the screen, by its physical side (a right-to-left app's "end" is the left). */
public enum class DockCorner { BottomLeft, BottomRight }

public object Dock {
    private class Held(val corner: DockCorner, val height: Int, val rank: Int, val order: Int)

    private val claims = LinkedHashMap<String, Held>()
    private var next = 0
    private val version = MutableStateFlow(0)

    /** Moves on every real change of a claim: collect it to rest again when another element
     * comes, goes or moves. */
    public val changes: StateFlow<Int> = version.asStateFlow()

    /**
     * Claims (or updates) [id]'s space in [corner]: [height] is how far above the corner's bottom
     * edge it reaches (its bottom offset plus its own height). A lower [rank] rests nearer the edge
     * (a launcher that stays, 0; a message that comes and goes, 1); equal ranks keep the order they
     * came in. Announces only a real change.
     */
    public fun claim(id: String, corner: DockCorner, height: Int, rank: Int = 0) {
        val h = maxOf(0, height)
        val held = claims[id]
        if (held?.let { it.corner == corner && it.height == h && it.rank == rank } == true) return
        val order = if (held != null && held.corner == corner) held.order else next++
        claims[id] = Held(corner, h, rank, order)
        version.value++
    }

    /** Gives [id]'s space back (it was dragged away, hidden or removed). */
    public fun release(id: String) {
        if (claims.remove(id) != null) version.value++
    }

    /** How far above [corner]'s bottom edge the elements resting below [id] reach: the highest of
     * the claims that rank below it, or rank the same and came first. 0 when nothing is below. */
    public fun below(id: String, corner: DockCorner, rank: Int = 0): Int {
        val mine = claims[id]?.order ?: Int.MAX_VALUE
        var top = 0
        for ((other, c) in claims) {
            if (other == id || c.corner != corner) continue
            if (c.rank < rank || (c.rank == rank && c.order < mine)) top = maxOf(top, c.height)
        }
        return top
    }

    /** The physical corner of a logical side: the end is the right in a left-to-right app. */
    public fun cornerOf(end: Boolean, rtl: Boolean): DockCorner =
        if (end != rtl) DockCorner.BottomRight else DockCorner.BottomLeft

    /** Every claim gone (tests). */
    public fun clear() {
        claims.clear()
        next = 0
        version.value++
    }
}
