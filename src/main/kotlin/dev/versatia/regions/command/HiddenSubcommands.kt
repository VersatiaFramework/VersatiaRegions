package dev.versatia.regions.command

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent
import com.mojang.brigadier.tree.CommandNode
import dev.versatia.di.LocalBean
import dev.versatia.messages.Message
import dev.versatia.regions.RegionsPlugin
import dev.versatia.text.Argument
import dev.versatia.util.scheduler.runTask
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener

/**
 * The subcommands of `/regions` the chat suggests nothing of: they stay out of the command tree players' clients get,
 * so that only [VISIBLE] ones are suggested, and those of [WHEN] only in their [Situation], and still run when typed. A
 * client asks before it runs a click's command it does not know, so [send] turns such clicks into callbacks running
 * the command.
 */
@LocalBean
internal class HiddenSubcommands(private val plugin: RegionsPlugin, private val logger: Logger) : Listener {
    /** Paper's own `CommandNode.removeCommand`, which Brigadier's published API lacks; null where the server has none. */
    private val removeCommand: Method? by lazy {
        runCatching { CommandNode::class.java.getMethod("removeCommand", String::class.java) }
            .onFailure { logger.warning("This server cannot leave subcommands out of the chat's suggestions, so all of /${RegionsCommand.NAME} is suggested") }
            .getOrNull()
    }

    /** What a builder does that some subcommands are suggested in. */
    enum class Situation { EDITING, SHOWING }

    /** The situations each player is in; read when their command tree is sent, on another thread. */
    private val situations = ConcurrentHashMap<UUID, Set<Situation>>()

    /** [player] came into [situation] or left it: their client gets the subcommands suggested to them again. */
    fun situation(player: Player, situation: Situation, isIn: Boolean) {
        val before = situations[player.uniqueId].orEmpty()
        val after = if (isIn) before + situation else before - situation
        if (after == before) return
        if (after.isEmpty()) situations.remove(player.uniqueId) else situations[player.uniqueId] = after
        if (player.isOnline) player.updateCommands()
    }

    @EventHandler
    fun onSendCommands(event: AsyncPlayerSendCommandsEvent<*>) {
        val remove = removeCommand ?: return
        val now = situations[event.player.uniqueId].orEmpty()
        for (root in event.commandNode.children.filter { isRoot(it.name) }) {
            val left = root.children.filter { it.name !in VISIBLE && WHEN[it.name]?.let { situation -> situation in now } != true }
            for (child in left) remove.invoke(root, child.name)
        }
    }

    /** Sends [message] to [audience] with every click running a hidden subcommand turned into a callback running it. */
    fun send(audience: Audience, message: Message, vararg arguments: Argument) = audience.sendMessage(clickable(message.get(*arguments)))

    /** [component] with every click running a hidden subcommand turned into a callback running it. */
    fun clickable(component: Component): Component {
        val children = component.children().map(::clickable)
        val command = (component.clickEvent()?.takeIf { it.action() == ClickEvent.Action.RUN_COMMAND }?.payload() as? ClickEvent.Payload.Text)?.value()
        val hidden = command?.removePrefix("/")?.split(' ')?.takeIf { it.size > 1 && isRoot(it[0]) && it[1] !in VISIBLE }
        val clicked = if (hidden == null) component else component.clickEvent(ClickEvent.callback(run(hidden.joinToString(" ")), OPTIONS))
        return clicked.children(children)
    }

    private fun run(command: String) = ClickCallback<Audience> { audience -> (audience as? Player)?.let { player -> plugin.runTask { player.performCommand(command) } } }

    private fun isRoot(name: String) = name == RegionsCommand.NAME || name.endsWith(":${RegionsCommand.NAME}")

    companion object {
        /** The subcommands the chat suggests. */
        val VISIBLE = setOf("list", "here", "show", "create", "edit", "tp", "delete")

        /** The subcommands suggested only in a situation: `clear` while editing a region, `hide` while regions show. */
        val WHEN = mapOf("clear" to Situation.EDITING, "hide" to Situation.SHOWING)

        private val OPTIONS = ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build()
    }
}
