package dev.versatia.regions.editor.render

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.onlinePlayers
import dev.versatia.playerOrNull
import dev.versatia.regions.Layer
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionsPlugin
import dev.versatia.regions.command.HiddenSubcommands
import dev.versatia.regions.editor.Drafts
import dev.versatia.regions.editor.EditorSettings
import dev.versatia.regions.editor.RegionMiddles
import dev.versatia.regions.geometry.Columns
import dev.versatia.text.arg
import dev.versatia.util.scheduler.runTask
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import net.kyori.adventure.text.Component
import org.bukkit.Color
import org.bukkit.DyeColor
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.block.Sign
import org.bukkit.block.data.Rotatable
import org.bukkit.block.sign.Side
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.util.Transformation
import org.joml.AxisAngle4f
import org.joml.Vector3f

/**
 * How tall a mark is: from the lowest top block of its outline or region near the builder to two blocks over the highest,
 * the same for every mark of it, or one block over the top of its own column.
 */
internal enum class MarkHeight { SPAN, SURFACE }

/** A mark as it is shown: its block, the top block of its column, and the blocks it covers, [bottom] to [top]. */
private data class Spec(val block: Material, val surface: Int, val bottom: Int, val top: Int)

/** A region's sign as it is shown: its lines and the height it stands at. */
private data class SignSpec(val lines: List<Component>, val y: Int)

/**
 * Shows each builder, and no one else, the regions near them, within the render radius: a block entity on each marked
 * column, as tall as `editor.mark-height` says, not saved with the world, and a sign at the middle of each region,
 * naming it and its layer, which only the builder's client holds. While a builder edits a region, the borders of the
 * regions of its layer show with the outlines drawn there; `/regions show` shows the borders of one layer, or of every
 * layer of the world, each in its colour. Shown again when the builder crosses into another chunk, after a teleport,
 * and whenever an outline or the regions change.
 */
