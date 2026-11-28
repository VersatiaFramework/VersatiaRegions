package dev.versatia.regions.editor

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionPlace
import dev.versatia.regions.RegionTracker
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.event.RegionShapesChangedEvent
import dev.versatia.regions.geometry.Area
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.geometry.Painted
import dev.versatia.regions.geometry.Painting
import dev.versatia.task.PluginScope
import dev.versatia.text.arg
import dev.versatia.worldOrNull
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Turns outlines into regions: fills from a column (see [Painting]), asks the builder which side to cut when the shape
 * covers other regions, and deletes a region's columns. The work runs off the server thread on the grid as it was;
 * a grid changed meanwhile asks for the fill again. See docs/regions.md.
 */
@LocalBean
internal class RegionPainter(
    private val index: RegionIndex,
    private val drafts: Drafts,
    private val renderer: OutlineRenderer,
    private val tracker: RegionTracker,
    private val messages: Messages,
    private val scope: PluginScope,
) {
    /** A shape covering other regions, waiting for its builder to choose which side to cut. */
    private class Choice(val region: String, val grid: Grid, val shape: Area, val overlaps: Set<String>, val until: TimeSource.Monotonic.ValueTimeMark)

    private val choices = HashMap<UUID, Choice>()

    /** Fills the region [place] names from ([x], [z]) with the outline drawn for it. */
    fun fill(player: Player, place: RegionPlace, x: Int, z: Int) {
        val target = place.region.id
        val grid = place.layer.grid
        val outline = drafts[target].snapshot()
        choices.remove(player.uniqueId)
        scope.launch {
            val painted = withContext(Dispatchers.Default) { Painting.fill(grid, target, outline, x, z) }
            if (!isCurrent(place, grid)) return@launch messages["editor.changed"].send(player)
            when (painted) {
                is Painted.Shape -> if (painted.overlaps.isEmpty()) commit(player, place, grid, painted.area, emptySet(), cutExisting = false) else {
                    choices[player.uniqueId] = Choice(target, grid, painted.area, painted.overlaps.keys, TimeSource.Monotonic.markNow() + CHOICE)
                    val covered = painted.overlaps.map { (id, columns) -> Component.text().append(nameOf(id)).append(Component.text(" ($columns)")).build() }
                    messages["editor.conflict"].send(player, arg("count", painted.overlaps.values.sum()), arg("regions", Component.join(JoinConfiguration.commas(true), covered)))
                }
                is Painted.Open -> messages["editor.open"].send(player, arg("x", painted.x), arg("z", painted.z))
                is Painted.InRegion -> messages["editor.in-region"].send(player, arg("region", nameOf(painted.region)))
                Painted.OnOutline -> messages["editor.on-outline"].send(player)
                is Painted.TooLarge -> messages["editor.too-large"].send(player, arg("columns", painted.columns))
            }
        }
    }

    /** Applies the shape [player] was asked about, cutting the existing regions or the new one. */
    fun resolve(player: Player, cutExisting: Boolean) {
        val choice = choices.remove(player.uniqueId)?.takeIf { it.until.hasNotPassedNow() } ?: return messages["editor.no-choice"].send(player)
        val place = index.locate(choice.region) ?: return messages["editor.region-gone"].send(player, arg("name", choice.region))
        scope.launch { commit(player, place, choice.grid, choice.shape, choice.overlaps, cutExisting) }
    }

    /** Deletes every column of region [id]; without [confirmed], only says how many it would delete. */
    fun delete(sender: CommandSender, id: String, confirmed: Boolean) {
        val place = index.locate(id) ?: return messages["editor.unknown-region"].send(sender, arg("name", id), arg("known", index.ids.joinToString().ifEmpty { "none" }))
        val grid = place.layer.grid
        scope.launch {
            val area = withContext(Dispatchers.Default) { grid.areaOf(id) } ?: return@launch messages["editor.delete-empty"].send(sender, arg("region", place.region.name))
            if (!confirmed) return@launch messages["editor.delete-confirm"].send(sender, arg("region", place.region.name), arg("id", id), arg("columns", area.size))
            val deleted = withContext(Dispatchers.Default) { grid.edit { area.forEach { x, z -> this[x, z] = null } } }
            if (!isCurrent(place, grid)) return@launch messages["editor.changed"].send(sender)
            changed(place, deleted, setOf(id))
            messages["editor.deleted"].send(sender, arg("region", place.region.name), arg("columns", area.size))
        }
    }

    private suspend fun commit(player: Player, place: RegionPlace, grid: Grid, shape: Area, overlaps: Set<String>, cutExisting: Boolean) {
        val target = place.region.id
        val (painted, columns, broken) = withContext(Dispatchers.Default) {
            val painted = Painting.apply(grid, target, shape, cutExisting)
            Triple(painted, painted.areaOf(target)?.size ?: 0, Painting.broken(painted, overlaps + target))
        }
        if (!isCurrent(place, grid)) return messages["editor.changed"].send(player)
        drafts[target].clear()
        changed(place, painted, overlaps + target)
        messages["editor.filled"].send(player, arg("region", place.region.name), arg("columns", columns))
        for ((region, pieces) in broken) {
            if (pieces == 0) messages["editor.gone"].send(player, arg("region", nameOf(region)))
            else messages["editor.pieces"].send(player, arg("region", nameOf(region)), arg("pieces", pieces))
        }
    }

    /** Puts [grid] in place, shows it to the builders and tells listeners and the players standing on it. */
    private fun changed(place: RegionPlace, grid: Grid, regions: Set<String>) {
        index.replace(place.world, place.layer.name, grid)
        renderer.refresh(place.world, place.layer.name)
        val world = VersatiaEngine.worldOrNull(place.world) ?: return
        RegionShapesChangedEvent(world, place.layer.name, regions.mapNotNull { index.locate(it)?.region }).callEvent()
        tracker.recheck(place.world)
    }

    /** Whether the layer of [place] still has [grid], so that a change worked out from it may replace it. */
    private fun isCurrent(place: RegionPlace, grid: Grid) = index.layerOf(place.world, place.layer.name)?.grid === grid

    private fun nameOf(id: String): Component = index.locate(id)?.region?.name ?: Component.text(id)

    private companion object {
        val CHOICE = 60.seconds
    }
}
