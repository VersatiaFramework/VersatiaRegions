package dev.versatia.regions.event

import dev.versatia.regions.Region
import dev.versatia.regions.RegionStack
import net.kyori.adventure.text.Component
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

/** Why a player's regions changed. */
enum class RegionChangeCause {
    /** They walked, swam, flew or rode into another column. */
    MOVE,

    /** They teleported, through a portal too. */
    TELEPORT,

    /** They joined the server. */
    JOIN,

    /** They respawned. */
    RESPAWN,

    /** The regions under them were painted or deleted while they stood there. */
    REGIONS,
}

/** The regions [to] holds and [from] does not, by id. */
private fun entered(from: RegionStack, to: RegionStack) = to.regions.filter { region -> from.regions.none { it.id == region.id } }

/**
 * Before [player] moves or teleports ([cause]) into a column whose regions differ from those they are in, [from]; once
 * VersatiaRegions' own checks passed. Denied, the move or teleport does not happen and the player reads [reason], a
 * whole sentence from the denying plugin's messages, or VersatiaRegions' own `move.denied` when a plugin cancels the
 * event without one; a move's reason on the action bar, so that pushing against a border does not fill the chat. All
 * events: docs/events.md.
 */
class PlayerRegionChangeEvent(player: Player, val from: RegionStack, val to: RegionStack, val cause: RegionChangeCause) : PlayerEvent(player), Cancellable {
    private var cancelled = false

    /** Why it was denied; null while it is not, or when a plugin cancelled it without a reason. */
    var reason: Component? = null
        private set

    /** The regions the player would enter, of any layer. */
    val entered get() = entered(from, to)

    /** The regions the player would leave, of any layer. */
    val left get() = entered(to, from)

    fun deny(reason: Component) {
        this.reason = reason
        cancelled = true
    }

    override fun isCancelled() = cancelled

    override fun setCancelled(cancel: Boolean) {
        cancelled = cancel
        if (!cancel) reason = null
    }

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * After [player]'s regions changed from [from] to [to] ([cause]); [from] is empty after a join. Only informs. All
 * events: docs/events.md.
 */
class PlayerRegionChangedEvent(player: Player, val from: RegionStack, val to: RegionStack, val cause: RegionChangeCause) : PlayerEvent(player) {
    /** The regions the player entered, of any layer. */
    val entered get() = entered(from, to)

    /** The regions the player left, of any layer. */
    val left get() = entered(to, from)

    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/**
 * After the columns of [regions] of [layer] of [world] changed: a shape filled, cut or deleted. The players standing in
 * a changed column get a [PlayerRegionChangedEvent] (cause `REGIONS`) right after. Only informs. All events:
 * docs/events.md.
 */
class RegionShapesChangedEvent(val world: World, val layer: String, val regions: List<Region>) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}
