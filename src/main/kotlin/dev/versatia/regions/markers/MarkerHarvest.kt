package dev.versatia.regions.markers

import dev.versatia.regions.geometry.Cells
import dev.versatia.regions.geometry.Grid
import org.bukkit.Material

/**
 * What the chunks read so far for [import] mark: per layer, the region of each column, chunk by chunk, and the blocks
 * marking no region where one could lie. Not thread-safe.
 */
internal class MarkerHarvest(private val import: MarkerImport) {
    /** Per layer, per block and per number of the region of the layer before it lies within (0 for any), the number of the region it marks, from 1. */
    private val marks = import.layers.mapIndexed { position, layer ->
        val outer = import.layers.getOrNull(position - 1)
        val marks = HashMap<Material, HashMap<Int, Int>>()
        for ((number, region) in layer.regions.withIndex()) {
            val within = region.within?.let { id -> outer!!.regions.indexOfFirst { it.id == id } + 1 } ?: 0
            for (block in region.blocks) marks.getOrPut(block, ::HashMap)[within] = number + 1
        }
        marks
    }

    /** Per layer, per chunk key of [Grid], the number of the region each of its columns lies in, 0 for none. */
    private val chunks = List(import.layers.size) { HashMap<Long, ShortArray>() }

    /** Per layer, the number of columns of each region, by its number. */
    private val columns = import.layers.map { IntArray(it.regions.size + 1) }

    /**
     * Per layer, the columns where a block other than air and bedrock marks no region: by the number of the region of the
     * layer before they lie in, 0 for the outermost layer, and the block.
     */
    private val unmarked = List(import.layers.size) { HashMap<Pair<Int, Material>, Int>() }

    /** Reads the chunk ([chunkX], [chunkZ]), whose block at (x, y, z) inside it, x and z from 0 to 15, is [blockAt]. */
    fun read(chunkX: Int, chunkZ: Int, blockAt: (Int, Int, Int) -> Material) {
        val numbers = IntArray(import.layers.size)
        for (cell in 0..<Cells.CELLS) {
            val x = cell and 15
            val z = cell shr 4
            if (import.bounds?.holds((chunkX shl 4) + x, (chunkZ shl 4) + z) == false) continue
            for ((position, layer) in import.layers.withIndex()) {
                val outer = if (position == 0) 0 else numbers[position - 1]
                val block = blockAt(x, layer.y, z)
                val marked = marks[position][block]
                val number = marked?.get(outer) ?: marked?.get(0) ?: 0
                numbers[position] = number
                if (number == 0) {
                    if ((position == 0 || outer != 0) && block !in UNMARKING) unmarked[position].merge(outer to block, 1, Int::plus)
                    continue
                }
                chunks[position].getOrPut(Grid.chunkKey(chunkX, chunkZ)) { ShortArray(Cells.CELLS) }[cell] = number.toShort()
                columns[position][number]++
            }
        }
    }

    /** How many columns region [number] (from 1) of the layer at [position] has. */
    fun columnsOf(position: Int, number: Int) = columns[position][number]

    /** The blocks marking no region in the layer at [position], with their region of the layer before (null for none) and columns, the most first. */
    fun unmarked(position: Int): List<Triple<MarkerRegion?, Material, Int>> = unmarked[position].entries
        .sortedByDescending { it.value }
        .map { (key, count) -> Triple(import.layers.getOrNull(position - 1)?.regions?.getOrNull(key.first - 1), key.second, count) }

    /** [base] with every column the layer at [position] marks put into its region, the other columns as they are. */
    fun gridOf(position: Int, base: Grid): Grid {
        val regions = import.layers[position].regions
        return base.edit {
            for ((key, numbers) in chunks[position]) {
                val baseX = Grid.chunkXOf(key) shl 4
                val baseZ = Grid.chunkZOf(key) shl 4
                for (cell in 0..<Cells.CELLS) {
                    val number = numbers[cell].toInt()
                    if (number != 0) this[baseX + (cell and 15), baseZ + (cell shr 4)] = regions[number - 1].id
                }
            }
        }
    }

    private companion object {
        /** The blocks found under a map that is not marked. */
        val UNMARKING = setOf(Material.AIR, Material.CAVE_AIR, Material.VOID_AIR, Material.BEDROCK)
    }
}
