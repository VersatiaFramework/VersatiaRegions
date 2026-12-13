package dev.versatia.regions.geometry

/** A layer as far as nesting goes: its grid and, for each of its regions drawn within another one, that region's id. */
internal class NestedLayer(val name: String, val grid: Grid, val parents: Map<String, String> = emptyMap())

/** A grid cut to the columns it may hold, with the number of columns each of its regions lost. */
internal class Clipped(val grid: Grid, val lost: Map<String, Int>)

/** Keeps the regions that have a parent region within it. See docs/regions.md. */
internal object Nesting {
    /**
     * [grid] without the columns of each region of [parents] that do not lie in its parent in [outer]; the same grid
     * when it loses none.
     */
    fun within(grid: Grid, outer: Grid, parents: Map<String, String>): Clipped {
        val lost = HashMap<String, Int>()
        val clipped = grid.edit {
            for ((key, cells) in grid.chunks) for (cell in 0..<Cells.CELLS) {
                val index = cells[cell]
                if (index == 0) continue
                val x = (Grid.chunkXOf(key) shl 4) + (cell and 15)
                val z = (Grid.chunkZOf(key) shl 4) + (cell shr 4)
                val region = grid.palette[index - 1]
                val parent = parents[region] ?: continue
                if (outer[x, z] == parent) continue
                this[x, z] = null
                lost.merge(region, 1, Int::plus)
            }
        }
        return Clipped(if (lost.isEmpty()) grid else clipped, lost)
    }

    /**
     * The grids that have to change after the regions [changed] of layer [layer] changed their columns ([layers]
     * holding the new grid of that layer), by layer name: those of the regions drawn within one of them, then of the
     * regions drawn within one that lost columns that way, and so on. A layer that loses nothing is left out.
     */
    fun cascade(layers: List<NestedLayer>, layer: String, changed: Set<String>): Map<String, Clipped> {
        val grids = layers.associateTo(HashMap()) { it.name to it.grid }
        val result = LinkedHashMap<String, Clipped>()
        val queue = ArrayDeque(listOf(layer to changed))
        while (queue.isNotEmpty()) {
            val (outer, regions) = queue.removeFirst()
            for (child in layers) {
                val parents = child.parents.filterValues { it in regions }
                if (parents.isEmpty()) continue
                val clipped = within(grids.getValue(child.name), grids.getValue(outer), parents)
                if (clipped.lost.isEmpty()) continue
                grids[child.name] = clipped.grid
                // A layer may hold children of regions of two outer layers
                val before = result[child.name]?.lost.orEmpty()
                result[child.name] = Clipped(clipped.grid, (before.keys + clipped.lost.keys).associateWith { (before[it] ?: 0) + (clipped.lost[it] ?: 0) })
                queue += child.name to clipped.lost.keys
            }
        }
        return result
    }
}
