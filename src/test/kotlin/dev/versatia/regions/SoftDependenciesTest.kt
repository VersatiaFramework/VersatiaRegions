package dev.versatia.regions

import dev.versatia.ConditionalOnPlugin
import dev.versatia.VersatiaInternalApi
import dev.versatia.engine.descriptor.MemberTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** VersatiaRegions with and without CommandAPI, as the generated descriptor tells VersatiaCore: only the command needs it. */
@OptIn(VersatiaInternalApi::class)
class SoftDependenciesTest {
    private fun conditionsOf(simpleName: String): Set<String> {
        val elements = VersatiaDescriptor.elements.filter { it.target.className.substringAfterLast('.') == simpleName }
        assertTrue(elements.isNotEmpty(), "$simpleName is not in the descriptor")
        return elements.flatMap { element ->
            val annotations = element.target.annotations + (element.target as? MemberTarget)?.classAnnotations.orEmpty()
            annotations.filter { it.annotationClass == ConditionalOnPlugin::class.java.name }.flatMap { it.arguments["value"] as List<*> }.map { it.toString() }
        }.toSet()
    }

    @Test
    fun `the command needs CommandAPI, the rest nothing`() {
        assertEquals(setOf("CommandAPI"), conditionsOf("RegionsCommand"))
        for (name in listOf("RegionsImpl", "RegionIndex", "RegionSettings", "RegionEditor", "EditorTool", "EditorSettings", "Drafts", "OutlineRenderer", "RegionPainter", "RegionTracker", "RegionCatalog", "RegionsFile")) assertEquals(emptySet(), conditionsOf(name), name)
    }
}
