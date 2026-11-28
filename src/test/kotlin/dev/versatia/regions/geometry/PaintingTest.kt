package dev.versatia.regions.geometry

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaintingTest {
    /** The outline through [corners], closed back to the first. */
    private fun polygon(vararg corners: Pair<Int, Int>) =
        (corners.toList() + corners.first()).zipWithNext { (x0, z0), (x1, z1) -> lineOf(x0, z0, x1, z1) }.flatten().toSet()

    private fun square(min: Int, max: Int) = polygon(min to min, max to min, max to max, min to max)

    private fun filled(min: Int, max: Int, region: String, grid: Grid = Grid.EMPTY) = grid.edit { for (x in min..max) for (z in min..max) this[x, z] = region }

    private fun columnsOf(area: Area) = buildSet { area.forEach { x, z -> add(x to z) } }

    @Test
    fun `a line steps by sides from end to end`() {
        for ((x1, z1) in listOf(7 to 3, -5 to 9, 0 to -4, 6 to 0, -3 to -3)) {
            val line = lineOf(0, 0, x1, z1)
            assertEquals(Columns.key(0, 0), line.first())
            assertEquals(Columns.key(x1, z1), line.last())
            assertEquals(abs(x1) + abs(z1) + 1, line.size, "to $x1, $z1")
            line.zipWithNext { a, b -> assertEquals(1, abs(Columns.x(a) - Columns.x(b)) + abs(Columns.z(a) - Columns.z(b))) }
        }
    }

    @Test
    fun `a closed outline gives its inside and itself, corners included`() {
        val shape = assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "vayron", square(0, 10), 5, 5))
        assertEquals(121, shape.area.size)
        assertTrue(shape.area.contains(0, 0) && shape.area.contains(10, 10))
        assertEquals(emptyMap(), shape.overlaps)
    }

    @Test
    fun `a diagonal outline lets no fill through`() {
        val diamond = polygon(0 to -8, 8 to 0, 0 to 8, -8 to 0)
        assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "vayron", diamond, 0, 0))
    }

    @Test
    fun `an open outline far from any region is open, a fill on it says so`() {
        val arc = polygon(0 to 0, 10 to 0, 10 to 10) - lineOf(10, 10, 0, 0).toSet()
        assertIs<Painted.Open>(Painting.fill(Grid.EMPTY, "vayron", arc, 8, 2))
        assertEquals(Painted.OnOutline, Painting.fill(Grid.EMPTY, "vayron", square(0, 10), 0, 5))
    }

    @Test
    fun `an outline over another region counts the overlap and either side can be cut`() {
        val grid = filled(0, 9, "mildhen")
        val shape = assertIs<Painted.Shape>(Painting.fill(grid, "vayron", square(5, 14), 12, 12))
        assertEquals(mapOf("mildhen" to 25), shape.overlaps)

        val cutNew = Painting.apply(grid, "vayron", shape.area, cutExisting = false)
        assertEquals("mildhen", cutNew[7, 7])
        assertEquals("vayron", cutNew[10, 10])
        assertEquals(100, cutNew.areaOf("mildhen")!!.size)

        val cutExisting = Painting.apply(grid, "vayron", shape.area, cutExisting = true)
        assertEquals("vayron", cutExisting[7, 7])
        assertEquals(75, cutExisting.areaOf("mildhen")!!.size)
        // The loser's new border is the row next to the winner, one column further into it
        assertEquals("mildhen", cutExisting[4, 7])
    }

    @Test
    fun `an outline drawn up to another region is closed by its border`() {
        val grid = filled(0, 9, "mildhen")
        // A U from the top edge of mildhen around to it again: x 2..7, z 10..15, open towards mildhen
        val u = polygon(2 to 10, 2 to 15, 7 to 15, 7 to 10) - lineOf(7, 10, 2, 10).toSet() + lineOf(2, 10, 2, 10) + lineOf(7, 10, 7, 10)
        val shape = assertIs<Painted.Shape>(Painting.fill(grid, "vayron", u, 4, 12))
        assertEquals(emptyMap(), shape.overlaps)
        val columns = columnsOf(shape.area)
        assertTrue((3 to 10) in columns && (2 to 15) in columns, "$columns")
        assertTrue(columns.none { (_, z) -> z < 10 })
    }

    @Test
    fun `a hole between regions fills with no outline, a fill inside a region names it`() {
        val ring = filled(0, 10, "mildhen").edit { for (x in 3..7) for (z in 3..7) this[x, z] = null }
        val shape = assertIs<Painted.Shape>(Painting.fill(ring, "vayron", emptySet(), 5, 5))
        assertEquals(25, shape.area.size)
        assertEquals(Painted.InRegion("mildhen"), Painting.fill(ring, "vayron", emptySet(), 1, 1))
    }

    @Test
    fun `growing a region by an arc on its own border needs no closed outline`() {
        val grid = filled(0, 9, "vayron")
        val arc = polygon(3 to 9, 3 to 13, 6 to 13, 6 to 9) - lineOf(6, 9, 3, 9).toSet()
        val shape = assertIs<Painted.Shape>(Painting.fill(grid, "vayron", arc, 4, 11))
        val grown = Painting.apply(grid, "vayron", shape.area, cutExisting = false)
        assertEquals("vayron", grown[5, 12])
        assertNull(grown[7, 12])
    }

    @Test
    fun `cutting a region apart or away is reported`() {
        val grid = filled(0, 9, "mildhen")
        val band = grid.edit { for (x in 0..9) for (z in 4..5) this[x, z] = "vayron" }
        assertEquals(mapOf("mildhen" to 2), Painting.broken(band, setOf("mildhen", "vayron")))
        val gone = filled(0, 9, "vayron", grid)
        assertEquals(mapOf("mildhen" to 0), Painting.broken(gone, setOf("mildhen", "vayron")))
    }
}
