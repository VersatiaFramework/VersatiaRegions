package dev.versatia.regions.config

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.onlinePlayers
import dev.versatia.regions.command.RegionsCommand
import dev.versatia.regions.RegionsPlugin
import dev.versatia.text.arg
import java.io.File
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration

/**
 * Writes what builders change with `/regions` into regions.yml and messages/regions.yml of the data folder, keeping
 * everything else of the files, their comments included, so that the admin finds it there. Server thread only.
 */
@LocalBean
internal class RegionsFile(private val plugin: RegionsPlugin, private val messages: Messages) {
    private val regions = plugin.dataFolder.resolve(RegionSettings.FILE)
    private val names = plugin.dataFolder.resolve("messages").resolve(RegionSettings.FILE)

    /** Adds region [id], with no values, to [layer] of [world]. */
    fun add(world: String, layer: String, id: String) = change(regions) { it.createSection(pathOf(world, layer, id)) }

    /** Removes region [id] of [layer] of [world], its values included, and its name. */
    fun remove(world: String, layer: String, id: String) {
        change(regions) {
            it.set(pathOf(world, layer, id), null)
            it.set("parents.$id", null)
        }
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

    /** Removes the layer [layer] of [world]. */
    fun removeLayer(world: String, layer: String) = change(regions) { it.set("worlds.$world.$layer", null) }

    /** Sets the region that region [id] is drawn within, removing it for null. */
    fun setParent(id: String, parent: String?) = change(regions) { it.set("parents.$id", parent) }

    /** [section] as nested maps, in the order of its keys. */
    private fun asMap(section: ConfigurationSection): Map<String, Any?> = section.getKeys(false).associateWith { key ->
        section.get(key).let { if (it is ConfigurationSection) asMap(it) else it }
    }

    /**
     * Edits [file] without ever overwriting one that does not read: the operation is aborted, nothing is written, and the
     * builders online are told why (the exception goes on to the caller, so that nothing is applied that the file lacks).
     */
    private fun change(file: File, edit: (YamlConfiguration) -> Unit) {
        try {
            YamlFiles.change(file, edit)
        } catch (e: UnreadableYamlException) {
            plugin.logger.severe("${e.message}; nothing was written. Fix the file, then reload VersatiaRegions.")
            val error = arg("error", e.cause?.message?.lineSequence()?.firstOrNull().orEmpty())
            for (player in VersatiaEngine.onlinePlayers) {
                if (player.hasPermission(RegionsCommand.PERMISSION)) messages["file.unreadable"].send(player, arg("file", file.name), error)
            }
            throw e
        }
    }

    private fun pathOf(world: String, layer: String, id: String) = "worlds.$world.$layer.$id"
}
