package dev.versatia.regions.editor

import dev.versatia.di.LocalBean
import dev.versatia.regions.geometry.Grid
import dev.versatia.task.PluginScope
import java.util.WeakHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The middle column of each region (see [dev.versatia.regions.geometry.Area.middle]), where `/regions tp` takes a
 * builder and the region's sign stands, worked out off the server thread once per grid. Server thread only.
 */
@LocalBean
internal class RegionMiddles(private val scope: PluginScope) {
    /** By grid, which a change replaces, so that the middles of a replaced grid go with it. */
    private val known = WeakHashMap<Grid, HashMap<String, Long?>>()
    private val working = HashSet<Pair<Grid, String>>()

    /** The middle of [region] in [grid], null when it has no column or is not worked out yet; then [ready] runs once it is. */
    fun of(grid: Grid, region: String, ready: () -> Unit): Long? {
        known[grid]?.let { if (region in it) return it[region] }
        if (working.add(grid to region)) scope.launch {
            known(grid, region, withContext(Dispatchers.Default) { grid.areaOf(region)?.middle() })
            working.remove(grid to region)
            ready()
        }
        return null
    }

    /** The middle of [region] in [grid], null when it has no column. */
    suspend fun of(grid: Grid, region: String): Long? {
        known[grid]?.let { if (region in it) return it[region] }
        return withContext(Dispatchers.Default) { grid.areaOf(region)?.middle() }.also { known(grid, region, it) }
    }

    private fun known(grid: Grid, region: String, middle: Long?) {
        known.getOrPut(grid) { HashMap() }[region] = middle
    }
}
