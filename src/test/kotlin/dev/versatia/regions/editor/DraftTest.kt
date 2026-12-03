package dev.versatia.regions.editor

import dev.versatia.regions.geometry.Columns
import dev.versatia.regions.geometry.lineOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DraftTest {
    @Test
    fun `removing the lines through a column keeps what other lines hold`() {
        val draft = Draft()
        draft.add(lineOf(0, 0, 5, 0))
        draft.add(lineOf(5, 0, 5, 5))
        draft.add(listOf(Columns.key(9, 9)))
        assertEquals(12, draft.size)

        assertTrue(draft.removeLinesThrough(Columns.key(2, 0)))
        assertTrue(Columns.key(5, 0) in draft, "the corner the other line holds stays")
        assertFalse(Columns.key(4, 0) in draft)
        assertEquals(7, draft.size)
        assertFalse(draft.removeLinesThrough(Columns.key(2, 0)))
    }

    @Test
    fun `a side of the saved border goes between the corners other sides go on from`() {
        val draft = Draft()
        // The border of the square 0..4
        draft.reset((0..4).flatMap { x -> (0..4).map { z -> x to z } }.filter { (x, z) -> x in listOf(0, 4) || z in listOf(0, 4) }.map { (x, z) -> Columns.key(x, z) }.toSet())
        assertEquals(16, draft.size)

        assertTrue(draft.removeSideThrough(Columns.key(2, 0)))
        assertEquals(13, draft.size)
        assertTrue(Columns.key(0, 0) in draft && Columns.key(4, 0) in draft, "the corners stay")
        assertFalse(Columns.key(1, 0) in draft || Columns.key(3, 0) in draft)

        assertTrue(draft.removeSideThrough(Columns.key(0, 0)), "a corner clicked goes with a side through it")
        assertFalse(Columns.key(0, 0) in draft)
        assertFalse(draft.removeSideThrough(Columns.key(2, 0)), "a column gone is on no side")
        assertFalse(draft.removeSideThrough(Columns.key(9, 9)))
    }

    @Test
    fun `a stepped side goes whole, as a straight one does`() {
        for ((rise, run) in listOf(1 to 2, 1 to 3, 3 to 7, 2 to 3)) {
            // A right triangle whose long side climbs rise columns for every run columns
            val width = 21
            val draft = Draft()
            draft.reset(borderOf((0..width).flatMap { x -> (0..x * rise / run).map { z -> x to z } }.toSet()))
            val long = (0..width).map { x -> Columns.key(x, x * rise / run) }
            val slope = "$rise:$run"

            assertTrue(draft.removeSideThrough(long[width / 2]))
            // Near the sharp corner the long side and the bottom one share columns
            for (column in long.drop(4).dropLast(1)) assertFalse(column in draft, "${Columns.x(column)}, ${Columns.z(column)} of the long side stays at $slope")
            assertTrue(long.last() in draft, "the corner the upright side goes on from stays at $slope")
            assertTrue(Columns.key(width, 1) in draft && Columns.key(width / 2, 0) in draft, "the other sides stay at $slope")
        }
    }

    @Test
    fun `a single column goes, a column off the outline says so`() {
        val draft = Draft()
        draft.add(lineOf(0, 0, 3, 0))
        assertTrue(draft.remove(Columns.key(1, 0)))
        assertFalse(draft.remove(Columns.key(1, 0)))
        assertEquals(setOf(Columns.key(0, 0), Columns.key(2, 0), Columns.key(3, 0)), draft.snapshot())
    }

    /** The columns of [area] with a side outside it, as `Grid.borderOf` finds them. */
    private fun borderOf(area: Set<Pair<Int, Int>>) =
        area.filter { (x, z) -> listOf(x + 1 to z, x - 1 to z, x to z + 1, x to z - 1).any { it !in area } }.map { (x, z) -> Columns.key(x, z) }.toSet()
}
