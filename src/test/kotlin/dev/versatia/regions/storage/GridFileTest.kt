package dev.versatia.regions.storage

import dev.versatia.regions.geometry.Grid
import java.io.DataOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.outputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GridFileTest {
    private val directory = createTempDirectory("grid")

    @Test
    fun `a missing file is an empty grid`() = assertEquals(emptyMap(), GridFile.read(directory.resolve("lands.bin")).chunks)

    @Test
    fun `a written grid reads back the same, without regions no column lies in`() {
        val grid = Grid.EMPTY.edit {
            for (x in -20..20) for (z in -3..40) this[x, z] = if (x < 0) "vayron" else "mildhen"
            this[500, 500] = "gone"
        }.edit { this[500, 500] = null }
        val file = directory.resolve("regions").resolve("lands.bin")
        GridFile.write(grid, file)
        val read = GridFile.read(file)
        for (x in -40..40) for (z in -10..50) assertEquals(grid[x, z], read[x, z], "$x, $z")
        assertEquals(setOf("vayron", "mildhen"), read.palette.toSet())
        assertEquals(listOf(file), file.parent.listDirectoryEntries())
    }

    @Test
    fun `another format fails naming both`() {
        val file = directory.resolve("lands.bin")
        DataOutputStream(GZIPOutputStream(file.outputStream())).use {
            it.writeInt(0x5652474E)
            it.writeInt(7)
        }
        val error = assertFailsWith<IllegalStateException> { GridFile.read(file) }
        assertTrue("format 7" in error.message!! && "format ${GridFile.FORMAT}" in error.message!!, error.message)
    }

    @Test
    fun `a cut file fails saying so`() {
        val file = directory.resolve("lands.bin")
        DataOutputStream(GZIPOutputStream(file.outputStream())).use {
            it.writeInt(0x5652474E)
            it.writeInt(GridFile.FORMAT)
        }
        assertTrue("ends early" in assertFailsWith<IllegalStateException> { GridFile.read(file) }.message!!)
    }
}
