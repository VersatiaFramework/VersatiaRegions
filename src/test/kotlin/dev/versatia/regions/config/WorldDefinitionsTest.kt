package dev.versatia.regions.config

import dev.versatia.util.config.ConfigurationValueException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.bukkit.configuration.file.YamlConfiguration

class WorldDefinitionsTest {
    private fun map(yaml: String) = WorldDefinitions.map(YamlConfiguration().apply { loadFromString(yaml) }.getConfigurationSection("worlds")!!)

    @Test
    fun `layers keep the order of the file and regions their values`() {
        val worlds = map(
            """
            worlds:
              karhan:
                places:
                  vayron-cemetery: {deathmatch: true}
                lands:
                  vayron: {respawn: square}
                  mildhen: {}
            """.trimIndent(),
        )
        val layers = worlds.getValue("karhan")
        assertEquals(listOf("places", "lands"), layers.map { it.name })
        assertEquals(listOf("vayron", "mildhen"), layers[1].regions.keys.toList())
        val vayron = layers[1].regions.getValue("vayron")
        assertEquals(mapOf("respawn" to "square"), vayron.values)
        assertEquals("worlds.karhan.lands.vayron", vayron.path)
        assertEquals("lands", vayron.layer)
    }

    @Test
    fun `a region id used twice fails naming both places`() {
        val error = assertFailsWith<ConfigurationValueException> {
            map(
                """
                worlds:
                  karhan: {lands: {vayron: {}}}
                  other: {places: {vayron: {}}}
                """.trimIndent(),
            )
        }
        assertTrue("worlds.other.places.vayron" in error.message!! && "worlds.karhan.lands.vayron" in error.message!!, error.message)
    }

    @Test
    fun `an id with a dot or capitals fails`() {
        assertFailsWith<ConfigurationValueException> { map("worlds: {karhan: {lands: {Vayron: {}}}}") }
        assertFailsWith<ConfigurationValueException> { map("worlds: {karhan: {Lands: {vayron: {}}}}") }
    }
}
