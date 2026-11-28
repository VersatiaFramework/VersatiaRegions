package dev.versatia.regions.music

import kotlin.test.Test
import kotlin.test.assertEquals

class MusicChoiceTest {
    private val land = mapOf("music-day" to listOf("fields"), "music-night" to listOf("crickets"))

    @Test
    fun `the time of day picks the list`() {
        assertEquals(listOf("fields"), MusicChoice.tracks(listOf(land), night = false))
        assertEquals(listOf("crickets"), MusicChoice.tracks(listOf(land), night = true))
    }

    @Test
    fun `music plays at any time in a region setting neither of the other two`() {
        val cave = mapOf<String, Any>("music" to "drips, echo")
        assertEquals(listOf("drips", "echo"), MusicChoice.tracks(listOf(land, cave), night = true))
        assertEquals(listOf("drips", "echo"), MusicChoice.tracks(listOf(land, cave), night = false))
    }

    @Test
    fun `music is ignored next to music-day or music-night`() {
        val town = mapOf("music-day" to listOf("market"), "music" to listOf("bells"))
        assertEquals(listOf("market"), MusicChoice.tracks(listOf(town), night = false))
        assertEquals(emptyList(), MusicChoice.tracks(listOf(town), night = true))
    }

    @Test
    fun `an inner region without music for the time leaves it to the outer one`() {
        val square = mapOf<String, Any>("music-day" to listOf("market"))
        assertEquals(listOf("market"), MusicChoice.tracks(listOf(land, square), night = false))
        assertEquals(listOf("crickets"), MusicChoice.tracks(listOf(land, square), night = true))
    }

    @Test
    fun `an empty list is silence`() {
        val crypt = mapOf<String, Any>("music" to emptyList<String>())
        assertEquals(emptyList(), MusicChoice.tracks(listOf(land, crypt), night = false))
    }

    @Test
    fun `no music anywhere is silence`() = assertEquals(emptyList(), MusicChoice.tracks(listOf(mapOf("respawn" to "gate")), night = false))
}
