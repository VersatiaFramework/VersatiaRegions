package dev.versatia.regions

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.regions.config.RegionSettings
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.storage.GridFile
import dev.versatia.task.PluginScope
import dev.versatia.worldOrNull
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.World

/** A layer of a world: its grid and its regions. */
internal class Layer(val name: String, val grid: Grid, val regions: Map<String, RegionImpl>) {
    operator fun get(x: Int, z: Int) = grid[x, z]?.let(regions::getValue)
}

/** A region with the world and the layer it belongs to. */
internal class RegionPlace(val world: String, val layer: Layer, val region: RegionImpl)

/**
 * The regions of every world of regions.yml, read again with their grids at start and at every reload; a failed
 * reload keeps the previous ones. Readers on any thread see one whole state. A changed grid is saved in the background,
 * and once more when the plugin stops or reloads.
 */
@LocalBean
internal class RegionIndex(private val plugin: RegionsPlugin, private val settings: RegionSettings, private val messages: Messages, private val scope: PluginScope) {
    /** Per world name, its layers, outermost first. */
    @Volatile
    var worlds = emptyMap<String, List<Layer>>()
        private set

    /** The files of the grids changed since they were read, by world and layer; server thread only. */
    private val changed = HashMap<Pair<String, String>, Path>()
    private val saving = Any()

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun load() {
        saveChanged()
        val unnamed = settings.worlds.values.flatten().flatMap { it.regions.keys }.filter { nameKey(it) !in messages }
        check(unnamed.isEmpty()) { "messages/regions.yml has no name for the regions ${unnamed.joinToString { "\"$it\"" }} of regions.yml; add ${nameKey(unnamed.first())}: \"...\"" }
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
                Layer(layer.name, grid, layer.regions.mapValues { (_, region) -> RegionImpl(region) { messages[nameKey(it)].get() } })
            }
        }
    }

    /** Where region [id] is: its world and its layer, null when regions.yml has no such region. */
    fun locate(id: String) = worlds.firstNotNullOfOrNull { (world, layers) -> layers.firstOrNull { id in it.regions }?.let { RegionPlace(world, it, it.regions.getValue(id)) } }

    /** [layer] of [world] as it is now. */
    fun layerOf(world: String, layer: String) = worlds[world]?.firstOrNull { it.name == layer }

    /** The ids of every region of regions.yml. */
    val ids get() = worlds.values.flatten().flatMap { it.regions.keys }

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

    private fun nameKey(region: String) = "region.$region"
}
