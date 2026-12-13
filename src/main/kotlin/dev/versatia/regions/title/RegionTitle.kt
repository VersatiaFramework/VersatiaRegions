package dev.versatia.regions.title

import dev.versatia.di.LocalBean
import dev.versatia.messages.Messages
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionStack
import dev.versatia.regions.event.PlayerRegionChangedEvent
import dev.versatia.regions.event.RegionChangeCause
import dev.versatia.text.arg
import kotlin.time.toJavaDuration
import net.kyori.adventure.text.Component
import net.kyori.adventure.title.Title
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener

/**
 * Shows a player the names of the regions they come into, or out into, in the middle of the screen: of those of their
 * column that messages/regions.yml names, the outermost as the title, the second as the subtitle with the further ones
 * after it in brackets. A change among unnamed regions only shows nothing, and so do shapes changed under the
 * player. See docs/regions.md, Titles.
 */
@LocalBean
internal class RegionTitle(private val settings: TitleSettings, private val index: RegionIndex, private val messages: Messages) : Listener {
    @EventHandler
    fun onChanged(event: PlayerRegionChangedEvent) {
        if (!settings.enabled || event.cause == RegionChangeCause.REGIONS) return
        val to = named(event.to)
        if (to.isEmpty() || to.map { it.first } == named(event.from).map { it.first }) return
        val names = to.map { it.second }
        val title = messages["title.line"].get(arg("region", names[0]))
        val subtitle = subtitle(names.drop(1))
        val times = Title.Times.times(settings.fadeIn.toJavaDuration(), settings.stay.toJavaDuration(), settings.fadeOut.toJavaDuration())
        event.player.showTitle(Title.title(title, subtitle, times))
    }

    /** The regions of [stack] that have a name, the outermost first: their ids and names. */
    private fun named(stack: RegionStack) = stack.regions.filter { index.isNamed(it.id) }.map { it.id to it.name }

    /** The second region, those further in after it in brackets; nothing without a second one. */
    private fun subtitle(names: List<Component>): Component {
        if (names.isEmpty()) return Component.empty()
        if (names.size == 1) return messages["title.line"].get(arg("region", names[0]))
        val further = names.drop(1).reduce { outer, inner -> messages["title.pair"].get(arg("outer", outer), arg("inner", inner)) }
        return messages["title.bracket"].get(arg("line", names[0]), arg("region", further))
    }
}
