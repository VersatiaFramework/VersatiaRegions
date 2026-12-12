package dev.versatia.regions.config

import dev.versatia.config.SectionMapper
import dev.versatia.config.Value
import dev.versatia.di.LocalBean
import dev.versatia.util.config.ConfigurationValueException
import dev.versatia.util.config.getConfigurationSectionOrThrow
import dev.versatia.util.config.pathOf
import org.bukkit.configuration.ConfigurationSection

/** A region of regions.yml: its layer, where it is written and the values plugins read from it. */
internal data class RegionDefinition(val id: String, val layer: String, val path: String, val values: Map<String, Any>)

/** A layer of a world, its regions in the order of the file. */
internal data class LayerDefinition(val name: String, val regions: Map<String, RegionDefinition>)

/** regions.yml of the data folder, read at start and at every reload: per world, its layers, outermost first. See docs/regions.md. */
@LocalBean
internal class RegionSettings {
    @Value("worlds", file = FILE, mapper = WorldDefinitions::class)
    var worlds = emptyMap<String, List<LayerDefinition>>()

    /** Per world name, the layers drawn only within a region of an outer layer, each with that region's id. */
    @Value("parents", file = FILE, mapper = ParentDefinitions::class)
    var parents = emptyMap<String, Map<String, String>>()

    companion object {
        const val FILE = "regions.yml"
    }
}

/** `parents`: per world name, per layer name, the id of the region the layer is drawn within. */
internal object ParentDefinitions : SectionMapper<Map<String, Map<String, String>>>() {
    override fun map(section: ConfigurationSection): Map<String, Map<String, String>> = section.getKeys(false).associateWith { world ->
        val layers = section.getConfigurationSectionOrThrow(world)
        layers.getKeys(false).associateWith { layer ->
            layers.getString(layer) ?: throw ConfigurationValueException("Value at \"${layers.pathOf(layer)}\" is no region id")
        }
    }
}

/** `worlds`: per world name, its layers in order, each a section of regions by id. */
internal object WorldDefinitions : SectionMapper<Map<String, List<LayerDefinition>>>() {
    /** What a layer's or a region's id is made of. */
    val ID = Regex("[a-z0-9_-]+")

    override fun map(section: ConfigurationSection): Map<String, List<LayerDefinition>> {
        val seen = HashMap<String, String>()
        return section.getKeys(false).associateWith { world ->
            val layers = section.getConfigurationSectionOrThrow(world)
            layers.getKeys(false).map { layer ->
                requireId(layers, layer, "layer")
                val regions = layers.getConfigurationSectionOrThrow(layer)
                LayerDefinition(layer, regions.getKeys(false).associateWith { id ->
                    val path = regions.pathOf(id)
                    requireId(regions, id, "region")
                    seen.put(id, path)?.let { throw ConfigurationValueException("Value at \"$path\" is region \"$id\", which \"$it\" already is; a region id is unique on the server") }
                    RegionDefinition(id, layer, path, regions.getConfigurationSectionOrThrow(id).getValues(false))
                })
            }
        }
    }

    private fun requireId(section: ConfigurationSection, key: String, kind: String) {
        if (!ID.matches(key)) throw ConfigurationValueException("Value at \"${section.pathOf(key)}\" is under \"$key\", which is not a $kind id; an id is lower-case letters, digits, _ and -, such as vayron-cemetery")
    }
}
