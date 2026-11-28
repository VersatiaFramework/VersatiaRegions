package dev.versatia.regions.command

import dev.jorel.commandapi.CommandAPI
import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.kotlindsl.anyExecutor
import dev.jorel.commandapi.kotlindsl.commandAPICommand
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
import dev.versatia.regions.editor.RegionEditor
import dev.versatia.regions.editor.RegionPainter
import dev.versatia.text.arg
import org.bukkit.entity.Player

/**
 * `/regions draw <region>` starts drawing a region, `/regions stop` ends it, `/regions clear` clears the outline drawn,
 * `/regions here` lists the regions of the column one stands in, `/regions resolve new|existing` answers which side a
 * filled shape cuts, `/regions delete <region> [confirm]` deletes a region's columns. Registered only while the
 * CommandAPI plugin is on the server.
 */
@ConditionalOnPlugin("CommandAPI")
internal object RegionsCommand {
    const val NAME = "regions"
    const val PERMISSION = "versatia.regions.command.regions"

    @AutoInvoke(Phase.PLUGIN_START_ONLY)
    fun register(plugin: RegionsPlugin, editor: RegionEditor, painter: RegionPainter, index: RegionIndex, messages: Messages) =
        commandAPICommand(NAME, plugin) {
            withPermission(PERMISSION)
            subcommand("draw") {
                stringArgument("region") { replaceSuggestions(ArgumentSuggestions.stringCollection { index.ids }) }
                playerExecutor { player, args -> editor.start(player, args["region"] as String) }
            }
            subcommand("stop") { playerExecutor { player, _ -> editor.stop(player) } }
            subcommand("clear") { playerExecutor { player, _ -> editor.clear(player) } }
            subcommand("here") { playerExecutor { player, _ -> here(player, index, messages) } }
            subcommand("resolve") {
                multiLiteralArgument("side", "new", "existing")
                playerExecutor { player, args -> painter.resolve(player, cutExisting = args["side"] == "existing") }
            }
            subcommand("delete") {
                stringArgument("region") { replaceSuggestions(ArgumentSuggestions.stringCollection { index.ids }) }
                multiLiteralArgument("confirmation", "confirm", optional = true)
                anyExecutor { sender, args -> painter.delete(sender, args["region"] as String, confirmed = args["confirmation"] != null) }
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
