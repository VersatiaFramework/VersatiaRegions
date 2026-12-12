package dev.versatia.regions.editor

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.onlinePlayers
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionPlace
import dev.versatia.regions.command.HiddenSubcommands
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.geometry.Columns
import dev.versatia.regions.geometry.Painted
import dev.versatia.regions.geometry.Painting
import dev.versatia.regions.geometry.lineOf
import dev.versatia.task.PluginScope
import dev.versatia.text.arg
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/**
 * A player drawing the outline of [region]; [previous] is the column their next line starts from, [first] the column
 * their current chain of lines started at, which closing the outline joins [previous] to.
 */
internal class Builder(val region: String) {
    var previous: Long? = null
    var first: Long? = null
}

/**
 * The builders and the outlines they draw. A builder holding the tool in the main hand draws with both buttons, which
 * then never break or use anything: right click adds a column joined by a line to their previous one, sneaking it starts
 * a new line, left click removes a column, sneaking the lines through it or the straight side of the saved border, clicks on a
 * mark taking its column, and the swap-hands key writes the outline
 * into the region (see [RegionPainter]). Outlines are shared: everyone drawing a region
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
    private val hidden: HiddenSubcommands,
    private val messages: Messages,
    private val scope: PluginScope,
) : Listener {
    private val builders = HashMap<UUID, Builder>()

    /** The working out of what the swap-hands key would make of each builder's region, for the action bar. */
    private val previews = HashMap<UUID, Job>()

    fun builderOf(player: Player) = builders[player.uniqueId]

    /** Starts [player] editing the area of region [id], in its world. */
    fun start(player: Player, id: String) {
        val place = index.locate(id) ?: return messages["editor.unknown-region"].send(player, arg("name", id), arg("known", index.ids.joinToString().ifEmpty { "none" }))
        if (player.world.name != place.world) return messages["editor.other-world"].send(player, arg("region", place.region.name), arg("world", place.world))
        if (builderOf(player)?.region != id) end(player)
        builders[player.uniqueId] = Builder(id)
        hidden.situation(player, HiddenSubcommands.Situation.EDITING, true)
        drafts.open(id, place.layer.grid).editors += player.uniqueId
        if (player.inventory.contents.none(tool::isTool)) giveTool(player)
        hidden.send(player, messages["editor.started"], arg("region", place.region.name), arg("layer", place.layer.name))
        renderer.show(player, place.world, place.layer.name)
        renderer.refresh(place.world, place.layer.name)
        showOutline(player, place)
    }

    fun stop(player: Player) {
        if (end(player) == null) return messages["editor.not-editing"].send(player)
        leave(player)
        messages["editor.stopped"].send(player)
    }

    /**
     * Ends [player]'s editing of their region, if any, returning it: its outline shows as its border again once nobody
     * edits it, and a region being created that nobody edits any more is forgotten, its outline with it.
     */
    private fun end(player: Player): String? {
        val region = builders.remove(player.uniqueId)?.region ?: return null
        hidden.situation(player, HiddenSubcommands.Situation.EDITING, false)
        val draft = drafts.find(region) ?: return region
        draft.editors -= player.uniqueId
        if (draft.editors.isNotEmpty()) return region
        val place = index.locate(region) ?: return region
        if (index.isUnsaved(region)) {
            index.remove(place.world, place.layer.name, region)
            drafts.drop(region)
        }
        renderer.refresh(place.world, place.layer.name)
        return region
    }

    /** Clears the outline of the region [player] draws. */
    fun clear(player: Player) {
        val place = placeOf(player) ?: return
        drafts[place.region.id].reset(place.layer.grid.borderOf(place.region.id))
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
        val column = clickedColumn(player, event) ?: return messages["editor.out-of-reach"].send(player)
        val draft = drafts[builder.region]
        when (event.action) {
            Action.RIGHT_CLICK_BLOCK, Action.RIGHT_CLICK_AIR -> {
                // A previous column gone from the outline (removed, cleared, filled) starts no line
                val from = builder.previous?.takeUnless { player.isSneaking || it !in draft }
                draft.add(if (from == null) listOf(column) else lineOf(Columns.x(from), Columns.z(from), Columns.x(column), Columns.z(column)))
                if (from == null) builder.first = column
                builder.previous = column
            }
            Action.LEFT_CLICK_BLOCK, Action.LEFT_CLICK_AIR -> {
                // The saved border has no lines: sneaking takes its straight side instead
                val removed = if (player.isSneaking) draft.removeLinesThrough(column) || draft.removeSideThrough(column) else draft.remove(column)
                if (!removed) return messages["editor.not-on-outline"].send(player)
            }
            Action.PHYSICAL -> return
        }
        renderer.refresh(place.world, place.layer.name)
        showOutline(player, place)
    }

    /** The swap-hands key (F by default) writes the outline into the region, wherever the builder looks. */
    @EventHandler
    fun onSwap(event: PlayerSwapHandItemsEvent) {
        val player = event.player
        if (builderOf(player) == null || !tool.isTool(player.inventory.itemInMainHand)) return
        event.isCancelled = true
        val place = placeOf(player) ?: return
        painter.fill(player, place) { close(player, place) }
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
        if (end(event.player) != null) leave(event.player)
    }

    /** A tool left from a server that stopped while its holder drew. */
    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = tool.takeFrom(event.player)

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun takeTools() {
        for (player in VersatiaEngine.onlinePlayers) if (player.uniqueId in builders) tool.takeFrom(player)
        builders.clear()
    }

    /**
     * The column [player] clicked: that of the mark they look at when it stands nearer than the block they look at, since
     * the client clicks through marks, else that of the block; null when neither is within reach.
     */
    private fun clickedColumn(player: Player, event: PlayerInteractEvent): Long? {
        val reach = settings.reach.toDouble()
        val mark = renderer.markAt(player, reach)
        val hit = player.rayTraceBlocks(reach)
        if (mark != null && (hit == null || mark.second <= hit.hitPosition.distance(player.eyeLocation.toVector()))) return mark.first
        val block = event.clickedBlock ?: hit?.hitBlock ?: return null
        return Columns.key(block.x, block.z)
    }

    private fun isDrawing(player: Player) = player.uniqueId in builders && tool.isTool(player.inventory.itemInMainHand)

    /** Where the region [player] draws is; when regions.yml lost it or the player left its world, says so and stops their drawing. */
    private fun placeOf(player: Player): RegionPlace? {
        val builder = builderOf(player) ?: return null.also { messages["editor.not-editing"].send(player) }
        val place = index.locate(builder.region)
        if (place != null && place.world == player.world.name) return place
        end(player)
        leave(player)
        if (place == null) messages["editor.region-gone"].send(player, arg("name", builder.region))
        else messages["editor.other-world"].send(player, arg("region", place.region.name), arg("world", place.world))
        return null
    }

    /**
     * Joins the last column of [player]'s chain of lines to its first, when their outline encloses nothing; false when
     * there is no chain to close. The next fill writes the closed shape.
     */
    private fun close(player: Player, place: RegionPlace): Boolean {
        val builder = builderOf(player)?.takeIf { it.region == place.region.id } ?: return false
        val draft = drafts[builder.region]
        val first = builder.first?.takeIf { it in draft } ?: return false
        val last = builder.previous?.takeIf { it in draft && it != first } ?: return false
        draft.add(lineOf(Columns.x(last), Columns.z(last), Columns.x(first), Columns.z(first)))
        builder.previous = first
        renderer.refresh(place.world, place.layer.name)
        messages["editor.closed"].send(player)
        showOutline(player, place)
        return true
    }

    private fun leave(player: Player) {
        previews.remove(player.uniqueId)?.cancel()
        tool.takeFrom(player)
        renderer.hide(player)
    }

    private fun giveTool(player: Player) {
        val inventory = player.inventory
        val held = inventory.itemInMainHand
        inventory.setItemInMainHand(tool.create())
        if (!held.isEmpty) inventory.addItem(held).values.forEach { player.world.dropItem(player.location, it) }
    }

    /**
     * Shows [player] on the action bar how many columns the region of [place] would have after the swap-hands key, once
     * the outline has not changed for a moment, so that a sweep works it out once.
     */
    private fun showOutline(player: Player, place: RegionPlace) {
        val id = place.region.id
        val draft = drafts[id]
        val outline = draft.snapshot()
        val saved = draft.saved
        val grid = place.layer.grid
        val region = arg("region", place.region.name)
        val bounds = index.boundsOf(place.world, place.layer.name)
        previews.remove(player.uniqueId)?.cancel()
        previews[player.uniqueId] = scope.launch {
            delay(PREVIEW_DELAY)
            val painted = withContext(Dispatchers.Default) { Painting.fill(grid, id, outline, saved) { x, z -> bounds?.allows(x, z) != false } }
            val bar = when (painted) {
                is Painted.Shape if !painted.closed -> messages["editor.outline-open"].get(region, arg("columns", outline.size))
                is Painted.Shape if painted.overlaps.isEmpty() -> messages["editor.outline"].get(region, arg("columns", painted.area.size))
                is Painted.Shape -> messages["editor.outline-covering"].get(region, arg("columns", painted.area.size), arg("covered", painted.overlaps.values.sum()))
                Painted.Empty -> messages["editor.outline-empty"].get(region)
                Painted.Outside -> messages["editor.outline-outside"].get(region)
                is Painted.TooLarge -> messages["editor.outline-too-large"].get(region)
            }
            player.sendActionBar(bar)
        }
    }

    private companion object {
        val PREVIEW_DELAY = 200.milliseconds
    }
}
