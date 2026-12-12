package dev.versatia.regions.geometry

/** A layer as far as nesting goes: its grid and, for a layer drawn only within a region, that region's id. */
internal class NestedLayer(val name: String, val grid: Grid, val parent: String?)

/** A grid cut to the columns it may hold, with the number of columns each of its regions lost. */
internal class Clipped(val grid: Grid, val lost: Map<String, Int>)

/** Keeps the layers that have a parent region within it. See docs/regions.md. */
internal object Nesting {
    /** [grid] without the columns that do not lie in [parent] of [outer]; the same grid when it loses none. */
    fun within(grid: Grid, outer: Grid, parent: String): Clipped {
        val lost = HashMap<String, Int>()
        val clipped = grid.edit {
            for ((key, cells) in grid.chunks) for (cell in 0..<Cells.CELLS) {
                val index = cells[cell]
                if (index == 0) continue
                val x = (Grid.chunkXOf(key) shl 4) + (cell and 15)
                val z = (Grid.chunkZOf(key) shl 4) + (cell shr 4)
                if (outer[x, z] == parent) continue
                this[x, z] = null
                lost.merge(grid.palette[index - 1], 1, Int::plus)
            }
        }
        return Clipped(if (lost.isEmpty()) grid else clipped, lost)
    }

    /**
     * The grids that have to change after the regions [changed] of layer [layer] changed their columns ([layers]
     * holding the new grid of that layer), by layer name: the layers drawn within one of them, then those drawn within
     * a region that lost columns that way, and so on. A layer that loses nothing is left out.
     */
    fun cascade(layers: List<NestedLayer>, layer: String, changed: Set<String>): Map<String, Clipped> {
        val grids = layers.associateTo(HashMap()) { it.name to it.grid }
        val result = LinkedHashMap<String, Clipped>()
        val queue = ArrayDeque(listOf(layer to changed))
        while (queue.isNotEmpty()) {
            val (outer, regions) = queue.removeFirst()
            for (child in layers) {
                val parent = child.parent?.takeIf { it in regions } ?: continue
                val clipped = within(grids.getValue(child.name), grids.getValue(outer), parent)
                if (clipped.lost.isEmpty()) continue
                grids[child.name] = clipped.grid
                result[child.name] = clipped
                queue += child.name to clipped.lost.keys
            }
        }
        return result
    }
}
