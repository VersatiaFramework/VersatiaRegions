package dev.versatia.regions.editor

import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.command.HiddenSubcommands
import dev.versatia.regions.editor.render.OutlineRenderer
import dev.versatia.text.arg
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.TextColor
import org.bukkit.entity.Player

/** `/regions show` and `/regions hide`: the borders of the regions of a layer, or of every layer, for a builder who edits none. */
@LocalBean
internal class RegionShow(
    private val index: RegionIndex,
    private val renderer: OutlineRenderer,
    private val editor: RegionEditor,
    private val hidden: HiddenSubcommands,
    private val messages: Messages,
) {
    /** Shows [player] the regions of [layer] of their world, or of every layer of it for null, each layer in its colour. */
    fun show(player: Player, layer: String?) {
        if (editor.builderOf(player) != null) return hidden.send(player, messages["show.editing"])
        val world = player.world.name
        val layers = index.worlds[world].orEmpty()
        if (layers.isEmpty()) return messages["here.no-layers"].send(player, arg("world", world))
        if (layer != null && layers.none { it.name == layer }) return messages["layer.unknown"].send(player, arg("name", layer), arg("world", world))
        renderer.showRegions(player, world, layer)
        if (layer != null) return hidden.send(player, messages["show.layer"], arg("layer", layer))
        // Each layer's name in the colour its borders show in, as a legend
        val legend = layers.mapIndexed { position, it -> Component.text(it.name, TextColor.color(OutlineRenderer.colourOf(renderer.layerBlock(position)).asRGB())) }
        hidden.send(player, messages["show.all"], arg("world", world), arg("layers", Component.join(JoinConfiguration.commas(true), legend)))
    }

    fun hide(player: Player) {
        if (!renderer.showsRegions(player)) return messages["show.not-shown"].send(player)
        renderer.hide(player)
        messages["show.hidden"].send(player)
    }
}