@LocalBean
internal class OutlineRenderer(
    private val plugin: RegionsPlugin,
    private val index: RegionIndex,
    private val drafts: Drafts,
    private val middles: RegionMiddles,
    private val settings: EditorSettings,
    private val hidden: HiddenSubcommands,
    private val messages: Messages,
) : Listener {
    /** What [world] shows its viewer: [layer] with the outlines drawn there while they [edit], every layer for null. */
    private class Viewer(val world: String, val layer: String?, val edit: Boolean) {
        val shown = HashMap<Long, Pair<Spec, BlockDisplay>>()
        val signs = HashMap<Long, SignSpec>()
    }

    private val viewers = HashMap<UUID, Viewer>()

    /** Starts showing [player], who edits a region of [layer] of [world], the outlines and borders of that layer. */
    fun show(player: Player, world: String, layer: String) = view(player, Viewer(world, layer, edit = true))

    /** Starts showing [player] the borders of the regions of [layer] of [world], or of every layer of it for null. */
    fun showRegions(player: Player, world: String, layer: String?) = view(player, Viewer(world, layer, edit = false))

    /** Whether [player] is shown regions they do not edit. */
    fun showsRegions(player: Player) = viewers[player.uniqueId]?.edit == false

    fun hide(player: Player) {
        remove(player)
        hidden.situation(player, HiddenSubcommands.Situation.SHOWING, false)
    }

    private fun remove(player: Player) {
        val viewer = viewers.remove(player.uniqueId) ?: return
        viewer.shown.values.forEach { it.second.remove() }
        if (player.world.name == viewer.world) for (column in viewer.signs.keys) restore(player, player.world, column, viewer.signs.getValue(column))
    }

    /** Shows again every builder looking at [layer] of [world], after its outlines or its regions changed. */
    fun refresh(world: String, layer: String) {
        for ((id, viewer) in viewers) if (viewer.world == world && (viewer.layer == null || viewer.layer == layer)) VersatiaEngine.playerOrNull(id)?.let(::render)
    }

    /** The block marking the borders of the layer at [position] of its world when every layer shows, 0 being the outermost. */
    fun layerBlock(position: Int) = settings.layerBlocks[position % settings.layerBlocks.size]

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        if (event.from.blockX shr 4 != event.to.blockX shr 4 || event.from.blockZ shr 4 != event.to.blockZ shr 4) renderIfViewing(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) {
        later(event.player)
    }

    @EventHandler
    fun onRespawn(event: PlayerRespawnEvent) {
        later(event.player)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) = hide(event.player)

    /** The regions may have changed with regions.yml or their files, the marks' look with config.yml: every mark is made again. */
    @AutoInvoke(Phase.PLUGIN_RELOAD_ONLY)
    fun refreshAll() = plugin.runTask {
        for (viewer in viewers.values) {
            viewer.shown.values.forEach { it.second.remove() }
            viewer.shown.clear()
        }
        VersatiaEngine.onlinePlayers.forEach(::renderIfViewing)
    }

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun hideAll() {
        for (id in viewers.keys.toList()) VersatiaEngine.playerOrNull(id)?.let(::hide)
        for (viewer in viewers.values) viewer.shown.values.forEach { it.second.remove() }
        viewers.clear()
    }

    private fun view(player: Player, viewer: Viewer) {
        remove(player)
        viewers[player.uniqueId] = viewer
        hidden.situation(player, HiddenSubcommands.Situation.SHOWING, !viewer.edit)
        render(player)
    }

    private fun later(player: Player) = plugin.runTask { renderIfViewing(player) }

    private fun renderIfViewing(player: Player) {
        if (player.uniqueId in viewers && player.isOnline) render(player)
    }

    private fun render(player: Player) {
        val viewer = viewers[player.uniqueId] ?: return
        val world = player.world
        val here = world.name == viewer.world
        val x = player.location.blockX
        val z = player.location.blockZ
        val wanted = if (here) specsOf(world, marksAround(x, z, viewer)) else emptyMap()
        val iterator = viewer.shown.iterator()
        while (iterator.hasNext()) {
            val (column, shown) = iterator.next()
            if (wanted[column] != shown.first) {
                shown.second.remove()
                iterator.remove()
            }
        }
        for ((column, spec) in wanted) if (column !in viewer.shown) viewer.shown[column] = spec to spawn(player, world, column, spec)
        val signs = if (here) signsAround(world, x, z, viewer) else emptyMap()
        val gone = viewer.signs.filter { (column, sign) -> signs[column] != sign }
        for ((column, sign) in gone) {
            viewer.signs.remove(column)
            if (here) restore(player, world, column, sign)
        }
        for ((column, sign) in signs) if (column !in viewer.signs) {
            viewer.signs[column] = sign
            place(player, world, column, sign)
        }
    }

    /** The layers [viewer] looks at, each with its position among the layers of its world, 0 being the outermost. */
    private fun layersOf(viewer: Viewer) = index.worlds[viewer.world].orEmpty().withIndex().filter { viewer.layer == null || it.value.name == viewer.layer }

    /**
     * The marks near ([x], [z]), each with the outline or the border it belongs to: the borders of the regions nobody
     * edits, and the outlines of those being edited, which stand in for their borders. Where the borders of two layers
     * meet, the inner layer's shows.
     */
    private fun marksAround(x: Int, z: Int, viewer: Viewer): Map<Long, Pair<Material, String>> {
        val radius = settings.renderRadius
        val marks = HashMap<Long, Pair<Material, String>>()
        val outlines = if (viewer.edit) drafts.of(viewer.world, viewer.layer!!) else emptyMap()
        for ((position, layer) in layersOf(viewer)) {
            val block = if (viewer.layer == null) layerBlock(position) else settings.existingBlock
            val grid = layer.grid
            for (cx in x - radius..x + radius) for (cz in z - radius..z + radius) {
                val region = grid[cx, cz]?.takeIf { it !in outlines && grid.isBorder(cx, cz) } ?: continue
                marks[Columns.key(cx, cz)] = block to "border:$region"
            }
        }
        for ((region, draft) in outlines) for (column in draft.outline) {
            if (abs(Columns.x(column) - x) > radius || abs(Columns.z(column) - z) > radius) continue
            marks[column] = (if (column in draft.saved) settings.savedBlock else settings.draftBlock) to "outline:$region"
        }
        return marks
    }

    /** How each mark of a loaded chunk shows, the marks of one outline or one region's border spanning the same heights. */
    private fun specsOf(world: World, marks: Map<Long, Pair<Material, String>>): Map<Long, Spec> {
        val surfaces = marks.keys.filter { world.isChunkLoaded(Columns.x(it) shr 4, Columns.z(it) shr 4) }
            .associateWith { world.getHighestBlockYAt(Columns.x(it), Columns.z(it), HeightMap.MOTION_BLOCKING_NO_LEAVES) }
        val spans = surfaces.entries.groupBy({ marks.getValue(it.key).second }, { it.value }).mapValues { (_, heights) -> heights.min() to heights.max() + ABOVE }
        return surfaces.mapValues { (column, surface) ->
            val (block, group) = marks.getValue(column)
            if (settings.markHeight == MarkHeight.SPAN) spans.getValue(group).let { (bottom, top) -> Spec(block, surface, bottom, top) }
            else Spec(block, surface, surface, surface)
        }
    }

    /** The signs of the regions [viewer] looks at whose middles lie near ([x], [z]) in a loaded chunk, on the block where `/regions tp` puts a builder. */
    private fun signsAround(world: World, x: Int, z: Int, viewer: Viewer): Map<Long, SignSpec> {
        val radius = settings.renderRadius
        val signs = HashMap<Long, SignSpec>()
        for ((_, layer) in layersOf(viewer)) for (region in layer.grid.regions) {
            val middle = middles.of(layer.grid, region) { refresh(viewer.world, layer.name) } ?: continue
            val cx = Columns.x(middle)
            val cz = Columns.z(middle)
            if (abs(cx - x) > radius || abs(cz - z) > radius || !world.isChunkLoaded(cx shr 4, cz shr 4)) continue
            signs[middle] = SignSpec(linesOf(layer, region), world.getHighestBlockYAt(cx, cz) + 1)
        }
        return signs
    }

    private fun linesOf(layer: Layer, region: String) =
        messages["sign"].lines(arg("region", layer.regions[region]?.name ?: Component.text(region)), arg("layer", layer.name)).take(SIGN_LINES)

    /** Puts [sign] at [column] for [player] alone, the same text on both sides, its front facing them. */
    private fun place(player: Player, world: World, column: Long, sign: SignSpec) {
        val x = Columns.x(column)
        val z = Columns.z(column)
        val location = Location(world, x.toDouble(), sign.y.toDouble(), z.toDouble())
        val data = Material.OAK_SIGN.createBlockData { (it as Rotatable).rotation = facing(player.location.x - (x + 0.5), player.location.z - (z + 0.5)) }
        val state = data.createBlockState() as Sign
        for (side in Side.entries) sign.lines.forEachIndexed { line, text -> state.getSide(side).line(line, text) }
        player.sendBlockChange(location, data)
        player.sendBlockUpdate(location, state)
    }

    /** Shows [player] the real block where [sign] stood. */
    private fun restore(player: Player, world: World, column: Long, sign: SignSpec) {
        val block = world.getBlockAt(Columns.x(column), sign.y, Columns.z(column))
        player.sendBlockChange(block.location, block.blockData)
    }

    /** The one of a sign's 16 rotations nearest to the direction ([dx], [dz]). */
    private fun facing(dx: Double, dz: Double): BlockFace {
        // Minecraft's yaw: 0 is south (+z), a quarter turn west (-x)
        val yaw = Math.toDegrees(atan2(-dx, dz))
        return ROTATIONS[(yaw / (360.0 / ROTATIONS.size)).roundToInt().mod(ROTATIONS.size)]
    }

    /**
     * The mark of [column] seen by [player] only: blocks [Spec.bottom] to [Spec.top] of the column, glowing through the
     * terrain in the colour of its block when `editor.mark-glow` is on. The entity stands on the top block of its column
     * whatever it covers: the client draws an entity only within its view range of where it stands.
     */
    private fun spawn(player: Player, world: World, column: Long, spec: Spec): BlockDisplay {
        val x = Columns.x(column)
        val z = Columns.z(column)
        // A little larger than the blocks it covers, so that the faces of a mark and of a block do not flicker
        val translation = Vector3f(-OVERHANG, spec.bottom - spec.surface - OVERHANG, -OVERHANG)
        val scale = Vector3f(1 + 2 * OVERHANG, (spec.top - spec.bottom + 1) + 2 * OVERHANG, 1 + 2 * OVERHANG)
        val display = world.spawn(Location(world, x.toDouble(), spec.surface.toDouble(), z.toDouble()), BlockDisplay::class.java) {
            it.isVisibleByDefault = false
            it.isPersistent = false
            it.block = spec.block.createBlockData()
            it.transformation = Transformation(translation, AxisAngle4f(), scale, AxisAngle4f())
            it.brightness = Display.Brightness(15, 15)
            // Seen from as far as a builder flies above the terrain, not only from 64 blocks
            it.viewRange = VIEW_RANGE
            if (settings.markGlow) {
                it.isGlowing = true
                it.glowColorOverride = colourOf(spec.block)
            }
        }
        player.showEntity(plugin, display)
        return display
    }

    companion object {
        private const val OVERHANG = 0.01f

        /** How many blocks a spanning mark reaches over the highest top block. */
        private const val ABOVE = 2

        /** In units of 64 blocks: 256 blocks. */
        private const val VIEW_RANGE = 4f

        private const val SIGN_LINES = 4

        /** A sign's rotations, a sixteenth of a turn apart, from south towards west. */
        private val ROTATIONS = listOf(
            BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
            BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST,
            BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST,
            BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST,
        )

        /** The colour of the dye [block] is made with (LIGHT_BLUE_STAINED_GLASS is light blue), white for another block. */
        fun colourOf(block: Material): Color = DyeColor.entries.firstOrNull { block.name.startsWith("${it.name}_") }?.color ?: Color.WHITE
    }
}
