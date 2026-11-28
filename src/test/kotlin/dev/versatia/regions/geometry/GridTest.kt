package dev.versatia.regions.geometry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class GridTest {
    @Test
    fun `a column holds what was set, negative coordinates included`() {
        val grid = Grid.EMPTY.edit {
            this[0, 0] = "vayron"
            this[-1, -1] = "mildhen"
            this[-17, 33] = "vayron"
        }
        assertEquals("vayron", grid[0, 0])
        assertEquals("mildhen", grid[-1, -1])
        assertEquals("vayron", grid[-17, 33])
        assertNull(grid[1, 0])
        assertEquals(setOf("vayron", "mildhen"), grid.regions)
    }

    @Test
    fun `a chunk all in one region is uniform, one left empty is dropped`() {
        val full = Grid.EMPTY.edit { for (x in 16..31) for (z in 0..15) this[x, z] = "vayron" }
        assertIs<Cells.Uniform>(full.chunks.values.single())
        val emptied = full.edit { for (x in 16..31) for (z in 0..15) this[x, z] = null }
        assertEquals(emptyMap(), emptied.chunks)
        assertEquals(emptySet(), emptied.regions)
    }

    @Test
    fun `an edit leaves the original and shares untouched chunks`() {
        val original = Grid.EMPTY.edit {
            this[0, 0] = "vayron"
            this[100, 100] = "mildhen"
        }
        val edited = original.edit { this[0, 0] = "mildhen" }
        assertEquals("vayron", original[0, 0])
        assertEquals("mildhen", edited[0, 0])
        val far = Grid.chunkKey(6, 6)
        assertSame(original.chunks[far], edited.chunks[far])
    }
}
