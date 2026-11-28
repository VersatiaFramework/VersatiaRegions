package dev.versatia.regions.geometry

/**
 * Which region of one layer each column (x, z) lies in, chunk by chunk: per column an index into [palette], counted
 * from 1, 0 for none. Immutable, so any thread reads it; [edit] makes a changed copy sharing the untouched chunks.
 */
internal class Grid(val palette: List<String>, val chunks: Map<Long, Cells>) {
    operator fun get(x: Int, z: Int) = chunks[chunkKey(x shr 4, z shr 4)]?.get(cellOf(x, z))?.takeIf { it != 0 }?.let { palette[it - 1] }

    /** The regions at least one column lies in. */
    val regions: Set<String> by lazy { chunks.values.flatMapTo(HashSet()) { it.indices() }.mapTo(HashSet()) { palette[it - 1] } }

    /** Whether ([x], [z]) lies in a region and touches by a side a column of another region or of none: its border, which belongs to it. */
    fun isBorder(x: Int, z: Int): Boolean {
        val region = this[x, z] ?: return false
        return (0..3).any { this[x + SIDE_X[it], z + SIDE_Z[it]] != region }
    }

    /** The chunks holding any region, null when none does. */
    val bounds: Box? by lazy { boxOf(chunks.keys) }

    /** The columns of [region], null when none lies in it. */
    fun areaOf(region: String): Area? {
        val index = palette.indexOf(region) + 1
        if (index == 0) return null
        val holding = chunks.filterValues { index in it.indices() }
        val area = Area(boxOf(holding.keys) ?: return null)
        for ((key, cells) in holding) {
            val baseX = chunkXOf(key) shl 4
            val baseZ = chunkZOf(key) shl 4
            for (cell in 0..<Cells.CELLS) if (cells[cell] == index) area.add(baseX + (cell and 15), baseZ + (cell shr 4))
        }
        return area
    }

    /** The border columns of [region] (see [isBorder]). */
    fun borderOf(region: String): Set<Long> {
        val border = HashSet<Long>()
        areaOf(region)?.forEach { x, z -> if (isBorder(x, z)) border += Columns.key(x, z) }
        return border
    }

    fun edit(changes: GridEdit.() -> Unit) = GridEdit(this).apply(changes).build()

    private fun boxOf(chunkKeys: Collection<Long>) = Box.around(chunkKeys)?.let { Box(it.minX shl 4, it.minZ shl 4, (it.maxX shl 4) + 15, (it.maxZ shl 4) + 15) }

    companion object {
        val EMPTY = Grid(emptyList(), emptyMap())

        fun chunkKey(chunkX: Int, chunkZ: Int) = Columns.key(chunkX, chunkZ)

        fun chunkXOf(key: Long) = Columns.x(key)

        fun chunkZOf(key: Long) = Columns.z(key)

        fun cellOf(x: Int, z: Int) = (z and 15) shl 4 or (x and 15)
    }
}

/** The columns of one chunk: all in one region, or each in its own. */
internal sealed interface Cells {
    operator fun get(cell: Int): Int

    fun indices(): Set<Int>

    fun toArray(): ShortArray

    /** Every column of the chunk lies in the region [index], never 0. */
    data class Uniform(val index: Int) : Cells {
        override fun get(cell: Int) = index

        override fun indices() = setOf(index)

        override fun toArray() = ShortArray(CELLS) { index.toShort() }
    }

    class Mixed(private val cells: ShortArray) : Cells {
        override fun get(cell: Int) = cells[cell].toInt()

        override fun indices() = cells.filter { it.toInt() != 0 }.mapTo(HashSet()) { it.toInt() }

        override fun toArray() = cells.copyOf()
    }

    companion object {
        const val CELLS = 256

        /** The cells [indices] hold, null when they hold no region. */
        fun of(indices: ShortArray): Cells? {
            val first = indices[0]
            return when {
                indices.any { it != first } -> Mixed(indices)
                first.toInt() == 0 -> null
                else -> Uniform(first.toInt())
            }
        }
    }
}

/** Changes of a [Grid]: a column set to a region or to none. */
internal class GridEdit(private val grid: Grid) {
    private val palette = grid.palette.toMutableList()
    private val indexOf = palette.withIndex().associateTo(HashMap()) { (index, id) -> id to index + 1 }
    private val touched = HashMap<Long, ShortArray>()

    operator fun set(x: Int, z: Int, region: String?) {
        val index = if (region == null) 0 else indexOf.getOrPut(region) {
            check(palette.size < Short.MAX_VALUE) { "A layer holds at most ${Short.MAX_VALUE} regions" }
            palette += region
            palette.size
        }
        val key = Grid.chunkKey(x shr 4, z shr 4)
        touched.getOrPut(key) { grid.chunks[key]?.toArray() ?: ShortArray(Cells.CELLS) }[Grid.cellOf(x, z)] = index.toShort()
    }

    fun build(): Grid {
        val chunks = HashMap(grid.chunks)
        for ((key, indices) in touched) {
            val cells = Cells.of(indices)
            if (cells == null) chunks.remove(key) else chunks[key] = cells
        }
        return Grid(palette.toList(), chunks)
    }
}
