package dev.versatia.regions

import dev.versatia.di.ExposeSingleton
import org.bukkit.Location
import org.bukkit.World

/** The [Regions] of the server. */
@ExposeSingleton
internal class RegionsImpl(private val index: RegionIndex) : Regions {
    override fun at(location: Location) = at(location.world, location.blockX, location.blockZ)

    override fun at(world: World, x: Int, z: Int): RegionStack = RegionStackImpl(index.worlds[world.name].orEmpty().mapNotNull { it[x, z] })

    override fun regionOrNull(id: String): Region? = index.locate(id)?.region
}
