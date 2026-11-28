package dev.versatia.regions.markers

import dev.versatia.regions.config.WorldDefinitions
import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection

/**
 * An import file of `imports/`: the blocks under the map of [world] that mark the regions of each of [layers], outermost
 * first, read only within [bounds] (everywhere for null). See docs/regions.md.
 */
internal class MarkerImport(val world: String, val bounds: Bounds?, val layers: List<MarkerLayer>) {
    companion object {
        /** The import file [yaml]; throws [IllegalArgumentException] naming the value that is wrong. */
        fun read(yaml: ConfigurationSection): MarkerImport {
            val world = requireNotNull(yaml.getString("world")) { "Value at \"world\" is missing; it names the world whose map the blocks lie under" }
            val bounds = yaml.getConfigurationSection("bounds")?.let(::boundsOf)
            val layers = requireNotNull(yaml.getConfigurationSection("layers")) { "Value at \"layers\" is missing; it holds the layers, outermost first, each with its y and regions" }
            val read = ArrayList<MarkerLayer>()
            val ids = HashSet<String>()
            for (name in layers.getKeys(false)) {
                require(WorldDefinitions.ID.matches(name)) { "Value at \"layers.$name\" is under \"$name\", which is not a layer id; an id is lower-case letters, digits, _ and -, such as places" }
                val layer = requireNotNull(layers.getConfigurationSection(name)) { "Value at \"layers.$name\" holds no y and regions" }
                require(layer.isInt("y")) { "Value at \"layers.$name.y\" is missing or not a whole number; it is the height of the blocks marking the layer's regions" }
                read += MarkerLayer(name, layer.getInt("y"), regionsOf(layer, "layers.$name", read.lastOrNull(), ids))
            }
            require(read.isNotEmpty()) { "Value at \"layers\" holds no layer" }
            return MarkerImport(world, bounds, read)
        }

        private fun boundsOf(section: ConfigurationSection): Bounds {
            fun coordinate(key: String): Int {
                require(section.isInt(key)) { "Value at \"bounds.$key\" is missing or not a whole number" }
                return section.getInt(key)
            }
            val bounds = Bounds(coordinate("min-x"), coordinate("min-z"), coordinate("max-x"), coordinate("max-z"))
            require(bounds.minX <= bounds.maxX && bounds.minZ <= bounds.maxZ) { "Value at \"bounds\" has a minimum past its maximum" }
            return bounds
        }

        private fun regionsOf(layer: ConfigurationSection, path: String, outer: MarkerLayer?, ids: MutableSet<String>): List<MarkerRegion> {
            val regions = requireNotNull(layer.getConfigurationSection("regions")) { "Value at \"$path.regions\" is missing; it holds the layer's regions by id" }
            // Which region each block marks, by the region of the layer before it lies within, null for anywhere
            val marked = HashMap<Pair<Material, String?>, String>()
            val read = regions.getKeys(false).map { id ->
                val at = "$path.regions.$id"
                require(WorldDefinitions.ID.matches(id)) { "Value at \"$at\" is under \"$id\", which is not a region id; an id is lower-case letters, digits, _ and -, such as vayron-cemetery" }
                require(ids.add(id)) { "Value at \"$at\" is region \"$id\" again; a region id is unique" }
                val region = requireNotNull(regions.getConfigurationSection(id)) { "Value at \"$at\" holds no blocks" }
                val within = region.getString("within")
                if (within != null) {
                    val known = outer?.regions.orEmpty().joinToString { "\"${it.id}\"" }.ifEmpty { "none" }
                    require(outer?.regions.orEmpty().any { it.id == within }) { "Value at \"$at.within\" is \"$within\", which is no region of the layer before; it has $known" }
                }
                val blocks = region.getStringList("blocks").map { requireNotNull(Material.matchMaterial(it)) { "Value at \"$at.blocks\" holds \"$it\", which names no block" } }.toSet()
                require(blocks.isNotEmpty()) { "Value at \"$at.blocks\" is missing or empty; it lists the blocks marking the region" }
                require(Material.BEDROCK !in blocks) { "Value at \"$at.blocks\" holds \"BEDROCK\", which lies under every map and marks no region" }
                for (block in blocks) {
                    marked.put(block to within, id)?.let { throw IllegalArgumentException("Value at \"$at.blocks\" holds \"$block\", which marks \"$it\" there already") }
                }
                MarkerRegion(id, blocks, within, region.getString("name"), region.getConfigurationSection("values")?.getValues(false).orEmpty())
            }
            for ((block, within) in marked.keys) {
                if (within != null) marked[block to null]?.let { throw IllegalArgumentException("Value at \"$path.regions.$it.blocks\" holds \"$block\", which marks a region within \"$within\" too; a block marking a region anywhere marks no other") }
            }
            return read
        }
    }
}

/** The columns from ([minX], [minZ]) to ([maxX], [maxZ]), both included. */
internal data class Bounds(val minX: Int, val minZ: Int, val maxX: Int, val maxZ: Int) {
    fun holds(x: Int, z: Int) = x in minX..maxX && z in minZ..maxZ

    fun touchesChunk(chunkX: Int, chunkZ: Int) = (chunkX shl 4) <= maxX && (chunkX shl 4) + 15 >= minX && (chunkZ shl 4) <= maxZ && (chunkZ shl 4) + 15 >= minZ
}

/** A layer of an import: the blocks at height [y] mark its [regions]. */
internal class MarkerLayer(val name: String, val y: Int, val regions: List<MarkerRegion>)

/**
 * A region of an import: a column lies in it where one of [blocks] is at its layer's height and, with [within], the
 * column lies in that region of the layer before. [name] and [values] are given to it as /regions name and set would.
 */
internal class MarkerRegion(val id: String, val blocks: Set<Material>, val within: String?, val name: String?, val values: Map<String, Any>)
