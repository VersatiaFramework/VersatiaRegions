package dev.versatia.regions

import dev.versatia.VersatiaEngine
import dev.versatia.di.ExposeSingleton
import dev.versatia.regions.geometry.Area
import dev.versatia.regions.geometry.Columns
import dev.versatia.worldOrNull
import kotlin.random.Random
import org.bukkit.Location
import org.bukkit.World

/** The [Regions] of the server. */
@ExposeSingleton
internal class RegionsImpl(private val index: RegionIndex) : Regions {
    override fun at(location: Location) = at(location.world, location.blockX, location.blockZ)

    override fun at(world: World, x: Int, z: Int): RegionStack = RegionStackImpl(index.worlds[world.name].orEmpty().mapNotNull { it[x, z] })

    override fun regionOrNull(id: String): Region? = index.locate(id)?.region

    override fun areaOrNull(id: String): RegionArea? {
        val place = index.locate(id) ?: return null
        val world = VersatiaEngine.worldOrNull(place.world) ?: return null
        return RegionAreaImpl(place.region, world, place.layer.areaOf(id) ?: return null)
    }
}

/** A [RegionArea] over an [Area] nobody changes any more. */
internal class RegionAreaImpl(override val region: Region, override val world: World, private val area: Area) : RegionArea {
    override val columns = area.size

    override fun contains(x: Int, z: Int) = area.contains(x, z)

    override fun randomColumn(random: Random): RegionColumn {
        val column = area.nth(random.nextInt(columns))
        return RegionColumn(world, Columns.x(column), Columns.z(column))
    }
}
