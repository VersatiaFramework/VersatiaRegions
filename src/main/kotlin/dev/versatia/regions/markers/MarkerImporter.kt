package dev.versatia.regions.markers

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionsPlugin
import dev.versatia.regions.config.RegionsFile
import dev.versatia.regions.editor.RegionNesting
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.event.RegionShapesChangedEvent
import dev.versatia.regions.geometry.Columns
import dev.versatia.regions.geometry.Grid
import dev.versatia.regions.storage.GridFile
import dev.versatia.task.PluginScope
import dev.versatia.text.Text
import dev.versatia.text.TextException
import dev.versatia.text.arg
import dev.versatia.worldOrNull
import java.io.File
import java.util.logging.Logger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.World
import org.bukkit.command.CommandSender
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration

/**
 * `/regions import <file>`: paints regions where the blocks an import file of `imports/` names lie under a world's map
 * (see [MarkerImport]). It reads every chunk the world's region files hold, never generating one, through the server,
 * which brings chunks of older versions up to date, a few at a time, then writes the layers, regions, names and values
 * as /regions would and puts each marked column into its region, the other columns keeping theirs. One import at a
 * time; it runs on the server thread between ticks.
 */
@LocalBean
internal class MarkerImporter(
    private val plugin: RegionsPlugin,
    private val index: RegionIndex,
    private val file: RegionsFile,
    private val renderer: OutlineRenderer,
    private val messages: Messages,
    private val text: Text,
    private val logger: Logger,
    private val scope: PluginScope,
    private val nesting: RegionNesting,
) {
    private val folder = plugin.dataFolder.resolve(FOLDER)
    private var running: Job? = null

    /** The import files of `imports/`, by name without `.yml`. */
    val files get() = folder.listFiles { it: File -> it.isFile && it.extension == "yml" }?.map { it.nameWithoutExtension }?.sorted().orEmpty()

    fun start(sender: CommandSender, name: String) {
        if (running?.isActive == true) return messages["import.running"].send(sender)
        val source = folder.resolve("$name.yml")
        if (!source.isFile) return messages["import.unknown-file"].send(sender, arg("file", name), arg("folder", "plugins/${plugin.name}/$FOLDER"), arg("known", files.joinToString().ifEmpty { "none" }))
        val import = try {
            MarkerImport.read(YamlConfiguration().apply { load(source) }).also(::check)
        } catch (e: IllegalArgumentException) {
            return messages["import.bad-file"].send(sender, arg("file", name), arg("error", e.message ?: e.javaClass.simpleName))
        } catch (e: InvalidConfigurationException) {
            return messages["import.bad-file"].send(sender, arg("file", name), arg("error", e.message ?: e.javaClass.simpleName))
        }
        running = scope.launch { run(sender, name, import) }
    }

    /** What [import] asks of this server that it cannot give: checked before any chunk is read, so that a wrong file changes nothing. */
    private fun check(import: MarkerImport) {
        val world = requireNotNull(VersatiaEngine.worldOrNull(import.world)) { "Value at \"world\" is \"${import.world}\", which no loaded world is" }
        for (layer in import.layers) {
            require(layer.y in world.minHeight..<world.maxHeight) { "Value at \"layers.${layer.name}.y\" is ${layer.y}, outside the world, from ${world.minHeight} to ${world.maxHeight - 1}" }
            if (index.layerOf(world.name, layer.name) == null) {
                val grid = GridFile.read(index.fileOf(world, layer.name))
                require(grid.regions.isEmpty()) { "Layer \"${layer.name}\" is new, but its file \"${index.fileOf(world, layer.name)}\" holds regions of an earlier layer of that name; move it away or name the layer otherwise" }
            }
            for (region in layer.regions) {
                val place = index.locate(region.id)
                require(place == null || place.world == world.name && place.layer.name == layer.name && !index.isUnsaved(region.id)) {
                    "Value at \"layers.${layer.name}.regions.${region.id}\" is region \"${region.id}\", which \"${place?.world}\" has in its layer \"${place?.layer?.name}\"" +
                        if (place != null && index.isUnsaved(place.region.id)) " and a builder creates now" else ""
                }
                region.name?.let { name ->
                    try {
                        text.parse(name)
                    } catch (e: TextException) {
                        throw IllegalArgumentException("Value at \"layers.${layer.name}.regions.${region.id}.name\" does not read: ${e.message}")
                    }
                }
            }
        }
    }

    private suspend fun run(sender: CommandSender, name: String, import: MarkerImport) {
        val started = TimeSource.Monotonic.markNow()
        val world = VersatiaEngine.worldOrNull(import.world) ?: return messages["import.bad-file"].send(sender, arg("file", name), arg("error", "the world \"${import.world}\" is gone"))
        val chunks = withContext(Dispatchers.IO) { RegionFiles.chunksIn(world.worldFolder.toPath().resolve("region"), import.bounds) }
        messages["import.started"].send(sender, arg("world", world.name), arg("chunks", chunks.size))
        val harvest = MarkerHarvest(import)
        var next = 0
        var read = 0
        var skipped = 0
        var reported = TimeSource.Monotonic.markNow()
        // Every reader runs on the server thread, so that they share these counters and the harvest without locks
        coroutineScope {
            repeat(PARALLEL) {
                launch {
                    while (next < chunks.size) {
                        val key = chunks[next++]
                        val chunkX = Columns.x(key)
                        val chunkZ = Columns.z(key)
                        val chunk = world.getChunkAtAsync(chunkX, chunkZ, false).await()
                        if (chunk == null) skipped++ else harvest.read(chunkX, chunkZ) { x, y, z -> chunk.getBlock(x, y, z).type }
                        read++
                        if (reported.elapsedNow() >= PROGRESS_EVERY) {
                            reported = TimeSource.Monotonic.markNow()
                            messages["import.progress"].send(sender, arg("read", read), arg("chunks", chunks.size))
                        }
                    }
                }
            }
        }
        apply(sender, world, import, harvest)
        val seconds = started.elapsedNow().inWholeSeconds
        messages["import.done"].send(sender, arg("world", world.name), arg("chunks", read - skipped), arg("skipped", skipped), arg("seconds", seconds))
        logger.info("Imported the regions of import file \"$name\" into world \"${world.name}\" from ${read - skipped} chunks in $seconds s")
    }

    /** Writes what [harvest] found, layer by layer, and tells [sender] what each region got and which blocks marked none. */
    private suspend fun apply(sender: CommandSender, world: World, import: MarkerImport, harvest: MarkerHarvest) {
        for ((position, layer) in import.layers.withIndex()) {
            if (index.layerOf(world.name, layer.name) == null) {
                val at = index.worlds[world.name].orEmpty().size
                file.addLayer(world.name, layer.name, at)
                index.addLayer(world.name, layer.name, at, GridFile.read(index.fileOf(world, layer.name)))
            }
            messages["import.layer"].send(sender, arg("layer", layer.name), arg("y", layer.y))
            for ((number, region) in layer.regions.withIndex()) {
                val columns = harvest.columnsOf(position, number + 1)
                // A region no block marks is not written, so that the import leaves no empty region behind
                if (columns == 0) {
                    messages["import.region-none"].send(sender, arg("id", region.id))
                    continue
                }
                if (index.locate(region.id) == null) {
                    file.add(world.name, layer.name, region.id)
                    index.add(world.name, layer.name, region.id)
                }
                region.name?.let {
                    file.setName(region.id, it)
                    index.rename(region.id, text.parse(it))
                }
                for ((key, value) in region.values) {
                    file.setValue(world.name, layer.name, region.id, key, value)
                    index.setValue(world.name, layer.name, region.id, key, value)
                }
                messages["import.region"].send(sender, arg("region", index.locate(region.id)?.region?.name ?: region.id), arg("columns", columns))
            }
            for ((within, block, columns) in harvest.unmarked(position).take(UNMARKED_SHOWN)) {
                if (within == null) messages["import.unmarked"].send(sender, arg("block", block.key.key), arg("columns", columns))
                else messages["import.unmarked-within"].send(sender, arg("block", block.key.key), arg("columns", columns), arg("region", within.id))
            }
            putColumns(world, layer.name) { harvest.gridOf(position, it) }
        }
        keepWithinParents(sender, world.name)
    }

    /** Cuts the regions drawn within another one to it, the outer layers first, once every layer has its imported columns. */
    private fun keepWithinParents(sender: CommandSender, world: String) {
        for (name in index.worlds[world].orEmpty().map { it.name }) {
            val parents = index.layerOf(world, name)?.regions?.values.orEmpty().mapNotNullTo(HashSet()) { it.definition.parent }
            for (outer in index.worlds[world].orEmpty()) {
                val here = parents.filterTo(HashSet()) { it in outer.regions }
                if (here.isEmpty()) continue
                for ((id, columns) in nesting.apply(world, outer.name, here)) {
                    messages["import.outside-parent"].send(sender, arg("id", id), arg("columns", columns))
                }
            }
        }
    }

    /** Puts the grid [change] makes of the grid of [layer] in its place, worked out off the server thread unless a builder changed the grid meanwhile. */
    private suspend fun putColumns(world: World, layer: String, change: (Grid) -> Grid) {
        val base = index.layerOf(world.name, layer)?.grid ?: return
        val changed = withContext(Dispatchers.Default) { change(base) }
        val current = index.layerOf(world.name, layer)?.grid ?: return
        index.replace(world.name, layer, if (current === base) changed else change(current))
        renderer.refresh(world.name, layer)
        val regions = index.layerOf(world.name, layer)?.regions?.values.orEmpty().toList()
        RegionShapesChangedEvent(world, layer, regions).callEvent()
    }

    private companion object {
        const val FOLDER = "imports"

        /** How many chunks load at once. */
        const val PARALLEL = 32

        const val UNMARKED_SHOWN = 8
        val PROGRESS_EVERY = 15.seconds
    }
}
