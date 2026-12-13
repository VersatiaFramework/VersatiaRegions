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
    fun `each region keeps to its own parent, others stay anywhere`() {
        val outer = filled(10, 19, "docks", filled(0, 9, "city"))
        val inner = filled(20, 29, "camp", filled(10, 19, "pier", filled(0, 9, "market")))
        val clipped = Nesting.within(inner, outer, mapOf("market" to "docks", "pier" to "docks"))
        assertEquals(mapOf("market" to 100), clipped.lost)
        assertEquals(setOf("pier", "camp"), clipped.grid.regions)
        assertSame(clipped.grid, Nesting.within(clipped.grid, outer, mapOf("pier" to "docks")).grid)
    }

    @Test
    fun `a change goes down through every region drawn within`() {
        val layers = listOf(
            NestedLayer("places", filled(0, 4, "city")),
            NestedLayer("quarters", filled(10, 19, "camp", filled(0, 9, "market")), mapOf("market" to "city")),
            NestedLayer("stalls", filled(3, 9, "stall"), mapOf("stall" to "market")),
        )
        val cut = Nesting.cascade(layers, "places", setOf("city"))
        assertEquals(listOf("quarters", "stalls"), cut.keys.toList())
        assertEquals(mapOf("market" to 50), cut.getValue("quarters").lost)
        assertEquals(mapOf("stall" to 50), cut.getValue("stalls").lost)
    }

    @Test
    fun `a parent with no column left empties its children`() {
        val layers = listOf(NestedLayer("places", Grid.EMPTY), NestedLayer("quarters", filled(0, 9, "market"), mapOf("market" to "city")))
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
