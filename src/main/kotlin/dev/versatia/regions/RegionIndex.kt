package dev.versatia.regions

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.regions.config.RegionDefinition
import dev.versatia.regions.config.RegionSettings
import dev.versatia.regions.geometry.Area
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.geometry.NestedLayer
import dev.versatia.regions.geometry.Nesting
import dev.versatia.regions.storage.GridFile
import dev.versatia.task.PluginScope
import dev.versatia.worldOrNull
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import kotlin.io.path.deleteIfExists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.World

/** A layer of a world: its grid and its regions. */
internal class Layer(val name: String, val grid: Grid, val regions: Map<String, RegionImpl>) {
    operator fun get(x: Int, z: Int) = grid[x, z]?.let(regions::getValue)

    /** The areas of the grid asked for so far, by region; the grid never changes, a changed one comes with a new layer. */
    private val areas = ConcurrentHashMap<String, Area>()

    /** The columns of region [id], null when none lies in it. */
    fun areaOf(id: String): Area? = areas[id] ?: grid.areaOf(id)?.let { areas.putIfAbsent(id, it) ?: it }
}

/** The columns a region drawn within region [parent] may hold: those [grid] gives that region. */
internal class Bounds(val parent: String, private val grid: Grid) {
    fun allows(x: Int, z: Int) = grid[x, z] == parent

    /** Whether the parent's columns are still those of these bounds. */
    fun sameAs(other: Bounds?) = other != null && other.parent == parent && other.grid === grid
}

/** A region with the world and the layer it belongs to. */
internal class RegionPlace(val world: String, val layer: Layer, val region: RegionImpl)

/**
 * The regions of every world of regions.yml, read again with their grids at start and at every reload; a failed
 * reload keeps the previous ones. Readers on any thread see one whole state. A changed grid is saved in the background,
 * and once more when the plugin stops or reloads.
 */
@LocalBean
internal class RegionIndex(private val plugin: RegionsPlugin, private val settings: RegionSettings, private val messages: Messages, private val scope: PluginScope, private val logger: Logger) {
    /** Per world name, its layers, outermost first. */
    @Volatile
    var worlds = emptyMap<String, List<Layer>>()
        private set

    /** The files of the grids changed since they were read, by world and layer; server thread only. */
    private val changed = HashMap<Pair<String, String>, Path>()
    private val saving = Any()

    /** Names builders set or removed since the messages were read, null for removed; read on any thread. */
    @Volatile
    private var renamed = emptyMap<String, Component?>()

    /** Regions created and not filled yet, which regions.yml does not hold, by id. Server thread only. */
    private val unsaved = HashMap<String, Unsaved>()

