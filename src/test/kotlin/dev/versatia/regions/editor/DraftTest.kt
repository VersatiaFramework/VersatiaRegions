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
    fun `a single column goes, a column off the outline says so`() {
        val draft = Draft()
        draft.add(lineOf(0, 0, 3, 0))
        assertTrue(draft.remove(Columns.key(1, 0)))
        assertFalse(draft.remove(Columns.key(1, 0)))
        assertEquals(setOf(Columns.key(0, 0), Columns.key(2, 0), Columns.key(3, 0)), draft.snapshot())
    }
}
