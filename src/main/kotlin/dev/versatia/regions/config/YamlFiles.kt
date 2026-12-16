package dev.versatia.regions.config

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration

/** A YAML file that exists but cannot be read, so that nothing may be written over it. */
internal class UnreadableYamlException(val file: File, cause: Throwable) : RuntimeException("\"$file\" cannot be read: ${cause.message}", cause)

/** Reads a YAML file strictly, edits it and writes it back through a temporary file, so that a file with an error is never overwritten. */
internal object YamlFiles {
    /**
     * Applies [edit] to the contents of [file], an empty configuration while the file does not exist yet, and writes the result
     * through a temporary file and an atomic move. Fails with [UnreadableYamlException] before anything is written when the file
     * exists and is not valid YAML.
     */
    fun change(file: File, edit: (YamlConfiguration) -> Unit) {
        val yaml = YamlConfiguration()
        if (file.exists()) {
            try {
                yaml.load(file)
            } catch (e: InvalidConfigurationException) {
                throw UnreadableYamlException(file, e)
            } catch (e: java.io.IOException) {
                throw UnreadableYamlException(file, e)
            }
        }
        edit(yaml)
        val path = file.toPath()
        Files.createDirectories(path.parent)
        val temporary = path.resolveSibling("${path.fileName}.tmp")
        yaml.save(temporary.toFile())
        Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
