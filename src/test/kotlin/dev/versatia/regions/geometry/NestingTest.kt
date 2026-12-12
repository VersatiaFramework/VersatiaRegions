package dev.versatia.regions.geometry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NestingTest {
    private fun filled(minX: Int, maxX: Int, region: String, grid: Grid = Grid.EMPTY) =
        grid.edit { for (x in minX..maxX) for (z in 0..9) this[x, z] = region }

    @Test
    fun `columns outside the parent are lost, counted per region`() {
        val outer = filled(0, 9, "city")
        val inner = filled(10, 19, "docks", filled(0, 9, "market"))
        val clipped = Nesting.within(inner, outer, "city")
        assertEquals(mapOf("docks" to 100), clipped.lost)
        assertEquals(setOf("market"), clipped.grid.regions)
        assertSame(clipped.grid, Nesting.within(clipped.grid, outer, "city").grid)
    }

    @Test
    fun `a change goes down through every layer drawn within`() {
        val layers = listOf(
            NestedLayer("places", filled(0, 4, "city"), null),
            NestedLayer("quarters", filled(0, 9, "market"), "city"),
            NestedLayer("stalls", filled(3, 9, "stall"), "market"),
            NestedLayer("other", filled(0, 9, "forest"), null),
        )
        val cut = Nesting.cascade(layers, "places", setOf("city"))
        assertEquals(listOf("quarters", "stalls"), cut.keys.toList())
        assertEquals(mapOf("market" to 50), cut.getValue("quarters").lost)
        assertEquals(mapOf("stall" to 50), cut.getValue("stalls").lost)
    }

    @Test
    fun `a parent with no column left empties the layers within`() {
        val layers = listOf(NestedLayer("places", Grid.EMPTY, null), NestedLayer("quarters", filled(0, 9, "market"), "city"))
        assertTrue(Nesting.cascade(layers, "places", setOf("city")).getValue("quarters").grid.regions.isEmpty())
    }

    @Test
    fun `a fill is cut to the columns it may hold`() {
        val outline = (lineOf(0, 0, 9, 0) + lineOf(9, 0, 9, 9) + lineOf(9, 9, 0, 9) + lineOf(0, 9, 0, 0)).toSet()
        val shape = assertIs<Painted.Shape>(Painting.fill(Grid.EMPTY, "market", outline) { x, _ -> x < 5 })
        assertEquals(50, shape.area.size)
        assertIs<Painted.Outside>(Painting.fill(Grid.EMPTY, "market", outline) { x, _ -> x > 20 })
    }
}
