package dev.versatia.regions.config

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.bukkit.configuration.file.YamlConfiguration

class YamlFilesTest {
    private val folder = createTempDirectory("yaml-files").toFile().also { it.deleteOnExit() }

    @Test
    fun `a file with a syntax error is left byte for byte as it was`() {
        val file = File(folder, "regions.yml")
        val broken = "worlds:\n  karhan: [unclosed\n  lands: {a: 1\nparents: x: y\n".toByteArray()
        file.writeBytes(broken)
        assertFailsWith<UnreadableYamlException> { YamlFiles.change(file) { it.set("worlds.karhan.lands.vayron", true) } }
        assertEquals(broken.toList(), file.readBytes().toList())
        assertFalse(File(folder, "regions.yml.tmp").exists())
    }

    @Test
    fun `a valid file is changed and keeps what it held`() {
        val file = File(folder, "valid.yml")
        file.writeText("# comment\nworlds:\n  karhan:\n    lands:\n      vayron: {}\n")
        YamlFiles.change(file) { it.set("worlds.karhan.lands.vayron.respawn", "square") }
        val yaml = YamlConfiguration.loadConfiguration(file)
        assertEquals("square", yaml.getString("worlds.karhan.lands.vayron.respawn"))
        assertEquals(true, yaml.isConfigurationSection("worlds.karhan.lands"))
        assertFalse(File(folder, "valid.yml.tmp").exists())
    }

    @Test
    fun `a missing file is created, with its folder`() {
        val file = File(folder, "messages/regions.yml")
        YamlFiles.change(file) { it.set("region.vayron", "Vayron") }
        assertEquals("Vayron", YamlConfiguration.loadConfiguration(file).getString("region.vayron"))
    }
}
