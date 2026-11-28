package dev.versatia.regions.event

import dev.versatia.regions.RegionStack
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

/**
 * Before VersatiaRegions plays [track] to [player], a track the music of [regions], the regions where they stand, names
 * for the time of day. Cancelled, the player hears nothing, and VersatiaRegions looks again five seconds later (a
 * lobby with music of its own); [track] may become another track of config.yml's `music.tracks`. All events:
 * docs/events.md.
 */
class RegionMusicStartEvent(player: Player, val regions: RegionStack, var track: String) : PlayerEvent(player), Cancellable {
    private var cancelled = false

    override fun isCancelled() = cancelled

    override fun setCancelled(cancel: Boolean) {
        cancelled = cancel
    }

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}