    private class Unsaved(val world: String, val layer: String, var parent: String? = null)

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun load() {
        saveChanged()
        renamed = emptyMap()
        worlds = settings.worlds.mapValues { (name, layers) ->
            val world = VersatiaEngine.worldOrNull(name)
                ?: throw IllegalStateException("Value at \"worlds.$name\" names no loaded world; loaded: ${Bukkit.getWorlds().joinToString { "\"${it.name}\"" }}")
            layers.map { layer ->
                val file = fileOf(world, layer.name)
                val grid = GridFile.read(file)
                val unknown = grid.regions - layer.regions.keys
                check(unknown.isEmpty()) {
                    "Region grid \"$file\" holds the regions ${unknown.joinToString { "\"$it\"" }}, which layer \"worlds.$name.${layer.name}\" of regions.yml lacks; " +
                        "add them there, then remove their columns with /regions delete if they are not wanted"
                }
                Layer(layer.name, grid, layer.regions.mapValues { (id, region) -> RegionImpl(region.copy(parent = settings.parents[id]), ::nameOf) })
            }.also { checkParents(name, it) }
        }
        // Regions being created outlive a reload, unless regions.yml has one of their id or lost their layer meanwhile
        unsaved.entries.removeIf { (id, at) -> locate(id) != null || layerOf(at.world, at.layer) == null }
        for ((id, at) in unsaved) {
            add(at.world, at.layer, id)
            setParent(id, at.parent)
        }
    }

    /** Fails on a parent that is not of an outer layer; only warns of columns outside their parent, not to lose any over a typo. */
    private fun checkParents(world: String, layers: List<Layer>) {
        for ((position, layer) in layers.withIndex()) for ((id, region) in layer.regions) {
            val parent = region.definition.parent ?: continue
            val at = layers.indexOfFirst { parent in it.regions }
            check(at < position) { "Value at \"parents.$id\" is \"$parent\", which is a region of no layer before \"${layer.name}\" of \"$world\"" }
            if (at < 0) {
                logger.warning("The region \"$id\" is drawn within \"$parent\", which is no region of \"$world\" now; nothing can be painted in it")
                continue
            }
            val outside = Nesting.within(layer.grid, layers[at].grid, mapOf(id to parent)).lost.values.sum()
            if (outside > 0) logger.warning("The region \"$id\" has $outside columns outside \"$parent\"; the next change of \"$parent\" removes them")
        }
    }

    /** The layers of [world] as [Nesting] takes them. */
    fun nestedLayers(world: String) = worlds[world].orEmpty().map { layer ->
        NestedLayer(layer.name, layer.grid, layer.regions.values.mapNotNull { region -> region.definition.parent?.let { region.id to it } }.toMap())
    }

    /** The columns region [id] has to stay within; null for a region without parent. */
    fun boundsOf(id: String): Bounds? {
        val place = locate(id) ?: return null
        val parent = place.region.definition.parent ?: return null
        return Bounds(parent, worlds[place.world].orEmpty().firstOrNull { parent in it.regions }?.grid ?: Grid.EMPTY)
    }

    /** Draws region [id] within [parent], or anywhere for null; regions.yml must say so too unless it is unsaved. Server thread only. */
    fun setParent(id: String, parent: String?) {
        unsaved[id]?.parent = parent
        val place = locate(id) ?: return
        changeRegions(place.world, place.layer.name) { regions -> regions + (id to RegionImpl(regions.getValue(id).definition.copy(parent = parent), ::nameOf)) }
    }

    /** Where region [id] is: its world and its layer, null when regions.yml has no such region. */
    fun locate(id: String) = worlds.firstNotNullOfOrNull { (world, layers) -> layers.firstOrNull { id in it.regions }?.let { RegionPlace(world, it, it.regions.getValue(id)) } }

    /** [layer] of [world] as it is now. */
    fun layerOf(world: String, layer: String) = worlds[world]?.firstOrNull { it.name == layer }

    /** The value keys the other regions of the layer of region [id] set and [id] does not, for suggestions. */
    fun missingKeys(id: String): Set<String> {
        val place = locate(id) ?: return emptySet()
        return place.layer.regions.values.flatMapTo(sortedSetOf()) { it.definition.values.keys } - place.region.definition.values.keys
    }

    /** The ids of every region of regions.yml. */
    val ids get() = worlds.values.flatten().flatMap { it.regions.keys }

    /** Adds region [id] to [layer] of [world] while it is created, regions.yml not holding it until [save]. Server thread only. */
    fun addUnsaved(world: String, layer: String, id: String) {
        unsaved[id] = Unsaved(world, layer)
        add(world, layer, id)
    }

    /** Whether region [id] is being created, regions.yml not holding it yet. */
    fun isUnsaved(id: String) = id in unsaved

    /** Region [id], being created, is in regions.yml now. */
    fun save(id: String) {
        unsaved.remove(id)
    }

    /** Adds region [id], with no values and no column, to [layer] of [world]; regions.yml must hold it too. Server thread only. */
    fun add(world: String, layer: String, id: String) = changeRegions(world, layer) {
        it + (id to RegionImpl(RegionDefinition(id, layer, "worlds.$world.$layer.$id", emptyMap()), ::nameOf))
    }

    /** Inserts the layer [layer] of [world], with no region, at [position] of its layers, 0 being the outermost. Server thread only. */
    fun addLayer(world: String, layer: String, position: Int, grid: Grid) {
        worlds = worlds + (world to worlds[world].orEmpty().toMutableList().apply { add(position, Layer(layer, grid, emptyMap())) })
    }

    /** Removes the layer [layer] of [world], which has no region left, and its grid file. Server thread only. */
    fun removeLayer(world: String, layer: String) {
        worlds = worlds + (world to worlds[world].orEmpty().filter { it.name != layer })
        changed.remove(world to layer)
        val file = fileOf(VersatiaEngine.worldOrNull(world) ?: return, layer)
        // Under the lock, so that a save of the layer still running cannot write the file again
        scope.launch(Dispatchers.IO) { synchronized(saving) { file.deleteIfExists() } }
    }

    /** Sets the value [key] of region [id] of [layer] of [world] to [value], removing it for null. Server thread only. */
    fun setValue(world: String, layer: String, id: String, key: String, value: Any?) = changeRegions(world, layer) { regions ->
        val definition = regions.getValue(id).definition
        val values = if (value == null) definition.values - key else definition.values + (key to value)
        regions + (id to RegionImpl(definition.copy(values = values), ::nameOf))
    }

    /** Gives region [id] the name [name] until the messages are read again, which then hold it; null for none. */
    fun rename(id: String, name: Component?) {
        renamed = renamed + (id to name)
    }

    /** Whether messages/regions.yml, or a builder since it was read, gives region [id] a name. */
    fun isNamed(id: String) = if (id in renamed) renamed[id] != null else "region.$id" in messages

    /** Removes region [id], which has no column left, from [layer] of [world]. Server thread only. */
    fun remove(world: String, layer: String, id: String) {
        unsaved.remove(id)
        changeRegions(world, layer) { it - id }
    }

    private fun changeRegions(world: String, layer: String, change: (Map<String, RegionImpl>) -> Map<String, RegionImpl>) {
        worlds = worlds.mapValues { (name, layers) -> if (name != world) layers else layers.map { if (it.name == layer) Layer(it.name, it.grid, change(it.regions)) else it } }
    }

    /** Puts [grid] in place of the grid of [layer] of [world] and saves it in the background. Server thread only. */
    fun replace(world: String, layer: String, grid: Grid) {
        worlds = worlds.mapValues { (name, layers) -> if (name != world) layers else layers.map { if (it.name == layer) Layer(it.name, grid, it.regions) else it } }
        val file = fileOf(VersatiaEngine.worldOrNull(world) ?: return, layer)
        changed[world to layer] = file
        scope.launch(Dispatchers.IO) { save(world, layer, file) }
    }

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun saveChanged() {
        for ((key, file) in changed) save(key.first, key.second, file)
        changed.clear()
    }

    /** The grid file of [layer] of [world], in the world's folder, so that it travels with the map. */
    fun fileOf(world: World, layer: String): Path = world.worldFolder.toPath().resolve(plugin.name).resolve("regions").resolve("$layer.bin")

    /** Writes the grid [layer] of [world] has when the write starts, so that the last write holds the last change. */
    private fun save(world: String, layer: String, file: Path) = synchronized(saving) {
        layerOf(world, layer)?.let { GridFile.write(it.grid, file) }
    }

    /** The name players read: the one messages/regions.yml gives, else the id itself. */
    private fun nameOf(id: String): Component =
        (if (id in renamed) renamed[id] else messages.getOrNull("region.$id")?.get()) ?: Component.text(id)
}
