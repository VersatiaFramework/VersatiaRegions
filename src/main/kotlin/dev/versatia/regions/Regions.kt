package dev.versatia.regions

import kotlin.random.Random
import kotlin.reflect.KClass
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.World

/**
 * The regions of the server's worlds, in layers: in each layer a column (x, z) lies in at most one region, and a column
 * inherits from the regions it lies in, the innermost layer winning. VersatiaRegions exposes it to the plugins
 * started after it; any thread. See docs/regions.md.
 */
interface Regions {
    /** The regions the column of [location] lies in. */
    fun at(location: Location): RegionStack

    /** The regions the column ([x], [z]) of [world] lies in. */
    fun at(world: World, x: Int, z: Int): RegionStack

    /** The region [id] names, in any world and layer; null when there is none. */
    fun regionOrNull(id: String): Region?

    /** The columns region [id] covers now, in its world; null when there is no such region or it has no column. */
    fun areaOrNull(id: String): RegionArea?
}

/** The columns one region covers, as they were when it was asked for: later changes of the shape do not reach it. Any thread. */
interface RegionArea {
    val region: Region

    val world: World

    /** The number of its columns, at least 1. */
    val columns: Int

    /** Whether the column ([x], [z]) of [world] belongs to it. */
    fun contains(x: Int, z: Int): Boolean

    /** One of its columns, each as likely as any other. */
    fun randomColumn(random: Random = Random.Default): RegionColumn
}

/** The column ([x], [z]) of [world]. */
data class RegionColumn(val world: World, val x: Int, val z: Int)

/** The regions one column lies in, one per layer. */
interface RegionStack {
    /** The column's region of each layer that has one there, the outermost layer first. */
    val regions: List<Region>

    /** The column's region of [layer], null when it lies in none of that layer. */
    fun inLayer(layer: String): Region?

    /**
     * The value [key] of the innermost region that sets it in regions.yml, null when none does; a whole number is
     * also read as a [Long] or a [Double]. Fails naming the value when it is not a [type].
     */
    fun <T : Any> value(key: String, type: KClass<T>): T?
}

/** The value [key] of the innermost region that sets it: `stack.value<String>("respawn")`. See [RegionStack.value]. */
inline fun <reified T : Any> RegionStack.value(key: String) = value(key, T::class)

/** A region of regions.yml. */
interface Region {
    /** Its id, unique on the server, such as `vayron-cemetery`. */
    val id: String

    /** The layer it belongs to. */
    val layer: String

    /** Its name as players read it, from messages/regions.yml. */
    val name: Component

    /**
     * Its own value [key] of regions.yml, null when it sets none, whatever the regions of other layers set; a whole
     * number is also read as a [Long] or a [Double]. Fails naming the value when it is not a [type].
     */
    fun <T : Any> value(key: String, type: KClass<T>): T?
}

/** The region's own value [key]: `region.value<Long>("monster-packs")`. See [Region.value]. */
inline fun <reified T : Any> Region.value(key: String) = value(key, T::class)
