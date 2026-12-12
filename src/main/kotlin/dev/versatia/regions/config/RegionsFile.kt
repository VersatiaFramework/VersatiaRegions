package dev.versatia.regions.config

import dev.versatia.di.LocalBean
import dev.versatia.regions.RegionsPlugin
import java.io.File
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration

/**
 * Writes what builders change with `/regions` into regions.yml and messages/regions.yml of the data folder, keeping
 * everything else of the files, their comments included, so that the admin finds it there. Server thread only.
 */
@LocalBean
internal class RegionsFile(plugin: RegionsPlugin) {
    private val regions = plugin.dataFolder.resolve(RegionSettings.FILE)
    private val names = plugin.dataFolder.resolve("messages").resolve(RegionSettings.FILE)

    /** Adds region [id], with no values, to [layer] of [world]. */
    fun add(world: String, layer: String, id: String) = change(regions) { it.createSection(pathOf(world, layer, id)) }

    /** Removes region [id] of [layer] of [world], its values included, and its name. */
    fun remove(world: String, layer: String, id: String) {
        change(regions) { it.set(pathOf(world, layer, id), null) }
        setName(id, null)
    }

    /** Sets the value [key] of region [id] to [value], removing it for null. */
    fun setValue(world: String, layer: String, id: String, key: String, value: Any?) = change(regions) { it.set("${pathOf(world, layer, id)}.$key", value) }

    /** Sets the name of region [id] players read, as MiniMessage, removing it for null. */
    fun setName(id: String, name: String?) = change(names) { it.set("region.$id", name) }

    /**
     * Inserts the empty layer [layer] at [position] of the layers of [world], 0 being the outermost; the world's section
     * is written again in the new order, which drops the comments inside it.
     */
    fun addLayer(world: String, layer: String, position: Int) = change(regions) { yaml ->
        val path = "worlds.$world"
        val layers = yaml.getConfigurationSection(path)?.let(::asMap).orEmpty().toList().toMutableList()
        layers.add(position, layer to emptyMap<String, Any>())
        yaml.set(path, null)
        yaml.createSection(path, layers.toMap())
    }

    /** Removes the layer [layer] of [world], its parent included. */
    fun removeLayer(world: String, layer: String) = change(regions) {
        it.set("worlds.$world.$layer", null)
        it.set("parents.$world.$layer", null)
    }

    /** Sets the region [layer] of [world] is drawn within, removing it for null. */
    fun setParent(world: String, layer: String, parent: String?) = change(regions) { it.set("parents.$world.$layer", parent) }

    /** [section] as nested maps, in the order of its keys. */
    private fun asMap(section: ConfigurationSection): Map<String, Any?> = section.getKeys(false).associateWith { key ->
        section.get(key).let { if (it is ConfigurationSection) asMap(it) else it }
    }

    private fun change(file: File, edit: (YamlConfiguration) -> Unit) {
        val yaml = YamlConfiguration.loadConfiguration(file)
        edit(yaml)
        yaml.save(file)
    }

    private fun pathOf(world: String, layer: String, id: String) = "worlds.$world.$layer.$id"
}
