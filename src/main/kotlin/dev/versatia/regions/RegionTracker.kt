package dev.versatia.regions

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.onlinePlayers
import dev.versatia.regions.event.PlayerRegionChangeEvent
import dev.versatia.regions.event.PlayerRegionChangedEvent
import dev.versatia.regions.event.RegionChangeCause
import dev.versatia.util.scheduler.runTask
import java.util.UUID
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent

/**
 * The regions each player is in, compared with those of every column they come to: a difference fires
 * [PlayerRegionChangeEvent] before a move or a teleport, which may stop it, and [PlayerRegionChangedEvent] after
 * anything that changed them. Server thread only. See docs/events.md.
 */
@LocalBean
internal class RegionTracker(private val plugin: RegionsPlugin, private val regions: RegionsImpl, private val messages: Messages) : Listener {
    private val current = HashMap<UUID, RegionStack>()

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        if (changesColumn(event) && !allows(event.player, event.to, RegionChangeCause.MOVE)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) {
        if (!allows(event.player, event.to, RegionChangeCause.TELEPORT)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMoved(event: PlayerMoveEvent) {
        if (changesColumn(event)) settle(event.player, event.to, RegionChangeCause.MOVE)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleported(event: PlayerTeleportEvent) = settle(event.player, event.to, RegionChangeCause.TELEPORT)

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = settle(event.player, event.player.location, RegionChangeCause.JOIN)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRespawn(event: PlayerRespawnEvent) = settle(event.player, event.respawnLocation, RegionChangeCause.RESPAWN)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        current.remove(event.player.uniqueId)
    }

    /** Checks every player of [world] again, after its regions changed under them. */
    fun recheck(world: String) {
        for (player in VersatiaEngine.onlinePlayers) if (player.world.name == world) settle(player, player.location, RegionChangeCause.REGIONS)
    }

    /** regions.yml and the grids were read again; the tick after, once every reload function ran. */
    @AutoInvoke(Phase.PLUGIN_RELOAD_ONLY)
    fun recheckAll() = plugin.runTask {
        for (player in VersatiaEngine.onlinePlayers) settle(player, player.location, RegionChangeCause.REGIONS)
    }

    private fun changesColumn(event: PlayerMoveEvent) = event.from.blockX != event.to.blockX || event.from.blockZ != event.to.blockZ || event.from.world != event.to.world

    /** Whether the regions let [player] come to [to]; false when a listener denied it, which the player is told. */
    private fun allows(player: Player, to: Location, cause: RegionChangeCause): Boolean {
        val from = current[player.uniqueId] ?: return true
        val next = regions.at(to)
        if (sameIds(from, next)) return true
        val event = PlayerRegionChangeEvent(player, from, next, cause)
        if (event.callEvent()) return true
        val reason = event.reason ?: messages["move.denied"].get()
        if (cause == RegionChangeCause.MOVE) player.sendActionBar(reason) else player.sendMessage(reason)
        return false
    }

    /** Takes the regions of [at] as [player]'s, telling listeners when they differ from those before. */
    private fun settle(player: Player, at: Location, cause: RegionChangeCause) {
        val next = regions.at(at)
        val from = current.put(player.uniqueId, next) ?: RegionStackImpl(emptyList())
        if (!sameIds(from, next)) PlayerRegionChangedEvent(player, from, next, cause).callEvent()
    }

    private fun sameIds(a: RegionStack, b: RegionStack) = a.regions.map { it.id } == b.regions.map { it.id }
}
