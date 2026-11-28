package dev.versatia.regions

import dev.versatia.regions.config.RegionDefinition
import kotlin.reflect.KClass
import net.kyori.adventure.text.Component

internal class RegionImpl(private val definition: RegionDefinition, private val names: (String) -> Component) : Region {
    override val id get() = definition.id

    override val layer get() = definition.layer

    override val name get() = names(id)

    operator fun contains(key: String) = key in definition.values

    fun <T : Any> value(key: String, type: KClass<T>): T {
        val value = definition.values.getValue(key)
        val read = when {
            type.isInstance(value) -> value
            value is Number && type == Double::class -> value.toDouble()
            value is Int && type == Long::class -> value.toLong()
            else -> throw IllegalStateException("Value at \"${definition.path}.$key\" is a ${value.javaClass.simpleName}, not a ${type.simpleName}")
        }
        return type.javaObjectType.cast(read)
    }
}

internal class RegionStackImpl(override val regions: List<RegionImpl>) : RegionStack {
    override fun inLayer(layer: String) = regions.firstOrNull { it.layer == layer }

    override fun <T : Any> value(key: String, type: KClass<T>) = regions.lastOrNull { key in it }?.value(key, type)
}
