package dev.versatia.regions.editor

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.Bounds
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionPlace
import dev.versatia.regions.RegionTracker
import dev.versatia.regions.command.HiddenSubcommands
import dev.versatia.regions.config.RegionsFile
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.event.RegionShapesChangedEvent
import dev.versatia.regions.geometry.Area
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.geometry.NestedLayer
import dev.versatia.regions.geometry.Nesting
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
    private val file: RegionsFile,
    private val hidden: HiddenSubcommands,
    private val messages: Messages,
    private val scope: PluginScope,
    private val nesting: RegionNesting,
) {
    /**
     * A shape waiting for its builder: to choose which side to cut ([cutExisting] null), or to confirm that regions drawn
     * within lose columns.
     */
    private class Choice(val region: String, val grid: Grid, val shape: Area, val overlaps: Set<String>, val cutExisting: Boolean?, val until: TimeSource.Monotonic.ValueTimeMark)

    private val choices = HashMap<UUID, Choice>()

    /**
     * Writes the outline drawn for the region [place] names into it, with what it encloses. An outline that encloses
     * nothing is first closed by [close], returning true, and written at the next call; one [close] cannot close is
     * written as it is.
     */
    fun fill(player: Player, place: RegionPlace, close: () -> Boolean) {
        val target = place.region.id
        val grid = place.layer.grid
        val draft = drafts[target]
        val outline = draft.snapshot()
        val saved = draft.saved
        val bounds = index.boundsOf(target)
        choices.remove(player.uniqueId)
        scope.launch {
            val painted = withContext(Dispatchers.Default) { Painting.fill(grid, target, outline, saved, bounds.filter()) }
            if (!isCurrent(place, grid)) return@launch messages["editor.changed"].send(player)
            when (painted) {
                is Painted.Shape -> when {
                    !painted.closed && close() -> Unit
                    // An open outline written as it is would leave a region that has columns only a line of them
                    !painted.closed && grid.areaOf(target) != null -> messages["editor.open-outline"].send(player, arg("region", place.region.name))
                    painted.overlaps.isEmpty() -> commit(player, place, grid, painted.area, emptySet(), cutExisting = false)
                    else -> {
                        choices[player.uniqueId] = Choice(target, grid, painted.area, painted.overlaps.keys, null, TimeSource.Monotonic.markNow() + CHOICE)
                        val covered = painted.overlaps.map { (id, columns) -> Component.text().append(nameOf(id)).append(Component.text(" ($columns)")).build() }
                        hidden.send(player, messages["editor.conflict"], arg("count", painted.overlaps.values.sum()), arg("regions", Component.join(JoinConfiguration.commas(true), covered)))
                    }
                }
                Painted.Empty -> messages["editor.empty-outline"].send(player)
                Painted.Outside -> outside(player, place, bounds)
                is Painted.TooLarge -> messages["editor.too-large"].send(player, arg("columns", painted.columns))
            }
        }
    }

    /** Applies the shape [player] was asked about, cutting the existing regions or the new one. */
    fun resolve(player: Player, cutExisting: Boolean) {
        val choice = waiting(player) { it.cutExisting == null } ?: return
        resume(player, choice, cutExisting, confirmed = false)
    }

    /** Applies the shape [player] was warned about: regions drawn within lose columns. */
    fun confirm(player: Player) {
        val choice = waiting(player) { it.cutExisting != null } ?: return
        resume(player, choice, choice.cutExisting == true, confirmed = true)
    }

    /** The choice of [kind] waiting for [player], taken from the waiting ones; null after saying there is none. */
    private fun waiting(player: Player, kind: (Choice) -> Boolean): Choice? {
        val choice = choices[player.uniqueId]?.takeIf { it.until.hasNotPassedNow() && kind(it) }
        if (choice == null) messages["editor.no-choice"].send(player) else choices.remove(player.uniqueId)
        return choice
    }

    private fun resume(player: Player, choice: Choice, cutExisting: Boolean, confirmed: Boolean) {
        val place = index.locate(choice.region) ?: return messages["editor.region-gone"].send(player, arg("name", choice.region))
        scope.launch { commit(player, place, choice.grid, choice.shape, choice.overlaps, cutExisting, confirmed) }
    }

    /**
     * Deletes region [id]: its columns, its outline and its entry of regions.yml, values included, and its layer when it
     * was the last region there; without [confirmed], only says what it would delete.
     */
    fun delete(sender: CommandSender, id: String, confirmed: Boolean) {
        val place = index.locate(id) ?: return messages["editor.unknown-region"].send(sender, arg("name", id), arg("known", index.ids.joinToString().ifEmpty { "none" }))
        val grid = place.layer.grid
        scope.launch {
            val area = withContext(Dispatchers.Default) { grid.areaOf(id) }
            val columns = arg("columns", area?.size ?: 0)
            val last = place.layer.regions.keys == setOf(id)
            if (!confirmed) {
                if (area != null) {
                    val layers = index.nestedLayers(place.world)
                    val lost = withContext(Dispatchers.Default) { lossOf(layers, place.layer.name, grid.edit { area.forEach { x, z -> this[x, z] = null } }, setOf(id)) }
                    if (lost.isNotEmpty()) messages["editor.delete-nested"].send(sender, arg("regions", listOfLost(lost)))
                }
                return@launch messages[if (last) "editor.delete-confirm-layer" else "editor.delete-confirm"].send(sender, arg("region", place.region.name), arg("id", id), arg("layer", place.layer.name), columns)
            }
            if (area != null) {
                val deleted = withContext(Dispatchers.Default) { grid.edit { area.forEach { x, z -> this[x, z] = null } } }
                if (!isCurrent(place, grid)) return@launch messages["editor.changed"].send(sender)
                changed(sender, place, deleted, setOf(id))
            }
            if (!index.isUnsaved(id)) file.remove(place.world, place.layer.name, id)
            index.remove(place.world, place.layer.name, id)
            drafts.drop(id)
            renderer.refresh(place.world, place.layer.name)
            messages["editor.deleted"].send(sender, arg("region", place.region.name), columns)
            if (index.layerOf(place.world, place.layer.name)?.regions?.isEmpty() != true) return@launch
            file.removeLayer(place.world, place.layer.name)
            index.removeLayer(place.world, place.layer.name)
            messages["layer.deleted"].send(sender, arg("name", place.layer.name), arg("world", place.world))
        }
    }

    private suspend fun commit(player: Player, place: RegionPlace, grid: Grid, shape: Area, overlaps: Set<String>, cutExisting: Boolean, confirmed: Boolean = false) {
        val target = place.region.id
        // The parent may have changed while the builder was choosing
        val bounds = index.boundsOf(target)
        val (kept, painted, broken) = withContext(Dispatchers.Default) {
            val kept = Painting.cut(shape, bounds.filter())
            val painted = Painting.apply(grid, target, kept, cutExisting)
            Triple(kept, painted, Painting.broken(painted, overlaps + target))
        }
        if (kept.size == 0) return outside(player, place, bounds)
        val (columns, border) = withContext(Dispatchers.Default) { (painted.areaOf(target)?.size ?: 0) to painted.borderOf(target) }
        val layers = index.nestedLayers(place.world)
        val lost = withContext(Dispatchers.Default) { lossOf(layers, place.layer.name, painted, overlaps + target) }
        if (!isCurrent(place, grid) || bounds != null && !bounds.sameAs(index.boundsOf(target))) return messages["editor.changed"].send(player)
        if (lost.isNotEmpty() && !confirmed) {
            choices[player.uniqueId] = Choice(target, grid, kept, overlaps, cutExisting, TimeSource.Monotonic.markNow() + CHOICE)
            return hidden.send(player, messages["editor.nested-loss"], arg("regions", listOfLost(lost)))
        }
        // A region being created is written into regions.yml with its first columns
        if (columns > 0 && index.isUnsaved(target)) {
            file.add(place.world, place.layer.name, target)
            index.locate(target)?.region?.definition?.parent?.let { file.setParent(target, it) }
            index.save(target)
        }
        // The outline goes on from the new shape, so that the builder keeps editing it
        drafts[target].reset(border)
        changed(player, place, painted, overlaps + target)
        messages["editor.filled"].send(player, arg("region", place.region.name), arg("columns", columns))
        suggest(player, place)
        for ((region, pieces) in broken) {
            if (pieces == 0) messages["editor.gone"].send(player, arg("region", nameOf(region)))
            else messages["editor.pieces"].send(player, arg("region", nameOf(region)), arg("pieces", pieces))
        }
    }

    /** What the regions drawn within would lose if [layer] got [grid], by region. */
    private fun lossOf(layers: List<NestedLayer>, layer: String, grid: Grid, regions: Set<String>): Map<String, Int> {
        val changed = layers.map { if (it.name == layer) NestedLayer(layer, grid, it.parents) else it }
        return Nesting.cascade(changed, layer, regions).values.flatMap { it.lost.entries }.associate { it.key to it.value }
    }

    private fun listOfLost(lost: Map<String, Int>) = Component.join(
        JoinConfiguration.commas(true),
        lost.map { (id, columns) -> Component.text().append(nameOf(id)).append(Component.text(" ($columns)")).build() },
    )

    private fun outside(player: Player, place: RegionPlace, bounds: Bounds?) =
        messages["editor.outside-parent"].send(player, arg("region", place.region.name), arg("parent", nameOf(bounds?.parent.orEmpty())))

    /**
     * Suggests what a freshly filled region may want next: a name while it has none, a value, and the keys other regions
     * of its layer set and it does not, each a click that puts the command into the chat box.
     */
    private fun suggest(player: Player, place: RegionPlace) {
        val id = place.region.id
        if (!index.isNamed(id)) messages["editor.next-name"].send(player, arg("id", id))
        for (key in index.missingKeys(id).take(MAX_KEYS)) messages["editor.next-key"].send(player, arg("id", id), arg("key", key))
        messages["editor.next-value"].send(player, arg("id", id))
    }

    /** Puts [grid] in place, shows it to the builders and tells listeners and the players standing on it. */
    private fun changed(sender: CommandSender, place: RegionPlace, grid: Grid, regions: Set<String>) {
        index.replace(place.world, place.layer.name, grid)
        renderer.refresh(place.world, place.layer.name)
        val world = VersatiaEngine.worldOrNull(place.world) ?: return
        RegionShapesChangedEvent(world, place.layer.name, regions.mapNotNull { index.locate(it)?.region }).callEvent()
        tracker.recheck(place.world)
        val lost = nesting.apply(place.world, place.layer.name, regions)
        if (lost.isNotEmpty()) messages["editor.nested-cut"].send(sender, arg("regions", listOfLost(lost)))
    }

    private fun Bounds?.filter(): (Int, Int) -> Boolean = if (this == null) { _, _ -> true } else ::allows

    /** Whether the layer of [place] still has [grid], so that a change worked out from it may replace it. */
    private fun isCurrent(place: RegionPlace, grid: Grid) = index.layerOf(place.world, place.layer.name)?.grid === grid

    private fun nameOf(id: String): Component = index.locate(id)?.region?.name ?: Component.text(id)

    private companion object {
        val CHOICE = 60.seconds
        const val MAX_KEYS = 5
    }
}
