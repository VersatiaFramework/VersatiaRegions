package dev.versatia.regions.geometry

/** What the outline drawn for a region comes to. */
internal sealed interface Painted {
    /**
     * The region's new columns: the outline and what it encloses. [closed] is false when it encloses nothing, so that the
     * shape is the outline alone; [overlaps] counts its columns in each other region of the layer.
     */
    class Shape(val area: Area, val overlaps: Map<String, Int>, val closed: Boolean) : Painted

    /** The shape lies wholly outside the region its layer is drawn within. */
    data object Outside : Painted

    /** No outline is drawn. */
    data object Empty : Painted

    /** Working the shape out would cover a box of [columns] columns, more than [Painting.MAX_COLUMNS]. */
    data class TooLarge(val columns: Long) : Painted
}

/**
 * Turns an outline into the new shape of a region, wherever the builder looks: the outline itself and every area it
 * encloses; when it encloses none by itself, every area it closes against the other regions of the layer, so that an
 * outline drawn up to them ends at their borders. The outline starts as the region's saved border, so the shape replaces
 * the region: what the builder removed of the border and closed again inside is no longer the region's. Holes and
 * enclaves of other regions that the saved border enclosed stay out. See docs/regions.md.
 */
internal object Painting {
    const val MAX_COLUMNS = 1L shl 28

    /**
     * The shape [outline], the columns drawn for [target] starting from its border [saved], gives it in [grid], cut to
     * the columns [allowed] holds.
     */
    fun fill(grid: Grid, target: String, outline: Set<Long>, saved: Set<Long> = emptySet(), allowed: (Int, Int) -> Boolean = { _, _ -> true }): Painted {
        val drawn = Box.around(outline) ?: return Painted.Empty
        val alone = drawn.grown(1)
        var inside = enclosed(outline, alone) { x, z -> Columns.key(x, z) in outline } ?: return Painted.TooLarge(alone.columns)
        if (inside.size == 0) {
            val box = (drawn + grid.bounds).grown(1)
            val isWall = { x: Int, z: Int -> Columns.key(x, z) in outline || grid[x, z].let { it != null && it != target } }
            inside = enclosed(outline, box, isWall) ?: return Painted.TooLarge(box.columns)
        }
        val keptOut = keptOut(grid, target, saved)
        val shape = Area(inside.box)
        inside.forEach { x, z -> if (Columns.key(x, z) !in keptOut && allowed(x, z)) shape.add(x, z) }
        for (column in outline) if (allowed(Columns.x(column), Columns.z(column))) shape.add(Columns.x(column), Columns.z(column))
        if (shape.size == 0) return Painted.Outside
        return Painted.Shape(shape, overlapsOf(grid, target, shape), closed = inside.size > 0)
    }

    /** The columns of [shape] that [allowed] holds. */
    fun cut(shape: Area, allowed: (Int, Int) -> Boolean): Area {
        val kept = Area(shape.box)
        shape.forEach { x, z -> if (allowed(x, z)) kept.add(x, z) }
        return kept
    }

    /** The columns the saved border [saved] of [target] encloses that are not its own: its holes and enclaves. */
    private fun keptOut(grid: Grid, target: String, saved: Set<Long>): Set<Long> {
        val box = Box.around(saved)?.grown(1) ?: return emptySet()
        val enclosed = enclosed(saved, box) { x, z -> Columns.key(x, z) in saved } ?: return emptySet()
        val out = HashSet<Long>()
        enclosed.forEach { x, z -> if (grid[x, z] != target) out += Columns.key(x, z) }
        return out
    }

    /**
     * Every area next to [outline] that it closes against the walls, flooded from each side of each of its columns once,
     * empty when it closes none; null when the box is too large.
     */
    private fun enclosed(outline: Set<Long>, box: Box, isWall: (Int, Int) -> Boolean): Area? {
        if (box.columns > MAX_COLUMNS) return null
        val shape = Area(box)
        val seen = Area(box)
        for (column in outline) for (side in 0..3) {
            val sx = Columns.x(column) + SIDE_X[side]
            val sz = Columns.z(column) + SIDE_Z[side]
            if (!box.contains(sx, sz) || box.isEdge(sx, sz) || seen.contains(sx, sz) || isWall(sx, sz)) continue
            when (val flood = flood(sx, sz, box, isWall)) {
                is Flood.Closed -> flood.area.forEach { fx, fz ->
                    shape.add(fx, fz)
                    seen.add(fx, fz)
                }
                is Flood.Open -> flood.explored.forEach(seen::add)
                is Flood.TooLarge -> return null
            }
        }
        return shape
    }

    /**
     * [grid] with [target] made [shape], losing the columns the shape leaves out: with [cutExisting] the other regions
     * lose the columns they share with it, otherwise the shape leaves them out.
     */
    fun apply(grid: Grid, target: String, shape: Area, cutExisting: Boolean) = grid.edit {
        grid.areaOf(target)?.forEach { x, z -> if (!shape.contains(x, z)) this[x, z] = null }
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

    private sealed interface Flood {
        class Closed(val area: Area) : Flood

        /** Got out after visiting [explored], all of which leads out too. */
        class Open(val explored: Area) : Flood

        data class TooLarge(val columns: Long) : Flood
    }

    /** Fills from ([x], [z]) by sides, never into a column [isWall] holds; open once it reaches the edge of [box]. */
    private fun flood(x: Int, z: Int, box: Box, isWall: (Int, Int) -> Boolean): Flood {
        if (box.columns > MAX_COLUMNS) return Flood.TooLarge(box.columns)
        val area = Area(box)
        if (!box.contains(x, z) || box.isEdge(x, z)) return Flood.Open(area)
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
                if (box.isEdge(nx, nz)) return Flood.Open(area)
                area.add(nx, nz)
                stack.push(area.indexOf(nx, nz))
            }
        }
        return Flood.Closed(area)
    }
}
