package dev.versatia.regions.geometry

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaintingTest {
    /** The outline through [corners], closed back to the first. */
    private fun polygon(vararg corners: Pair<Int, Int>) =
        (corners.toList() + corners.first()).zipWithNext { (x0, z0), (x1, z1) -> lineOf(x0, z0, x1, z1) }.flatten().toSet()

    /** The outline through [corners], not closed. */
    private fun path(vararg corners: Pair<Int, Int>) = corners.toList().zipWithNext { (x0, z0), (x1, z1) -> lineOf(x0, z0, x1, z1) }.flatten().toSet()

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
        val shape = assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "vayron", square(0, 10)))
        assertTrue(shape.closed)
        assertEquals(121, shape.area.size)
        assertTrue(shape.area.contains(0, 0) && shape.area.contains(10, 10))
        assertEquals(emptyMap(), shape.overlaps)
    }

    @Test
    fun `a diagonal outline lets no fill through`() {
        val shape = assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "vayron", polygon(0 to -8, 8 to 0, 0 to 8, -8 to 0)))
        assertTrue(shape.closed && shape.area.contains(0, 0))
    }

    @Test
    fun `an outline enclosing nothing is the outline alone, no outline is nothing`() {
        val arc = path(0 to 0, 10 to 0, 10 to 10)
        val shape = assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "vayron", arc))
        assertFalse(shape.closed)
        assertEquals(arc.size, shape.area.size)
        assertEquals(Painted.Empty, Painting.fill(Grid.EMPTY, "vayron", emptySet()))
    }

    @Test
    fun `an outline over another region counts the overlap and either side can be cut`() {
        val grid = filled(0, 9, "mildhen")
        val shape = assertIs<Painted.Shape>(Painting.fill(grid, "vayron", square(5, 14)))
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
        // A U from the top edge of mildhen around to it again, open towards mildhen
        val shape = assertIs<Painted.Shape>(Painting.fill(grid, "vayron", path(2 to 10, 2 to 15, 7 to 15, 7 to 10)))
        assertTrue(shape.closed)
        assertEquals(emptyMap(), shape.overlaps)
        val columns = columnsOf(shape.area)
        assertTrue((3 to 10) in columns && (4 to 12) in columns && (2 to 15) in columns, "$columns")
        assertTrue(columns.none { (_, z) -> z < 10 })
    }

    /** The fill of the region [id] of [grid] being edited: its saved border, with [drawn] added and [removed] taken out. */
    private fun edited(grid: Grid, id: String, drawn: Set<Long> = emptySet(), removed: Set<Long> = emptySet()): Painted {
        val saved = grid.borderOf(id)
        return Painting.fill(grid, id, saved + drawn - removed, saved)
    }

    @Test
    fun `an unchanged outline of a region gives the region again`() {
        val grid = filled(0, 9, "vayron")
        val shape = assertIs<Painted.Shape>(edited(grid, "vayron"))
        assertEquals(100, Painting.apply(grid, "vayron", shape.area, cutExisting = false).areaOf("vayron")!!.size)
    }

    @Test
    fun `an arc out of the edited region and back adds what it lacks`() {
        val grid = filled(0, 9, "karhan")
        val shape = assertIs<Painted.Shape>(edited(grid, "karhan", drawn = path(8 to 3, 14 to 3, 14 to 6, 8 to 6)))
        assertEquals(emptyMap(), shape.overlaps)
        val grown = Painting.apply(grid, "karhan", shape.area, cutExisting = false)
        assertEquals("karhan", grown[12, 4])
        assertEquals("karhan", grown[14, 6])
        assertEquals("karhan", grown[2, 2])
        assertNull(grown[15, 4])
        assertNull(grown[12, 2])
    }

    @Test
    fun `a border removed and closed again inside cuts the region down`() {
        val grid = filled(0, 9, "karhan")
        // The right side of the border goes, a line at x 5 closes the outline again
        val removed = grid.borderOf("karhan").filter { Columns.x(it) > 5 }.toSet()
        val shape = assertIs<Painted.Shape>(edited(grid, "karhan", drawn = lineOf(5, 0, 5, 9).toSet(), removed = removed))
        val cut = Painting.apply(grid, "karhan", shape.area, cutExisting = false)
        assertEquals("karhan", cut[3, 4])
        assertEquals("karhan", cut[5, 4])
        assertNull(cut[7, 4])
        assertEquals(60, cut.areaOf("karhan")!!.size)
    }

    @Test
    fun `holes and enclaves the saved border encloses stay out`() {
        val grid = filled(0, 9, "karhan").edit {
            for (x in 3..4) for (z in 3..4) this[x, z] = null
            for (x in 6..7) for (z in 6..7) this[x, z] = "town"
        }
        val shape = assertIs<Painted.Shape>(edited(grid, "karhan"))
        assertEquals(emptyMap(), shape.overlaps)
        val again = Painting.apply(grid, "karhan", shape.area, cutExisting = false)
        assertNull(again[3, 3])
        assertEquals("town", again[6, 6])
        assertEquals(92, again.areaOf("karhan")!!.size)
    }

    @Test
    fun `the middle of an area is its column nearest to its mean, inside even a ring`() {
        assertEquals(Columns.key(4, 4), filled(0, 9, "vayron").areaOf("vayron")!!.middle())
        val ring = Grid.EMPTY.edit { for (column in square(0, 10)) this[Columns.x(column), Columns.z(column)] = "ring" }.areaOf("ring")!!
        val middle = ring.middle()!!
        assertTrue(ring.contains(middle), "${Columns.x(middle)}, ${Columns.z(middle)}")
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
