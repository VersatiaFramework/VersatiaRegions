package dev.versatia.regions.editor

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.Layer
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionPlace
import dev.versatia.regions.command.HiddenSubcommands
import dev.versatia.regions.config.RegionsFile
import dev.versatia.regions.config.WorldDefinitions
import dev.versatia.regions.geometry.Columns
import dev.versatia.regions.geometry.Nesting
import dev.versatia.regions.storage.GridFile
import dev.versatia.task.PluginScope
import dev.versatia.text.Text
import dev.versatia.text.TextException
import dev.versatia.text.arg
import dev.versatia.worldOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import org.bukkit.Location
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * What builders change of the layers and regions themselves with `/regions`, written into regions.yml and
 * messages/regions.yml (see [RegionsFile]) and applied at once, with no reload. Server thread only.
 */
@LocalBean
internal class RegionCatalog(
    private val index: RegionIndex,
    private val file: RegionsFile,
    private val editor: RegionEditor,
    private val hidden: HiddenSubcommands,
    private val middles: RegionMiddles,
    private val messages: Messages,
    private val text: Text,
    private val scope: PluginScope,
    private val nesting: RegionNesting,
) {
    /** Every value key some region has, for suggestions. */
    val keys get() = index.worlds.values.flatten().flatMap { it.regions.values }.flatMap { it.definition.values.keys }.toSortedSet()

    /**
     * Creates region [id] in [layer] of [player]'s world and starts them editing its area; regions.yml holds it from its
     * first fill, so that one given up leaves nothing. A layer the world lacks is added first, as [createLayer] adds it.
     */
    fun create(player: Player, layer: String, id: String) {
        val world = player.world.name
        if (!WorldDefinitions.ID.matches(id)) return messages["editor.bad-id"].send(player, arg("name", id))
        index.locate(id)?.let { return messages["editor.taken"].send(player, arg("region", it.region.name), arg("layer", it.layer.name), arg("world", it.world)) }
        if (index.layerOf(world, layer) == null) return createLayer(player, layer, null, id)
        // A region drawn within one that was deleted still names it: the new one must lie in a layer before theirs
        val layers = index.worlds[world].orEmpty()
        val within = layers.take(layers.indexOfFirst { it.name == layer } + 1).flatMap { it.regions.values }.firstOrNull { it.definition.parent == id }
        if (within != null) return messages["parent.not-outer"].send(player, arg("parent", id), arg("region", within.name))
        index.addUnsaved(world, layer, id)
        messages["editor.created"].send(player, arg("name", id), arg("layer", layer))
        editor.start(player, id)
    }

    /**
     * Inserts the empty layer [name] at [position] of the layers of [player]'s world, 0 being the outermost; without a
     * position, while the world has layers, lists them with a clickable place between each two to put it. With a
     * [region], the region is then created in the layer.
     */
    fun createLayer(player: Player, name: String, position: Int?, region: String? = null) {
        val world = player.world.name
        val layers = index.worlds[world].orEmpty()
        if (position == null && layers.isNotEmpty() && WorldDefinitions.ID.matches(name) && layers.none { it.name == name }) return askPosition(player, name, layers, region)
        insertLayer(player, world, position ?: 0, name, region)
        if (region != null && index.layerOf(world, name) != null) create(player, name, region)
    }

    /** Inserts the empty layer [name] at [position] of the layers of [worldName], 0 being the outermost. */
    fun insertLayer(sender: CommandSender, worldName: String, position: Int, name: String, region: String? = null) {
        val world = VersatiaEngine.worldOrNull(worldName) ?: return messages["layer.unknown-world"].send(sender, arg("world", worldName))
        if (!WorldDefinitions.ID.matches(name)) return messages["layer.bad-id"].send(sender, arg("name", name))
        val layers = index.worlds[world.name].orEmpty()
        if (layers.any { it.name == name }) return messages["layer.taken"].send(sender, arg("name", name), arg("world", world.name))
        if (position > layers.size) return messages["layer.bad-position"].send(sender, arg("position", position), arg("most", layers.size))
        val gridFile = index.fileOf(world, name)
        val grid = GridFile.read(gridFile)
        if (grid.regions.isNotEmpty()) return messages["layer.file-taken"].send(sender, arg("name", name), arg("file", gridFile.toString()))
        file.addLayer(world.name, name, position)
        index.addLayer(world.name, name, position, grid)
        if (region == null) messages["layer.created"].send(sender, arg("name", name), arg("world", world.name))
        else messages["layer.created-for"].send(sender, arg("name", name), arg("world", world.name), arg("region", region))
    }

    /** Deletes the layer [name] of [player]'s world, which must hold no region, and its empty grid file. */
    fun deleteLayer(player: Player, name: String) {
        val world = player.world
        val layer = index.layerOf(world.name, name) ?: return messages["layer.unknown"].send(player, arg("name", name), arg("world", world.name))
        if (layer.regions.isNotEmpty()) return messages["layer.not-empty"].send(player, arg("name", name), arg("regions", layer.regions.keys.joinToString()))
        file.removeLayer(world.name, name)
        index.removeLayer(world.name, name)
        messages["layer.deleted"].send(player, arg("name", name), arg("world", world.name))
    }

    /**
     * Draws region [id] only within region [parent], of a layer before its own, or anywhere for `none`. Columns outside
     * the parent are removed, which [confirmed] has to allow.
     */
    fun setParent(sender: CommandSender, id: String, parent: String, confirmed: Boolean) {
        val place = index.locate(id) ?: return unknown(sender, id)
        val name = place.region.name
        if (parent == NO_PARENT) {
            if (!index.isUnsaved(id)) file.setParent(id, null)
            index.setParent(id, null)
            messages["parent.none"].send(sender, arg("region", name))
            if (sender is Player) menu(sender, id)
            return
        }
        val outer = outerLayers(place).firstOrNull { parent in it.regions }
            ?: return messages["parent.not-outer"].send(sender, arg("parent", parent), arg("region", name))
        val parentName = outer.regions.getValue(parent).name
        if (index.isUnsaved(parent)) return messages["catalog.unsaved"].send(sender, arg("region", parentName))
        val grid = place.layer.grid
        scope.launch {
            val lost = withContext(Dispatchers.Default) { Nesting.within(grid, outer.grid, mapOf(id to parent)).lost.values.sum() }
            if (index.layerOf(place.world, place.layer.name)?.grid !== grid || index.layerOf(place.world, outer.name)?.grid !== outer.grid) return@launch messages["editor.changed"].send(sender)
            if (lost > 0 && !confirmed) {
                return@launch hidden.send(sender, messages["parent.confirm"], arg("region", name), arg("id", id), arg("parent", parentName), arg("parentid", parent), arg("columns", lost))
            }
            if (!index.isUnsaved(id)) file.setParent(id, parent)
            index.setParent(id, parent)
            val cut = nesting.apply(place.world, outer.name, setOf(parent))[id] ?: 0
            messages["parent.set"].send(sender, arg("region", name), arg("parent", parentName), arg("columns", cut))
            if (sender is Player) menu(sender, id)
        }
    }

    /** The ids of the regions region [id] can be drawn within: those of the layers before its own. */
    fun parentsOf(id: String) = index.locate(id)?.let { place -> outerLayers(place).flatMap { it.regions.keys } }.orEmpty()

    private fun outerLayers(place: RegionPlace): List<Layer> {
        val layers = index.worlds[place.world].orEmpty()
        return layers.take(layers.indexOfFirst { it.name == place.layer.name })
    }

    /** Gives region [id] the name [name] players read, MiniMessage like any message; without one, it reads as its id. */
    fun rename(sender: CommandSender, id: String, name: String?) {
        val place = index.locate(id) ?: return unknown(sender, id)
        if (index.isUnsaved(id)) return messages["catalog.unsaved"].send(sender, arg("region", place.region.name))
        val parsed = try {
            name?.let { text.parse(it) }
        } catch (e: TextException) {
            return messages["catalog.bad-name"].send(sender, arg("error", e.message ?: e.javaClass.simpleName))
        }
        file.setName(id, name)
        index.rename(id, parsed)
        messages[if (parsed == null) "catalog.unnamed" else "catalog.named"].send(sender, arg("id", id), arg("region", index.locate(id)?.region?.name ?: place.region.name))
        if (sender is Player) menu(sender, id)
    }

    /**
     * Sets the value [key] of region [id] to [raw], read as `true` or `false`, a whole number, a decimal number or else
     * text; null removes it.
     */
    fun setValue(sender: CommandSender, id: String, key: String, raw: String?) {
        val place = index.locate(id) ?: return unknown(sender, id)
        if (index.isUnsaved(id)) return messages["catalog.unsaved"].send(sender, arg("region", place.region.name))
        if (!KEY.matches(key)) return messages["catalog.bad-key"].send(sender, arg("key", key))
        if (raw == null && key !in place.region.definition.values) return messages["catalog.no-value"].send(sender, arg("region", place.region.name), arg("key", key))
        val value = raw?.let(::valueOf)
        file.setValue(place.world, place.layer.name, id, key, value)
        index.setValue(place.world, place.layer.name, id, key, value)
        if (value == null) messages["catalog.unset"].send(sender, arg("region", place.region.name), arg("key", key))
        else messages["catalog.set"].send(sender, arg("region", place.region.name), arg("key", key), arg("value", value.toString()))
        if (sender is Player) menu(sender, id)
    }

    /** Lists the layers of every world, the outermost first, and the ids of their regions, each a click to its menu. */
    fun list(sender: CommandSender) {
        if (index.worlds.isEmpty()) return messages["list.empty"].send(sender)
        messages["separator"].send(sender)
        messages["list.heading"].send(sender)
        for ((world, layers) in index.worlds) {
            messages["list.world"].send(sender, arg("world", world))
            for ((position, layer) in layers.withIndex()) {
                hidden.send(sender, messages["list.add-layer"], arg("world", world), arg("position", position))
                messages["list.layer"].send(sender, arg("layer", layer.name))
                if (layer.regions.isEmpty()) messages["list.no-regions"].send(sender, arg("layer", layer.name))
                for ((id, region) in layer.regions) {
                    hidden.send(sender, messages[if (index.isUnsaved(id)) "list.region-unsaved" else "list.region"], arg("id", id))
                    region.definition.parent?.let { messages["list.parent"].send(sender, arg("parent", it)) }
                }
            }
            hidden.send(sender, messages["list.add-layer"], arg("world", world), arg("position", layers.size))
        }
    }

    /**
     * Shows [player] the menu of region [id]: where it is and how many columns it has, its name and its values, each a
     * click to change or remove, and clicks to add a value, to change its area and to delete it.
     */
    fun menu(player: Player, id: String) {
        val place = index.locate(id) ?: return unknown(player, id)
        val grid = place.layer.grid
        scope.launch {
            val columns = withContext(Dispatchers.Default) { grid.areaOf(id)?.size ?: 0 }
            val region = index.locate(id)?.region ?: return@launch unknown(player, id)
            val ofId = arg("id", id)
            messages["separator"].send(player)
            messages["menu.heading"].send(player, arg("region", region.name), ofId, arg("layer", place.layer.name), arg("world", place.world), arg("columns", columns))
            val parent = region.definition.parent
            if (parent != null) hidden.send(player, messages["menu.parent"], ofId, arg("parent", parent))
            else if (parentsOf(id).isNotEmpty()) hidden.send(player, messages["menu.no-parent"], ofId)
            if (index.isUnsaved(id)) messages["menu.unsaved"].send(player, ofId)
            else {
                if (index.isNamed(id)) hidden.send(player, messages["menu.name"], arg("region", region.name), ofId) else messages["menu.no-name"].send(player, ofId)
                messages["menu.values"].send(player, ofId)
                for ((key, value) in region.definition.values) hidden.send(player, messages["menu.value"], ofId, arg("key", key), arg("value", value.toString()))
                val missing = index.missingKeys(id).map { messages["menu.key"].get(ofId, arg("key", it)) }
                if (missing.isNotEmpty()) messages["menu.missing-keys"].send(player, arg("keys", Component.join(JoinConfiguration.commas(true), missing)))
            }
            hidden.send(player, messages[if (editor.builderOf(player)?.region == id) "menu.actions-editing" else "menu.actions"], ofId)
        }
    }

    /**
     * Teleports [player] to the middle of region [id] (see [RegionMiddles]), where its sign stands, onto the highest
     * block there.
     */
    fun teleport(player: Player, id: String) {
        val place = index.locate(id) ?: return unknown(player, id)
        val world = VersatiaEngine.worldOrNull(place.world) ?: return unknown(player, id)
        val grid = place.layer.grid
        scope.launch {
            val middle = middles.of(grid, id) ?: return@launch messages["catalog.no-area"].send(player, arg("region", place.region.name))
            val x = Columns.x(middle)
            val z = Columns.z(middle)
            world.getChunkAtAsync(x shr 4, z shr 4).await()
            val target = Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1.0, z + 0.5, player.location.yaw, player.location.pitch)
            if (player.teleportAsync(target).await()) messages["catalog.teleported"].send(player, arg("region", place.region.name))
        }
    }

    private fun askPosition(player: Player, name: String, layers: List<Layer>, region: String?) {
        val slot = messages[if (region == null) "layer.slot" else "layer.slot-for"]
        val forRegion = arg("region", region.orEmpty())
        messages["layer.where"].send(player, arg("name", name), arg("world", player.world.name))
        for ((position, layer) in layers.withIndex()) {
            hidden.send(player, slot, arg("name", name), arg("position", position), forRegion)
            messages["layer.line"].send(player, arg("layer", layer.name), arg("number", position + 1))
        }
        hidden.send(player, slot, arg("name", name), arg("position", layers.size), forRegion)
    }

    private fun unknown(sender: CommandSender, id: String) =
        messages["editor.unknown-region"].send(sender, arg("name", id), arg("known", index.ids.joinToString().ifEmpty { "none" }))

    private fun valueOf(raw: String): Any = raw.toBooleanStrictOrNull() ?: raw.toIntOrNull() ?: raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: raw

    private companion object {
        val KEY = Regex("[A-Za-z0-9_-]+")

        const val NO_PARENT = "none"
    }
}
