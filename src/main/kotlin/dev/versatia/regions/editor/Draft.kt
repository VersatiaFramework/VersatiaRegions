package dev.versatia.regions.editor

import java.util.Collections

/**
 * The outline drawn for one region, shared by every builder drawing it: its columns, and the lines that put them there,
 * so that a whole line can be taken back. Server thread only; a fill reads a [snapshot].
 */
internal class Draft {
    private val columns = HashSet<Long>()
    private val lines = ArrayList<List<Long>>()

    /** The columns of the outline, a view that follows changes. */
    val outline: Set<Long> = Collections.unmodifiableSet(columns)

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

    fun clear() {
        columns.clear()
        lines.clear()
    }
}
