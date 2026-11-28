package dev.versatia.regions

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionsPlugin
import dev.versatia.regions.config.RegionSettings
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.storage.GridFile
import dev.versatia.worldOrNull
import java.nio.file.Path
import org.bukkit.Bukkit
import org.bukkit.World

/** A layer of a world: its grid and its regions. */
internal class Layer(val name: String, val grid: Grid, val regions: Map<String, RegionImpl>) {
    operator fun get(x: Int, z: Int) = grid[x, z]?.let(regions::getValue)
}

/**
 * The regions of every world of regions.yml, read again with their grids at start and at every reload; a failed
 * reload keeps the previous ones. Readers on any thread see one whole state.
 */
@LocalBean
internal class RegionIndex(private val plugin: RegionsPlugin, private val settings: RegionSettings, private val messages: Messages) {
    /** Per world name, its layers, outermost first. */
    @Volatile
    var worlds = emptyMap<String, List<Layer>>()
        private set

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun load() {
        val unnamed = settings.worlds.values.flatten().flatMap { it.regions.keys }.filter { nameKey(it) !in messages }
        check(unnamed.isEmpty()) { "messages/regions.yml has no name for the regions ${unnamed.joinToString { "\"$it\"" }} of regions.yml; add ${nameKey(unnamed.first())}: \"...\"" }
        worlds = settings.worlds.mapValues { (name, layers) ->
            val world = VersatiaEngine.worldOrNull(name)
                ?: throw IllegalStateException("Value at \"worlds.$name\" names no loaded world; loaded: ${Bukkit.getWorlds().joinToString { "\"${it.name}\"" }}")
            layers.map { layer ->
                val file = fileOf(world, layer.name)
                val grid = GridFile.read(file)
                val unknown = grid.regions - layer.regions.keys
                check(unknown.isEmpty()) { "Region grid \"$file\" holds the regions ${unknown.joinToString { "\"$it\"" }}, which layer \"worlds.$name.${layer.name}\" of regions.yml lacks; add them there" }
                Layer(layer.name, grid, layer.regions.mapValues { (_, region) -> RegionImpl(region) { messages[nameKey(it)].get() } })
            }
        }
    }

    /** The grid file of [layer] of [world], in the world's folder, so that it travels with the map. */
    fun fileOf(world: World, layer: String): Path = world.worldFolder.toPath().resolve(plugin.name).resolve("regions").resolve("$layer.bin")

    private fun nameKey(region: String) = "region.$region"
}
