package dev.versatia.regions.markers

import dev.versatia.regions.geometry.Grid
import java.io.DataInputStream
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * The chunks a world's region files (`r.<x>.<z>.mca`) hold: those generated, which loading never generates again. Each
 * file opens with a table of its 1024 chunks, where a chunk never generated has no place.
 */
internal object RegionFiles {
    private val NAME = Regex("r\\.(-?\\d+)\\.(-?\\d+)\\.mca")
    private const val CHUNKS = 1024

    /** The chunks the region files of [folder] hold, as chunk keys of [Grid], file by file, those touching [bounds] only. */
    fun chunksIn(folder: Path, bounds: Bounds?): List<Long> {
        if (!folder.exists()) return emptyList()
        val chunks = ArrayList<Long>()
        for (file in folder.listDirectoryEntries("r.*.mca").sortedBy { it.name }) {
            val (regionX, regionZ) = NAME.matchEntire(file.name)?.destructured?.let { (x, z) -> x.toInt() to z.toInt() } ?: continue
            if (file.fileSize() < CHUNKS * 4) continue
            val table = DataInputStream(file.inputStream().buffered()).use { input -> IntArray(CHUNKS) { input.readInt() } }
            for ((index, place) in table.withIndex()) {
                if (place == 0) continue
                val chunkX = regionX * 32 + (index and 31)
                val chunkZ = regionZ * 32 + (index shr 5)
                if (bounds == null || bounds.touchesChunk(chunkX, chunkZ)) chunks += Grid.chunkKey(chunkX, chunkZ)
            }
        }
        return chunks
    }
}
