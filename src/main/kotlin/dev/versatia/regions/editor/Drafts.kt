package dev.versatia.regions.editor

import dev.versatia.di.LocalBean
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.geometry.Grid

/** The outlines being drawn, one per region, kept in memory until cleared or the server stops. Server thread only. */
@LocalBean
internal class Drafts(private val index: RegionIndex) {
    private val drafts = HashMap<String, Draft>()

    operator fun get(region: String) = drafts.getOrPut(region) { Draft() }

    /** The outline of [region] to edit, made of its saved border in [grid] the first time. */
    fun open(region: String, grid: Grid) = this[region].also { if (!it.isSeeded) it.reset(grid.borderOf(region)) }

    /** The outline of [region], null when nobody drew one. */
    fun find(region: String) = drafts[region]

    /** Forgets the outline of [region], which is gone. */
    fun drop(region: String) {
        drafts.remove(region)
    }

    /** The outlines of the regions of [layer] of [world] someone edits now, by region id. */
    fun of(world: String, layer: String) = drafts.filter { (id, draft) ->
        draft.editors.isNotEmpty() && index.locate(id)?.let { it.world == world && it.layer.name == layer } == true
    }
}
