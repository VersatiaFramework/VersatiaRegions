package dev.versatia.regions.editor

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.onlinePlayers
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionPlace
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.geometry.Columns
import dev.versatia.regions.geometry.lineOf
import dev.versatia.text.arg
import java.util.UUID
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.inventory.EquipmentSlot

/** A player drawing the outline of [region]; [previous] is the column their next line starts from. */
internal class Builder(val region: String) {
    var previous: Long? = null
}

/**
 * The builders and the outlines they draw. A builder holding the tool in the main hand draws with both buttons, which
 * then never break or use anything: right click adds a column joined by a line to their previous one, sneaking it starts
 * a new line, left click removes a column, sneaking the lines through it, and the swap-hands key fills the shape the
 * builder looks at (see [RegionPainter]). Outlines are shared: everyone drawing a region
 * draws the same one. Kept in memory until cleared or the server stops. See docs/regions.md.
 */
@LocalBean
internal class RegionEditor(
    private val index: RegionIndex,
    private val drafts: Drafts,
    private val renderer: OutlineRenderer,
    private val painter: RegionPainter,
    private val tool: EditorTool,
    private val settings: EditorSettings,
    private val messages: Messages,
) : Listener {
    private val builders = HashMap<UUID, Builder>()

    fun builderOf(player: Player) = builders[player.uniqueId]

    /** Starts [player] drawing region [id], in its world. */
    fun start(player: Player, id: String) {
        val place = index.locate(id) ?: return messages["editor.unknown-region"].send(player, arg("name", id), arg("known", index.ids.joinToString().ifEmpty { "none" }))
        if (player.world.name != place.world) return messages["editor.other-world"].send(player, arg("region", place.region.name), arg("world", place.world))
        builders[player.uniqueId] = Builder(id)
        if (player.inventory.contents.none(tool::isTool)) giveTool(player)
        messages["editor.started"].send(player, arg("region", place.region.name), arg("layer", place.layer.name))
        renderer.show(player, place.world, place.layer.name)
        showOutline(player, place)
    }

    fun stop(player: Player) {
        if (builders.remove(player.uniqueId) == null) return messages["editor.not-drawing"].send(player)
        leave(player)
        messages["editor.stopped"].send(player)
    }

    /** Clears the outline of the region [player] draws. */
    fun clear(player: Player) {
        val place = placeOf(player) ?: return
        drafts[place.region.id].clear()
        renderer.refresh(place.world, place.layer.name)
        messages["editor.cleared"].send(player, arg("region", place.region.name))
    }

    @EventHandler(priority = EventPriority.LOW)
    fun onClick(event: PlayerInteractEvent) {
        // The event comes once for each hand; only the main hand draws
        if (event.hand != EquipmentSlot.HAND || !tool.isTool(event.item)) return
        val player = event.player
        val builder = builderOf(player) ?: return
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        val place = placeOf(player) ?: return
        val block = event.clickedBlock ?: player.rayTraceBlocks(settings.reach.toDouble())?.hitBlock ?: return messages["editor.out-of-reach"].send(player)
        val column = Columns.key(block.x, block.z)
        val draft = drafts[builder.region]
        when (event.action) {
            Action.RIGHT_CLICK_BLOCK, Action.RIGHT_CLICK_AIR -> {
                // A previous column gone from the outline (removed, cleared, filled) starts no line
                val from = builder.previous?.takeUnless { player.isSneaking || it !in draft }
                draft.add(if (from == null) listOf(column) else lineOf(Columns.x(from), Columns.z(from), block.x, block.z))
                builder.previous = column
            }
            Action.LEFT_CLICK_BLOCK, Action.LEFT_CLICK_AIR -> {
                val removed = if (player.isSneaking) draft.removeLinesThrough(column) else draft.remove(column)
                if (!removed) return messages["editor.not-on-outline"].send(player)
            }
            Action.PHYSICAL -> return
        }
        renderer.refresh(place.world, place.layer.name)
        showOutline(player, place)
    }

    /** The swap-hands key (F by default) fills from the block the builder looks at. */
    @EventHandler
    fun onSwap(event: PlayerSwapHandItemsEvent) {
        val player = event.player
        if (builderOf(player) == null || !tool.isTool(player.inventory.itemInMainHand)) return
        event.isCancelled = true
        val place = placeOf(player) ?: return
        val block = player.rayTraceBlocks(settings.reach.toDouble())?.hitBlock ?: return messages["editor.out-of-reach"].send(player)
        painter.fill(player, place, block.x, block.z)
    }

    @EventHandler(ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        if (isDrawing(event.player)) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onDamage(event: BlockDamageEvent) {
        if (isDrawing(event.player)) event.isCancelled = true
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        if (builders.remove(event.player.uniqueId) != null) leave(event.player)
    }

    /** A tool left from a server that stopped while its holder drew. */
    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = tool.takeFrom(event.player)

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun takeTools() {
        for (player in VersatiaEngine.onlinePlayers) if (player.uniqueId in builders) tool.takeFrom(player)
        builders.clear()
    }

    private fun isDrawing(player: Player) = player.uniqueId in builders && tool.isTool(player.inventory.itemInMainHand)

    /** Where the region [player] draws is; when regions.yml lost it or the player left its world, says so and stops their drawing. */
    private fun placeOf(player: Player): RegionPlace? {
        val builder = builderOf(player) ?: return null.also { messages["editor.not-drawing"].send(player) }
        val place = index.locate(builder.region)
        if (place != null && place.world == player.world.name) return place
        builders.remove(player.uniqueId)
        leave(player)
        if (place == null) messages["editor.region-gone"].send(player, arg("name", builder.region))
        else messages["editor.other-world"].send(player, arg("region", place.region.name), arg("world", place.world))
        return null
    }

    private fun leave(player: Player) {
        tool.takeFrom(player)
        renderer.hide(player)
    }

    private fun giveTool(player: Player) {
        val inventory = player.inventory
        val held = inventory.itemInMainHand
        inventory.setItemInMainHand(tool.create())
        if (!held.isEmpty) inventory.addItem(held).values.forEach { player.world.dropItem(player.location, it) }
    }

    private fun showOutline(player: Player, place: RegionPlace) =
        player.sendActionBar(messages["editor.outline"].get(arg("region", place.region.name), arg("columns", drafts[place.region.id].size)))
}
