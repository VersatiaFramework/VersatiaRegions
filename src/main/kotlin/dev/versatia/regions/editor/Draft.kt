package dev.versatia.regions.editor

import dev.versatia.regions.geometry.Columns
import java.util.Collections
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The outline of one region being edited, shared by every builder editing it: the region's border as it is saved
 * ([saved], what [reset] put there) and the lines drawn since, so that a whole line can be taken back. A builder removes
 * columns of either. Server thread only; a fill reads a [snapshot].
 */
internal class Draft {
    private val columns = HashSet<Long>()
    private val lines = ArrayList<List<Long>>()

    /** The columns of the outline, a view that follows changes. */
    val outline: Set<Long> = Collections.unmodifiableSet(columns)

    /** The region's border when the outline was [reset] to it; its columns still in the outline show as saved. */
    var saved = emptySet<Long>()
        private set

    /** The builders editing the region now; only their outlines show, the other regions showing their borders. */
    val editors = HashSet<UUID>()

    /** Whether the outline was reset to the saved border since it was made. */
    var isSeeded = false
        private set

    val size get() = columns.size

    operator fun contains(column: Long) = column in columns

    fun snapshot() = columns.toSet()

    /** Adds [line], a single column being a line of one. */
    fun add(line: List<Long>) {
        lines += line
        columns += line
    }

    /** Removes [column]; false when it was not part of the outline. */
    fun remove(column: Long) = columns.remove(column)

    /** Removes the lines through [column], keeping the columns another line holds too; false when no line goes through it. */
    fun removeLinesThrough(column: Long): Boolean {
        val through = lines.filter { column in it }
        if (through.isEmpty()) return false
        lines.removeAll { column in it }
        val kept = lines.flatMapTo(HashSet()) { it }
        for (line in through) for (removed in line) if (removed !in kept) columns.remove(removed)
        return true
    }

    /**
     * Removes the straight side of the saved border through [column], stepped or not: the longest chain of saved columns
     * still in the outline that stays within [TOLERANCE] of the line between its ends, keeping each end of it that
     * another side goes on from, the clicked column excepted, and taking along a column it leaves with no neighbour in
     * the outline; false when [column] is no such column.
     */
    fun removeSideThrough(column: Long): Boolean {
        if (!isSavedSide(column)) return false
        val starts = neighboursOf(column).filter(::isSavedSide)
        val side = listOf(false, true).flatMap { straightest -> starts.map { sideFrom(column, it, straightest) } }.maxByOrNull { it.size } ?: listOf(column)
        val onSide = side.toSet()
        fun goesOn(end: Long) = end != column && neighboursOf(end).any { it in columns && it !in onSide }
        val removed = onSide - listOf(side.first(), side.last()).filter(::goesOn).toSet()
        columns -= removed
        columns -= removed.flatMap(::neighboursOf).filter { it in columns && neighboursOf(it).none(columns::contains) }.toSet()
        return true
    }

    private fun isSavedSide(column: Long) = column in saved && column in columns

    /**
     * The side going from [column] through its neighbour [next]: grown on [next]'s end, then on [column]'s, while it
     * stays straight, each time by the first neighbour keeping it so, a side before a diagonal, or by the [straightest].
     * Neither always finds the whole side: a diagonal can look straighter before the steps show.
     */
    private fun sideFrom(column: Long, next: Long, straightest: Boolean): List<Long> {
        val side = ArrayDeque(listOf(column, next))
        val taken = hashSetOf(column, next)
        val steps = hashSetOf(stepOf(column, next))
        for (atEnd in listOf(true, false)) while (true) {
            val end = if (atEnd) side.last() else side.first()
            val fitting = neighboursOf(end).asSequence().filter { it !in taken && isSavedSide(it) }
                // Steps more than a quarter turn apart turn a corner or go back
                .filter { candidate -> stepOf(if (atEnd) end else candidate, if (atEnd) candidate else end).let { (ax, az) -> steps.all { (bx, bz) -> ax * bx + az * bz >= 0 } } }
                .map { it to deviationWith(side, it, atEnd) }.filter { it.second <= TOLERANCE }
            val chosen = (if (straightest) fitting.minByOrNull { it.second } else fitting.firstOrNull())?.first ?: break
            steps += stepOf(if (atEnd) end else chosen, if (atEnd) chosen else end)
            if (atEnd) side.addLast(chosen) else side.addFirst(chosen)
            taken += chosen
        }
        return side
    }

    private fun stepOf(from: Long, to: Long) = Columns.x(to) - Columns.x(from) to Columns.z(to) - Columns.z(from)

    /** How far the column of [side] farthest from the line between its ends lies from it once [next] is added at its last end, or its first. */
    private fun deviationWith(side: ArrayDeque<Long>, next: Long, atEnd: Boolean): Double {
        val first = if (atEnd) side.first() else next
        val last = if (atEnd) next else side.last()
        val x0 = Columns.x(first)
        val z0 = Columns.z(first)
        val dx = (Columns.x(last) - x0).toDouble()
        val dz = (Columns.z(last) - z0).toDouble()
        // The ends lie on the line; the column added is one of them
        return side.maxOf { abs(dx * (Columns.z(it) - z0) - dz * (Columns.x(it) - x0)) } / hypot(dx, dz)
    }

    private fun neighboursOf(column: Long) = NEIGHBOURS.map { (dx, dz) -> Columns.key(Columns.x(column) + dx, Columns.z(column) + dz) }

    /** Throws away every change: the outline is the region's saved [border] again. */
    fun reset(border: Set<Long>) {
        columns.clear()
        lines.clear()
        columns += border
        saved = border
        isSeeded = true
    }

    private companion object {
        /**
         * How far from the line between its ends a column of a straight side may lie: a stepped line, as lineOf draws it, comes
         * as near as 0.71, a column turning a corner 0.89 or more.
         */
        const val TOLERANCE = 0.8

        /** The sides first, so that of two columns as straight the one by a side is taken, with every column of a step. */
        val NEIGHBOURS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
    }
}
