package dev.versatia.regions.event

import dev.versatia.regions.RegionImpl
import dev.versatia.regions.RegionStackImpl
import dev.versatia.regions.config.RegionDefinition
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player

class RegionEventsTest {
    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, _, _ -> null } as Player

    private fun region(id: String, layer: String) = RegionImpl(RegionDefinition(id, layer, "worlds.w.$layer.$id", emptyMap())) { Component.text(it) }

    private fun stack(vararg regions: RegionImpl) = RegionStackImpl(regions.toList())

    @Test
    fun `entered and left compare regions by id, a reload's new instances included`() {
        val from = stack(region("north", "lands"), region("camp", "places"))
        val to = stack(region("north", "lands"))
        val event = PlayerRegionChangedEvent(player, from, to, RegionChangeCause.MOVE)
        assertEquals(emptyList(), event.entered)
        assertEquals(listOf("camp"), event.left.map { it.id })
    }

    @Test
    fun `a denial keeps its reason until the event is let through again`() {
        val event = PlayerRegionChangeEvent(player, stack(), stack(region("south", "lands")), RegionChangeCause.TELEPORT)
        assertEquals(listOf("south"), event.entered.map { it.id })
        event.deny(Component.text("Closed"))
        assertTrue(event.isCancelled)
        assertEquals(Component.text("Closed"), event.reason)
        event.isCancelled = false
        assertFalse(event.isCancelled)
        assertNull(event.reason)
    }
}
