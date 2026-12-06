package dev.versatia.regions

import dev.versatia.regions.config.RegionDefinition
import dev.versatia.regions.geometry.Grid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component

class RegionStackTest {
    private fun region(id: String, layer: String, vararg values: Pair<String, Any>) =
        RegionImpl(RegionDefinition(id, layer, "worlds.karhan.$layer.$id", mapOf(*values))) { Component.text(it) }

    private val vayron = region("vayron", "lands", "respawn" to "square", "duel" to true, "level" to 5)
    private val mildhen = region("mildhen", "lands", "respawn" to "gate")
    private val spot = region("spot", "places", "duel" to false)

    // The spot crosses the border of the two lands: x < 0 is Vayron, x >= 0 Mildhen, the spot covers -2..1
    private val layers = listOf(
        Layer("lands", Grid.EMPTY.edit { for (x in -5..4) this[x, 0] = if (x < 0) "vayron" else "mildhen" }, mapOf("vayron" to vayron, "mildhen" to mildhen)),
        Layer("places", Grid.EMPTY.edit { for (x in -2..1) this[x, 0] = "spot" }, mapOf("spot" to spot)),
    )

    private fun at(x: Int) = RegionStackImpl(layers.mapNotNull { it[x, 0] })

    @Test
    fun `a column takes one region per layer, outermost first`() {
        assertEquals(listOf("vayron", "spot"), at(-1).regions.map { it.id })
        assertEquals(listOf("mildhen", "spot"), at(1).regions.map { it.id })
        assertEquals(listOf("mildhen"), at(3).regions.map { it.id })
        assertEquals(emptyList(), at(10).regions)
        assertEquals("spot", at(0).inLayer("places")?.id)
        assertNull(at(3).inLayer("places"))
    }

    @Test
    fun `the innermost region setting a value wins, the parent following the column`() {
        assertEquals(false, at(-1).value<Boolean>("duel"))
        assertEquals(true, at(-4).value<Boolean>("duel"))
        assertEquals("square", at(-1).value<String>("respawn"))
        assertEquals("gate", at(1).value<String>("respawn"))
        assertEquals(false, at(1).value<Boolean>("duel"))
        assertNull(at(3).value<Boolean>("duel"))
    }

    @Test
    fun `a region's own value ignores the other layers`() {
        assertEquals(5L, vayron.value<Long>("level"))
        assertNull(spot.value<Long>("level"))
        assertEquals(false, spot.value<Boolean>("duel"))
    }

    @Test
    fun `a layer gives the area of a region once, null for a region without columns`() {
        val lands = layers.first()
        assertEquals(5, lands.areaOf("vayron")!!.size)
        assertSame(lands.areaOf("vayron"), lands.areaOf("vayron"))
        assertNull(lands.areaOf("nowhere"))
    }

    @Test
    fun `a whole number reads as a long or a double, another type fails naming the value`() {
        assertEquals(5L, at(-4).value<Long>("level"))
        assertEquals(5.0, at(-4).value<Double>("level"))
        val error = assertFailsWith<IllegalStateException> { at(-4).value<String>("level") }
        assertTrue("worlds.karhan.lands.vayron.level" in error.message!!, error.message)
    }
}
