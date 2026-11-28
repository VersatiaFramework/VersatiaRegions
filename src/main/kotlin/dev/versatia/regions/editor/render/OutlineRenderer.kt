package dev.versatia.regions.editor.render

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.onlinePlayers
import dev.versatia.playerOrNull
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionsPlugin
import dev.versatia.regions.editor.Drafts
import dev.versatia.regions.editor.EditorSettings
import dev.versatia.regions.geometry.Columns
import dev.versatia.util.scheduler.runTask
import java.util.UUID
import kotlin.math.abs
import org.bukkit.Color
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.util.Transformation
import org.joml.AxisAngle4f
import org.joml.Vector3f

/** What a marked column shows: the outline being drawn, or the border of a region already there. */
internal enum class Mark { DRAFT, BORDER }

/**
 * Shows each builder, and no one else, the outlines drawn in the layer they draw and the borders of its regions, within
 * the render radius: a glowing block entity over the top block of each marked column, not saved with the world. Shown
 * again when the builder crosses into another chunk, after a teleport, and whenever an outline or the regions change.
 */
@LocalBean
internal class OutlineRenderer(
    private val plugin: RegionsPlugin,
    private val index: RegionIndex,
    private val drafts: Drafts,
    private val settings: EditorSettings,
) : Listener {
    private class Viewer(val world: String, val layer: String) {
        val shown = HashMap<Long, Pair<Mark, BlockDisplay>>()
    }

    private val viewers = HashMap<UUID, Viewer>()

    /** Starts showing [player] the outlines and borders of [layer] of [world]. */
    fun show(player: Player, world: String, layer: String) {
        hide(player)
        viewers[player.uniqueId] = Viewer(world, layer)
        render(player)
    }

    fun hide(player: Player) {
        viewers.remove(player.uniqueId)?.shown?.values?.forEach { it.second.remove() }
    }

    /** Shows again every builder of [layer] of [world], after its outlines or its regions changed. */
    fun refresh(world: String, layer: String) {
        for ((id, viewer) in viewers) if (viewer.world == world && viewer.layer == layer) VersatiaEngine.playerOrNull(id)?.let(::render)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        if (event.from.blockX shr 4 != event.to.blockX shr 4 || event.from.blockZ shr 4 != event.to.blockZ shr 4) renderIfViewing(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) = later(event.player)

    @EventHandler
    fun onRespawn(event: PlayerRespawnEvent) = later(event.player)

    /** The regions may have changed with regions.yml or their files. */
    @AutoInvoke(Phase.PLUGIN_RELOAD_ONLY)
    fun refreshAll() = plugin.runTask { VersatiaEngine.onlinePlayers.forEach(::renderIfViewing) }

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun hideAll() {
        for (viewer in viewers.values) viewer.shown.values.forEach { it.second.remove() }
        viewers.clear()
    }

    private fun later(player: Player) = plugin.runTask { renderIfViewing(player) }

    private fun renderIfViewing(player: Player) {
        if (player.uniqueId in viewers && player.isOnline) render(player)
    }

    private fun render(player: Player) {
        val viewer = viewers[player.uniqueId] ?: return
        val world = player.world
        val wanted = if (world.name == viewer.world) marksAround(player.location.blockX, player.location.blockZ, viewer) else emptyMap()
        val iterator = viewer.shown.iterator()
        while (iterator.hasNext()) {
            val (column, shown) = iterator.next()
            if (wanted[column] != shown.first) {
                shown.second.remove()
                iterator.remove()
            }
        }
        for ((column, mark) in wanted) if (column !in viewer.shown) spawn(player, world, column, mark)?.let { viewer.shown[column] = mark to it }
    }

    private fun marksAround(x: Int, z: Int, viewer: Viewer): Map<Long, Mark> {
        val radius = settings.renderRadius
        val marks = HashMap<Long, Mark>()
        index.worlds[viewer.world]?.firstOrNull { it.name == viewer.layer }?.grid?.let { grid ->
            for (cx in x - radius..x + radius) for (cz in z - radius..z + radius) if (grid.isBorder(cx, cz)) marks[Columns.key(cx, cz)] = Mark.BORDER
        }
        for (draft in drafts.of(viewer.world, viewer.layer)) for (column in draft.outline) {
            if (abs(Columns.x(column) - x) <= radius && abs(Columns.z(column) - z) <= radius) marks[column] = Mark.DRAFT
        }
        return marks
    }

    /** A mark over the top block of [column], seen by [player] only; none while its chunk is not loaded. */
    private fun spawn(player: Player, world: World, column: Long, mark: Mark): BlockDisplay? {
        val x = Columns.x(column)
        val z = Columns.z(column)
        if (!world.isChunkLoaded(x shr 4, z shr 4)) return null
        val y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES)
        val display = world.spawn(Location(world, x.toDouble(), y.toDouble(), z.toDouble()), BlockDisplay::class.java) {
            it.isVisibleByDefault = false
            it.isPersistent = false
            it.block = (if (mark == Mark.DRAFT) settings.draftBlock else settings.existingBlock).createBlockData()
            // A little larger than the block it covers, so that the two faces do not flicker
            it.transformation = Transformation(Vector3f(-OVERHANG), AxisAngle4f(), Vector3f(1 + 2 * OVERHANG), AxisAngle4f())
            it.brightness = Display.Brightness(15, 15)
            it.isGlowing = true
            it.glowColorOverride = if (mark == Mark.DRAFT) Color.LIME else Color.AQUA
        }
        player.showEntity(plugin, display)
        return display
    }

    private companion object {
        const val OVERHANG = 0.01f
    }
}
