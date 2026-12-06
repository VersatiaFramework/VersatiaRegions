package dev.versatia.regions.geometry

import java.util.BitSet
import kotlin.math.abs
import kotlin.math.sign

/** A column (x, z) as one `Long`. */
internal object Columns {
    fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)

    fun x(key: Long) = (key shr 32).toInt()

    fun z(key: Long) = key.toInt()
}

/** The columns from ([minX], [minZ]) to ([maxX], [maxZ]), both included. */
internal data class Box(val minX: Int, val minZ: Int, val maxX: Int, val maxZ: Int) {
    val width get() = maxX - minX + 1

    val height get() = maxZ - minZ + 1

    /** The number of columns, as a `Long`, since a box of a whole map holds more than an `Int` counts. */
    val columns get() = width.toLong() * height

    fun grown(by: Int) = Box(minX - by, minZ - by, maxX + by, maxZ + by)

    operator fun plus(other: Box?) = if (other == null) this else Box(minOf(minX, other.minX), minOf(minZ, other.minZ), maxOf(maxX, other.maxX), maxOf(maxZ, other.maxZ))

    fun contains(x: Int, z: Int) = x in minX..maxX && z in minZ..maxZ

    fun isEdge(x: Int, z: Int) = x == minX || x == maxX || z == minZ || z == maxZ

    companion object {
        /** The smallest box around [columns], null when there are none. */
        fun around(columns: Collection<Long>) = if (columns.isEmpty()) null else
            Box(columns.minOf(Columns::x), columns.minOf(Columns::z), columns.maxOf(Columns::x), columns.maxOf(Columns::z))
    }
}

/** A set of columns of [box], one bit each. */
internal class Area(val box: Box) {
    private val bits = BitSet()

    init {
        require(box.columns <= Int.MAX_VALUE) { "An area holds at most ${Int.MAX_VALUE} columns, not ${box.columns}" }
    }

    val size get() = bits.cardinality()

    operator fun contains(column: Long) = contains(Columns.x(column), Columns.z(column))

    fun contains(x: Int, z: Int) = box.contains(x, z) && bits[indexOf(x, z)]

    fun add(x: Int, z: Int) = bits.set(indexOf(x, z))

    fun forEach(action: (x: Int, z: Int) -> Unit) {
        var index = bits.nextSetBit(0)
        while (index >= 0) {
            action(box.minX + index % box.width, box.minZ + index / box.width)
            index = bits.nextSetBit(index + 1)
        }
    }

    /** Column number [n] of the area, counted from 0 in the order of [forEach], as a [Columns.key]. */
    fun nth(n: Int): Long {
        require(n in 0..<size) { "An area of $size columns has no column $n" }
        var index = bits.nextSetBit(0)
        repeat(n) { index = bits.nextSetBit(index + 1) }
        return Columns.key(box.minX + index % box.width, box.minZ + index / box.width)
    }

    /**
     * The column nearest to the mean of the columns, as a [Columns.key], so that it lies in the area even where the
     * area curves around its mean; null when there is none.
     */
    fun middle(): Long? {
        var count = 0L
        var sumX = 0L
        var sumZ = 0L
        forEach { x, z ->
            count++
            sumX += x
            sumZ += z
        }
        if (count == 0L) return null
        val meanX = sumX.toDouble() / count
        val meanZ = sumZ.toDouble() / count
        var best = 0L
        var bestDistance = Double.MAX_VALUE
        forEach { x, z ->
            val distance = (x - meanX) * (x - meanX) + (z - meanZ) * (z - meanZ)
            if (distance < bestDistance) {
                bestDistance = distance
                best = Columns.key(x, z)
            }
        }
        return best
    }

    /** The number of pieces the columns make, columns touching by a side being one piece. */
    fun pieces(): Int {
        val seen = BitSet()
        var pieces = 0
        var start = bits.nextSetBit(0)
        while (start >= 0) {
            if (!seen[start]) {
                pieces++
                seen.set(start)
                val stack = IntStack().apply { push(start) }
                while (stack.isNotEmpty()) {
                    val index = stack.pop()
                    val x = box.minX + index % box.width
                    val z = box.minZ + index / box.width
                    for (side in 0..3) {
                        val nx = x + SIDE_X[side]
                        val nz = z + SIDE_Z[side]
                        if (contains(nx, nz) && !seen[indexOf(nx, nz)]) {
                            seen.set(indexOf(nx, nz))
                            stack.push(indexOf(nx, nz))
                        }
                    }
                }
            }
            start = bits.nextSetBit(start + 1)
        }
        return pieces
    }

    fun indexOf(x: Int, z: Int) = (z - box.minZ) * box.width + (x - box.minX)
}

/** A growing stack of `Int`s, so that a fill of millions of columns boxes none. */
internal class IntStack {
    private var values = IntArray(1024)
    private var size = 0

    fun push(value: Int) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    fun pop() = values[--size]

    fun isNotEmpty() = size > 0
}

/** The steps to the four columns touching a column by a side: `x + SIDE_X[i]`, `z + SIDE_Z[i]`. */
internal val SIDE_X = intArrayOf(1, -1, 0, 0)
internal val SIDE_Z = intArrayOf(0, 0, 1, -1)

/**
 * The columns of the line from ([x0], [z0]) to ([x1], [z1]), both ends included, each touching the previous one by a
 * side, so that no fill slips through the line diagonally.
 */
internal fun lineOf(x0: Int, z0: Int, x1: Int, z1: Int): List<Long> {
    val dx = abs(x1 - x0)
    val dz = abs(z1 - z0)
    val stepX = (x1 - x0).sign
    val stepZ = (z1 - z0).sign
    var x = x0
    var z = z0
    var doneX = 0
    var doneZ = 0
    val columns = ArrayList<Long>(dx + dz + 1)
    columns += Columns.key(x, z)
    while (doneX < dx || doneZ < dz) {
        // Steps along the axis whose next half step lies nearer the start, measured along the line
        if ((1L + 2 * doneX) * dz < (1L + 2 * doneZ) * dx) {
            x += stepX
            doneX++
        } else {
            z += stepZ
            doneZ++
        }
        columns += Columns.key(x, z)
    }
    return columns
}
