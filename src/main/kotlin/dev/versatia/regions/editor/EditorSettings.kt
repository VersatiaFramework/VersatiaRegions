package dev.versatia.regions.editor

import dev.versatia.Phase
import dev.versatia.config.Value
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.regions.editor.render.MarkHeight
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

    /** How tall the marks are. */
    @Value("editor.mark-height")
    var markHeight = MarkHeight.SPAN

    /** Whether the marks glow, seen through the terrain. */
    @Value("editor.mark-glow")
    var markGlow = true

    /** The block marking the outline being drawn. */
    @Value("editor.draft-block")
    var draftBlock = Material.LIME_STAINED_GLASS

    /** The block marking the saved border of the region being edited, which its builders change. */
    @Value("editor.saved-block")
    var savedBlock = Material.GREEN_STAINED_GLASS

    /** The block marking the borders of the other regions of the layer, which builders do not change there. */
    @Value("editor.existing-block")
    var existingBlock = Material.LIGHT_BLUE_STAINED_GLASS

    /** The blocks marking the borders of each layer when `/regions show` shows every layer, the outermost first, used again from the first when the layers are more. */
    @Value("editor.layer-blocks")
    var layerBlocks = listOf(
        Material.LIGHT_BLUE_STAINED_GLASS,
        Material.ORANGE_STAINED_GLASS,
        Material.MAGENTA_STAINED_GLASS,
        Material.YELLOW_STAINED_GLASS,
        Material.RED_STAINED_GLASS,
        Material.PURPLE_STAINED_GLASS,
        Material.WHITE_STAINED_GLASS,
    )

    /** How far from a builder the signs at the middles of regions are shown, in blocks. */
    @Value("editor.sign-radius")
    var signRadius = 128

    /** The block around each sign, glowing in the colour of its dye through the terrain, so that the signs are found from afar. */
    @Value("editor.sign-block")
    var signBlock = Material.RED_STAINED_GLASS

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun check() {
        check(tool.isItem) { "Value at \"editor.tool\" is \"$tool\", which is no item; use one players can hold, such as BLAZE_ROD" }
        val blocks = listOf("editor.draft-block" to draftBlock, "editor.saved-block" to savedBlock, "editor.existing-block" to existingBlock, "editor.sign-block" to signBlock)
        for ((key, block) in blocks)
            check(block.isBlock) { "Value at \"$key\" is \"$block\", which is no block; use a block, such as LIME_STAINED_GLASS" }
        check(layerBlocks.isNotEmpty()) { "Value at \"editor.layer-blocks\" is empty; list at least one block, such as LIGHT_BLUE_STAINED_GLASS" }
        for (block in layerBlocks) check(block.isBlock) { "Value at \"editor.layer-blocks\" holds \"$block\", which is no block; use blocks, such as LIGHT_BLUE_STAINED_GLASS" }
        check(renderRadius in 1..MAX_RADIUS) { "Value at \"editor.render-radius\" is \"$renderRadius\"; use 1 to $MAX_RADIUS" }
        check(signRadius in 1..MAX_SIGN_RADIUS) { "Value at \"editor.sign-radius\" is \"$signRadius\"; use 1 to $MAX_SIGN_RADIUS" }
    }

    companion object {
        const val MAX_RADIUS = 128
        const val MAX_SIGN_RADIUS = 512
    }
}
