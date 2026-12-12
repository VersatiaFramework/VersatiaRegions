package dev.versatia.regions.command

import dev.jorel.commandapi.CommandAPI
import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.kotlindsl.anyExecutor
import dev.jorel.commandapi.kotlindsl.commandAPICommand
import dev.jorel.commandapi.kotlindsl.greedyStringArgument
import dev.jorel.commandapi.kotlindsl.integerArgument
import dev.jorel.commandapi.kotlindsl.multiLiteralArgument
import dev.jorel.commandapi.kotlindsl.playerExecutor
import dev.jorel.commandapi.kotlindsl.stringArgument
import dev.jorel.commandapi.kotlindsl.subcommand
import dev.versatia.ConditionalOnPlugin
import dev.versatia.Phase
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionsPlugin
import dev.versatia.regions.editor.RegionCatalog
import dev.versatia.regions.editor.RegionEditor
import dev.versatia.regions.editor.RegionPainter
import dev.versatia.regions.editor.RegionShow
import dev.versatia.regions.markers.MarkerImporter
import dev.versatia.text.arg
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * `/regions` for builders: `list`, the layers and regions of every world, `here`, the region of each layer at the column one
 * stands in, `show [layer]`, their borders (`hide`), `create <layer> <region>`, `edit <region>` (the region's menu), `tp
 * <region>`, to its middle, `delete <region> [confirm]` and `clear`, which the chat suggests, and those the menu and other
 * messages click or put into the chat box, which it does not (see [HiddenSubcommands]): layers (`layer create <layer>
 * [position]`, asking where while none is given, `parent <region> <parent|none>`, `layer insert <world> <position> <layer>`, `layer delete <layer>`), a
 * region's name and values (`name <region> [name]`, `set <region> <key> <value>`, `unset <region> <key>`), its area (`area
 * <region>`, `stop`, `resolve new|existing|confirm`) and `import <file>`, which paints regions where the blocks of an import file
 * lie under a map (see [MarkerImporter]). Registered only while the CommandAPI plugin is on the server.
 */
@ConditionalOnPlugin("CommandAPI")
internal object RegionsCommand {
    const val NAME = "regions"
    const val PERMISSION = "versatia.regions.command.regions"

    @AutoInvoke(Phase.PLUGIN_START_ONLY)
    fun register(plugin: RegionsPlugin, editor: RegionEditor, show: RegionShow, painter: RegionPainter, catalog: RegionCatalog, importer: MarkerImporter, index: RegionIndex, messages: Messages) =
        commandAPICommand(NAME, plugin) {
            withPermission(PERMISSION)
            val regions = ArgumentSuggestions.stringCollection<CommandSender> { index.ids }
            val layers = ArgumentSuggestions.stringCollection<CommandSender> { info -> (info.sender as? Player)?.let { index.worlds[it.world.name] }.orEmpty().map { it.name } }
            subcommand("layer") {
                subcommand("create") {
                    stringArgument("layer")
                    integerArgument("position", min = 0, optional = true)
                    stringArgument("region", optional = true)
                    playerExecutor { player, args -> catalog.createLayer(player, args["layer"] as String, args["position"] as Int?, args["region"] as String?) }
                }
                subcommand("insert") {
                    stringArgument("world") { replaceSuggestions(ArgumentSuggestions.stringCollection { Bukkit.getWorlds().map { it.name } }) }
                    integerArgument("position", min = 0)
                    stringArgument("layer")
                    anyExecutor { sender, args -> catalog.insertLayer(sender, args["world"] as String, args["position"] as Int, args["layer"] as String) }
                }
                subcommand("delete") {
                    stringArgument("layer") { replaceSuggestions(layers) }
                    playerExecutor { player, args -> catalog.deleteLayer(player, args["layer"] as String) }
                }
            }
            subcommand("list") { anyExecutor { sender, _ -> catalog.list(sender) } }
            subcommand("show") {
                stringArgument("layer", optional = true) { replaceSuggestions(layers) }
                playerExecutor { player, args -> show.show(player, args["layer"] as String?) }
            }
            subcommand("hide") { playerExecutor { player, _ -> show.hide(player) } }
            subcommand("create") {
                stringArgument("layer") { replaceSuggestions(layers) }
                stringArgument("region")
                playerExecutor { player, args -> catalog.create(player, args["layer"] as String, args["region"] as String) }
            }
            subcommand("delete") {
                stringArgument("region") { replaceSuggestions(regions) }
                multiLiteralArgument("confirmation", "confirm", optional = true)
                anyExecutor { sender, args -> painter.delete(sender, args["region"] as String, confirmed = args["confirmation"] != null) }
            }
            subcommand("parent") {
                stringArgument("region") { replaceSuggestions(regions) }
                stringArgument("parent") {
                    replaceSuggestions(ArgumentSuggestions.stringCollection { info -> catalog.parentsOf(info.previousArgs["region"] as String) + "none" })
                }
                multiLiteralArgument("confirmation", "confirm", optional = true)
                anyExecutor { sender, args -> catalog.setParent(sender, args["region"] as String, args["parent"] as String, confirmed = args["confirmation"] != null) }
            }
            subcommand("name") {
                stringArgument("region") { replaceSuggestions(regions) }
                greedyStringArgument("name", optional = true)
                anyExecutor { sender, args -> catalog.rename(sender, args["region"] as String, args["name"] as String?) }
            }
            subcommand("set") {
                stringArgument("region") { replaceSuggestions(regions) }
                stringArgument("key") { replaceSuggestions(ArgumentSuggestions.stringCollection { catalog.keys }) }
                greedyStringArgument("value")
                anyExecutor { sender, args -> catalog.setValue(sender, args["region"] as String, args["key"] as String, args["value"] as String) }
            }
            subcommand("unset") {
                stringArgument("region") { replaceSuggestions(regions) }
                stringArgument("key") { replaceSuggestions(ArgumentSuggestions.stringCollection { catalog.keys }) }
                anyExecutor { sender, args -> catalog.setValue(sender, args["region"] as String, args["key"] as String, null) }
            }
            subcommand("edit") {
                stringArgument("region") { replaceSuggestions(regions) }
                playerExecutor { player, args -> catalog.menu(player, args["region"] as String) }
            }
            subcommand("tp") {
                stringArgument("region") { replaceSuggestions(regions) }
                playerExecutor { player, args -> catalog.teleport(player, args["region"] as String) }
            }
            subcommand("area") {
                stringArgument("region") { replaceSuggestions(regions) }
                playerExecutor { player, args -> editor.start(player, args["region"] as String) }
            }
            subcommand("stop") { playerExecutor { player, _ -> editor.stop(player) } }
            subcommand("clear") { playerExecutor { player, _ -> editor.clear(player) } }
            subcommand("here") { playerExecutor { player, _ -> here(player, index, messages) } }
            subcommand("import") {
                stringArgument("file") { replaceSuggestions(ArgumentSuggestions.stringCollection { importer.files }) }
                anyExecutor { sender, args -> importer.start(sender, args["file"] as String) }
            }
            subcommand("resolve") {
                multiLiteralArgument("side", "new", "existing", "confirm")
                playerExecutor { player, args ->
                    if (args["side"] == "confirm") painter.confirm(player) else painter.resolve(player, cutExisting = args["side"] == "existing")
                }
            }
        }

    private fun here(player: Player, index: RegionIndex, messages: Messages) {
        val world = player.world.name
        val layers = index.worlds[world] ?: return messages["here.no-layers"].send(player, arg("world", world))
        messages["here.heading"].send(player, arg("x", player.location.blockX), arg("z", player.location.blockZ))
        for (layer in layers) {
            val region = layer[player.location.blockX, player.location.blockZ]
            if (region == null) messages["here.none"].send(player, arg("layer", layer.name))
            else messages["here.line"].send(player, arg("layer", layer.name), arg("region", region.name), arg("id", region.id))
        }
    }

    @AutoInvoke(Phase.PLUGIN_STOP)
    fun unregister() = CommandAPI.unregister(NAME, true)
}
