package dev.versatia.regions.editor

import dev.versatia.Phase
import dev.versatia.config.Value
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import org.bukkit.Material

/** The `editor` keys of config.yml, read at start and at every reload. */
@LocalBean
internal class EditorSettings {
    /** The item builders draw with; it works only in a builder's main hand while they draw a region. */
    @Value("editor.tool")
    var tool = Material.BLAZE_ROD

    /** How far a click into the air reaches, in blocks. */
    @Value("editor.reach")
    var reach = 128

    /** How far from a builder outlines are shown, in blocks. */
    @Value("editor.render-radius")
    var renderRadius = 48

    /** The block marking the outline being drawn. */
    @Value("editor.draft-block")
    var draftBlock = Material.LIME_STAINED_GLASS

    /** The block marking the borders of the regions already there. */
    @Value("editor.existing-block")
    var existingBlock = Material.LIGHT_BLUE_STAINED_GLASS

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun check() {
        check(tool.isItem) { "Value at \"editor.tool\" is \"$tool\", which is no item; use one players can hold, such as BLAZE_ROD" }
        for ((key, block) in listOf("editor.draft-block" to draftBlock, "editor.existing-block" to existingBlock))
            check(block.isBlock) { "Value at \"$key\" is \"$block\", which is no block; use a block, such as LIME_STAINED_GLASS" }
        check(renderRadius in 1..MAX_RADIUS) { "Value at \"editor.render-radius\" is \"$renderRadius\"; use 1 to $MAX_RADIUS" }
    }

    companion object {
        const val MAX_RADIUS = 128
    }
}
