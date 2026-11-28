package dev.versatia.regions.markers

import dev.versatia.regions.geometry.Grid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration

class MarkerHarvestTest {
    private fun import(yaml: String) = MarkerImport.read(YamlConfiguration().apply { loadFromString(yaml) })

    private val nested = import(
        """
        world: world
        layers:
          lands:
            y: 0
            regions:
              north: { blocks: [STONE] }
              south: { blocks: [DIRT] }
          places:
            y: 1
            regions:
              north-ruins: { within: north, blocks: [BONE_BLOCK] }
              south-ruins: { within: south, blocks: [BONE_BLOCK] }
        """.trimIndent(),
    )

    /** A chunk whose columns with x below 8 hold [west] at y 0 and the others [east], with bone blocks at y 1 everywhere. */
    private fun MarkerHarvest.readHalves(west: Material, east: Material) =
        read(0, 0) { x, y, _ -> if (y == 1) Material.BONE_BLOCK else if (x < 8) west else east }

    @Test
    fun `a block marks the region of the layer within the region around it`() {
        val harvest = MarkerHarvest(nested)
        harvest.readHalves(Material.STONE, Material.DIRT)
        val places = harvest.gridOf(1, Grid.EMPTY)
        assertEquals("north-ruins", places[0, 0])
        assertEquals("south-ruins", places[15, 15])
        assertEquals(128, harvest.columnsOf(0, 1))
        assertEquals(128, harvest.columnsOf(1, 2))
    }

    @Test
    fun `bedrock and unmarked columns lie in no region, nor do those within them`() {
        val harvest = MarkerHarvest(nested)
        harvest.readHalves(Material.BEDROCK, Material.GLASS)
        assertNull(harvest.gridOf(0, Grid.EMPTY)[0, 0])
        assertNull(harvest.gridOf(1, Grid.EMPTY)[15, 0])
        // Bedrock is no marker at all; a block within no region of the layer before is not reported either
        assertEquals(listOf(Triple(null, Material.GLASS, 128)), harvest.unmarked(0))
        assertEquals(emptyList(), harvest.unmarked(1))
    }

    @Test
    fun `a block marking no region within its region is reported with it`() {
        val harvest = MarkerHarvest(nested)
        harvest.read(0, 0) { _, y, _ -> if (y == 0) Material.STONE else Material.GLASS }
        val (within, block, columns) = harvest.unmarked(1).single()
        assertEquals("north", within?.id)
        assertEquals(Material.GLASS, block)
        assertEquals(256, columns)
    }

    @Test
    fun `only columns within the bounds are read`() {
        val bounded = import("world: world\nbounds: { min-x: 0, min-z: 0, max-x: 3, max-z: 15 }\nlayers:\n  lands:\n    y: 0\n    regions:\n      north: { blocks: [STONE] }")
        val harvest = MarkerHarvest(bounded)
        harvest.read(0, 0) { _, _, _ -> Material.STONE }
        assertEquals(64, harvest.columnsOf(0, 1))
        assertEquals("north", harvest.gridOf(0, Grid.EMPTY)[3, 0])
        assertNull(harvest.gridOf(0, Grid.EMPTY)[4, 0])
    }

    @Test
    fun `the columns go over those of the grid, the others staying`() {
        val harvest = MarkerHarvest(nested)
        harvest.read(1, 0) { _, _, _ -> Material.STONE }
        val base = Grid.EMPTY.edit {
            this[0, 0] = "old"
            this[16, 0] = "old"
        }
        val grid = harvest.gridOf(0, base)
        assertEquals("old", grid[0, 0])
        assertEquals("north", grid[16, 0])
    }

    @Test
    fun `a file naming one block for two regions anywhere in a layer is refused`() {
        assertFailsWith<IllegalArgumentException> { import("world: w\nlayers:\n  a:\n    y: 0\n    regions:\n      x: { blocks: [STONE] }\n      y: { blocks: [STONE] }") }
        assertFailsWith<IllegalArgumentException> {
            import("world: w\nlayers:\n  a:\n    y: 0\n    regions:\n      x: { blocks: [STONE] }\n  b:\n    y: 1\n    regions:\n      y: { within: x, blocks: [DIRT] }\n      z: { blocks: [DIRT] }")
        }
    }

    @Test
    fun `a file whose region lies within no region of the layer before, or is marked by bedrock, is refused`() {
        assertFailsWith<IllegalArgumentException> { import("world: w\nlayers:\n  a:\n    y: 0\n    regions:\n      x: { within: nowhere, blocks: [STONE] }") }
        assertFailsWith<IllegalArgumentException> { import("world: w\nlayers:\n  a:\n    y: 0\n    regions:\n      x: { blocks: [BEDROCK] }") }
    }
}
