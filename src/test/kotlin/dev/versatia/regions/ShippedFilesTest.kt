package dev.versatia.regions

import dev.versatia.regions.config.WorldDefinitions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bukkit.configuration.file.YamlConfiguration

class ShippedFilesTest {
    private fun yaml(resource: String) =
        YamlConfiguration.loadConfiguration(requireNotNull(javaClass.getResourceAsStream(resource)) { "$resource is not on the classpath" }.reader())

    @Test
    fun `the shipped regions yml defines no world`() = assertEquals(emptyMap(), WorldDefinitions.map(yaml("/resources/regions.yml").getConfigurationSection("worlds")!!))

    @Test
    fun `the shipped messages name no region`() = assertTrue(yaml("/resources/messages/regions.yml").getConfigurationSection("region")!!.getKeys(false).isEmpty())
}
