package dev.versatia.regions.storage

import dev.versatia.regions.geometry.Cells
import dev.versatia.regions.geometry.Grid
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream

/**
 * The file of one layer's [Grid], GZIP: magic, format, the palette of the regions columns lie in, then each chunk
 * holding any, one region for all its columns or one per column. See docs/regions.md.
 */
internal object GridFile {
    private const val MAGIC = 0x5652474E
    const val FORMAT = 1
    private const val UNIFORM = 0
    private const val MIXED = 1

    /** The grid [file] holds, an empty one when there is no file yet. */
    fun read(file: Path): Grid {
        if (!file.exists()) return Grid.EMPTY
        return try {
            DataInputStream(GZIPInputStream(file.inputStream()).buffered()).use { read(it, file) }
        } catch (_: EOFException) {
            throw IllegalStateException("Region grid \"$file\" ends early; restore it from a backup or delete it to paint the layer again")
        }
    }

    private fun read(input: DataInputStream, file: Path): Grid {
        check(input.readInt() == MAGIC) { "\"$file\" is not a region grid" }
        val format = input.readInt()
        check(format == FORMAT) { "Region grid \"$file\" has format $format; this VersatiaRegions reads format $FORMAT" }
        val palette = List(input.readShort().toInt()) { input.readUTF() }
        fun index(allowNone: Boolean) = input.readShort().also {
            check(it in 1..palette.size || allowNone && it.toInt() == 0) { "Region grid \"$file\" is damaged: a column names region $it of ${palette.size}" }
        }
        val chunks = HashMap<Long, Cells>()
        repeat(input.readInt()) {
            val key = Grid.chunkKey(input.readInt(), input.readInt())
            chunks[key] = when (val kind = input.readByte().toInt()) {
                UNIFORM -> Cells.Uniform(index(allowNone = false).toInt())
                MIXED -> Cells.Mixed(ShortArray(Cells.CELLS) { index(allowNone = true) })
                else -> throw IllegalStateException("Region grid \"$file\" is damaged: chunk kind $kind")
            }
        }
        return Grid(palette, chunks)
    }

    /** Writes [grid] to [file] through a temporary file, so a crash leaves the previous one; only regions columns lie in are kept. */
    fun write(grid: Grid, file: Path) {
        val used = grid.chunks.values.flatMapTo(sortedSetOf()) { it.indices() }.toList()
        val renumbered = IntArray(grid.palette.size + 1).also { table -> used.forEachIndexed { position, index -> table[index] = position + 1 } }
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        DataOutputStream(GZIPOutputStream(temporary.outputStream()).buffered()).use { output ->
            output.writeInt(MAGIC)
            output.writeInt(FORMAT)
            output.writeShort(used.size)
            for (index in used) output.writeUTF(grid.palette[index - 1])
            output.writeInt(grid.chunks.size)
            for ((key, cells) in grid.chunks) {
                output.writeInt(Grid.chunkXOf(key))
                output.writeInt(Grid.chunkZOf(key))
                when (cells) {
                    is Cells.Uniform -> {
                        output.writeByte(UNIFORM)
                        output.writeShort(renumbered[cells.index])
                    }
                    is Cells.Mixed -> {
                        output.writeByte(MIXED)
                        for (index in cells.toArray()) output.writeShort(renumbered[index.toInt()])
                    }
                }
            }
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
