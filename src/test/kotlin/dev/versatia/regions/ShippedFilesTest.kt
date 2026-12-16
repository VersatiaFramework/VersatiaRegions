package dev.versatia.regions

import dev.versatia.regions.config.WorldDefinitions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.bukkit.configuration.file.YamlConfiguration

/** A key the code reads missing from the shipped messages fails that message on the server, so it fails the build. */
class ShippedFilesTest {
    private fun yaml(resource: String) =
        YamlConfiguration.loadConfiguration(requireNotNull(javaClass.getResourceAsStream(resource)) { "$resource is not on the classpath" }.reader())

    @Test
    fun `the messages hold every key the code names`() {
        val messages = yaml("/resources/messages/regions.yml")
        val key = Regex("messages\\[\"((?:editor|file|here|move|layer|parent|title|catalog|menu|list|show|import)(?:\\.[a-z-]+)+|separator)\"]")
        val named = File("src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { file -> key.findAll(file.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(named.size >= 14, "found only $named in the sources")
        for (name in named) assertTrue(messages.isString(name), "messages/regions.yml lacks $name")
    }

    @Test
    fun `the sign has four lines`() = assertEquals(4, yaml("/resources/messages/regions.yml").getStringList("sign").size)

    @Test
    fun `the shipped regions yml defines no world`() = assertEquals(emptyMap(), WorldDefinitions.map(yaml("/resources/regions.yml").getConfigurationSection("worlds")!!))

    @Test
    fun `the shipped messages name no region`() = assertTrue(yaml("/resources/messages/regions.yml").getConfigurationSection("region")!!.getKeys(false).isEmpty())
}
