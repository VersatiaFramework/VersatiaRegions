package dev.versatia.regions.editor

import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionTracker
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.regions.event.RegionShapesChangedEvent
import dev.versatia.regions.geometry.Nesting
import dev.versatia.worldOrNull

/** Cuts the regions drawn within a region after that region's columns changed. Server thread only. */
@LocalBean
internal class RegionNesting(
    private val index: RegionIndex,
    private val drafts: Drafts,
    private val renderer: OutlineRenderer,
    private val tracker: RegionTracker,
) {
    /**
     * Cuts every region of [world] drawn within one of [regions] of layer [layer], whose new grid [index] already has,
     * and those within them in turn; returns the number of columns each region lost. The cut columns are gone for good.
     */
    fun apply(world: String, layer: String, regions: Set<String>): Map<String, Int> {
        val cut = Nesting.cascade(index.nestedLayers(world), layer, regions)
        if (cut.isEmpty()) return emptyMap()
        val bukkit = VersatiaEngine.worldOrNull(world)
        for ((name, clipped) in cut) {
            index.replace(world, name, clipped.grid)
            // An outline drawn before the cut would paint the lost columns again
            for (id in clipped.lost.keys) drafts.find(id)?.reset(clipped.grid.borderOf(id))
            renderer.refresh(world, name)
            if (bukkit != null) RegionShapesChangedEvent(bukkit, name, clipped.lost.keys.mapNotNull { index.locate(it)?.region }).callEvent()
        }
        tracker.recheck(world)
        return cut.values.flatMap { it.lost.entries }.associate { it.key to it.value }
    }
}
