package dev.versatia.regions.editor

import java.util.Collections
import java.util.UUID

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

    /** Throws away every change: the outline is the region's saved [border] again. */
    fun reset(border: Set<Long>) {
        columns.clear()
        lines.clear()
        columns += border
        saved = border
        isSeeded = true
    }
}
