package dev.versatia.regions.geometry

/** What a fill from a column comes to. */
internal sealed interface Painted {
    /** The shape a fill encloses, with the columns of the outline around it; [overlaps] counts its columns in each other region of the layer. */
    class Shape(val area: Area, val overlaps: Map<String, Int>) : Painted

    /** Neither the outline nor the outline with the regions of the layer closes the shape: the fill got out at ([x], [z]). */
    data class Open(val x: Int, val z: Int) : Painted

    /** The column filled from lies in [region] and no outline closes a shape around it. */
    data class InRegion(val region: String) : Painted

    /** The column filled from is part of the outline. */
    data object OnOutline : Painted

    /** The fill would cover a box of [columns] columns, more than [Painting.MAX_COLUMNS]. */
    data class TooLarge(val columns: Long) : Painted
}

/**
 * Turns an outline into the shape of a region. A fill from a column first stops only at the outline; when that shape is
 * open, it stops at the outline and at every region of the layer too, so that an outline drawn up to other regions is
 * closed by their borders. See docs/regions.md.
 */
internal object Painting {
    const val MAX_COLUMNS = 1L shl 28

    /** The shape a fill from ([x], [z]) gives [target] in [grid], [outline] being the columns drawn for it. */
    fun fill(grid: Grid, target: String, outline: Set<Long>, x: Int, z: Int): Painted {
        if (Columns.key(x, z) in outline) return Painted.OnOutline
        val drawn = Box.around(outline)
        if (drawn != null) {
            when (val inside = flood(x, z, drawn.grown(1)) { wx, wz -> Columns.key(wx, wz) in outline }) {
                is Flood.Closed -> {
                    val shape = withOutline(inside.area, outline) { true }
                    return Painted.Shape(shape, overlapsOf(grid, target, shape))
                }
                is Flood.TooLarge -> return Painted.TooLarge(inside.columns)
                is Flood.Open -> Unit
            }
        }
        grid[x, z]?.let { return Painted.InRegion(it) }
        val box = (grid.bounds?.plus(drawn) ?: drawn ?: return Painted.Open(x, z)).grown(1)
        return when (val inside = flood(x, z, box) { wx, wz -> Columns.key(wx, wz) in outline || grid[wx, wz] != null }) {
            is Flood.Closed -> Painted.Shape(withOutline(inside.area, outline) { grid[Columns.x(it), Columns.z(it)].let { region -> region == null || region == target } }, emptyMap())
            is Flood.Open -> Painted.Open(inside.x, inside.z)
            is Flood.TooLarge -> Painted.TooLarge(inside.columns)
        }
    }

    /**
     * [grid] with [shape] given to [target]: with [cutExisting] the other regions lose the columns they share with it,
     * otherwise the shape leaves them out.
     */
    fun apply(grid: Grid, target: String, shape: Area, cutExisting: Boolean) = grid.edit {
        shape.forEach { x, z ->
            val there = grid[x, z]
            if (cutExisting || there == null || there == target) this[x, z] = target
        }
    }

    /** The regions of [regions] that [grid] leaves with no column (0) or in several pieces (their number). */
    fun broken(grid: Grid, regions: Set<String>) = regions.associateWith { grid.areaOf(it)?.pieces() ?: 0 }.filterValues { it != 1 }

    private fun overlapsOf(grid: Grid, target: String, shape: Area): Map<String, Int> {
        val overlaps = HashMap<String, Int>()
        shape.forEach { x, z -> grid[x, z]?.takeIf { it != target }?.let { overlaps.merge(it, 1, Int::plus) } }
        return overlaps
    }

    /** [filled] with the columns of [outline] touching it, diagonally included, so that the corners stay; only those [keep] accepts. */
    private fun withOutline(filled: Area, outline: Set<Long>, keep: (Long) -> Boolean): Area {
        val shape = Area(filled.box)
        filled.forEach(shape::add)
        for (column in outline) {
            val x = Columns.x(column)
            val z = Columns.z(column)
            if (shape.box.contains(x, z) && keep(column) && (-1..1).any { dx -> (-1..1).any { dz -> filled.contains(x + dx, z + dz) } }) shape.add(x, z)
        }
        return shape
    }

    private sealed interface Flood {
        class Closed(val area: Area) : Flood

        data class Open(val x: Int, val z: Int) : Flood

        data class TooLarge(val columns: Long) : Flood
    }

    /** Fills from ([x], [z]) by sides, never into a column [isWall] holds; open once it reaches the edge of [box]. */
    private fun flood(x: Int, z: Int, box: Box, isWall: (Int, Int) -> Boolean): Flood {
        if (box.columns > MAX_COLUMNS) return Flood.TooLarge(box.columns)
        if (!box.contains(x, z) || box.isEdge(x, z)) return Flood.Open(x, z)
        val area = Area(box)
        area.add(x, z)
        val stack = IntStack().apply { push(area.indexOf(x, z)) }
        while (stack.isNotEmpty()) {
            val index = stack.pop()
            val cx = box.minX + index % box.width
            val cz = box.minZ + index / box.width
            for (side in 0..3) {
                val nx = cx + SIDE_X[side]
                val nz = cz + SIDE_Z[side]
                if (area.contains(nx, nz) || isWall(nx, nz)) continue
                if (box.isEdge(nx, nz)) return Flood.Open(nx, nz)
                area.add(nx, nz)
                stack.push(area.indexOf(nx, nz))
            }
        }
        return Flood.Closed(area)
    }
}
