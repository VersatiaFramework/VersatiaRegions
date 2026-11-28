package dev.versatia.regions.editor

import dev.versatia.di.LocalBean
import dev.versatia.regions.RegionIndex

/** The outlines being drawn, one per region, kept in memory until cleared or the server stops. Server thread only. */
@LocalBean
internal class Drafts(private val index: RegionIndex) {
    private val drafts = HashMap<String, Draft>()

    operator fun get(region: String) = drafts.getOrPut(region) { Draft() }

    /** The outlines of the regions of [layer] of [world] that have any. */
    fun of(world: String, layer: String) = drafts.filter { (id, draft) ->
        draft.size > 0 && index.locate(id)?.let { it.world == world && it.layer.name == layer } == true
    }.values
}
