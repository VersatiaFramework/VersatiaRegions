package dev.versatia.regions.music

import dev.versatia.Phase
import dev.versatia.config.Value
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound

/** The `music` keys of config.yml, read at start and at every reload. See docs/regions.md, Music. */
@LocalBean
internal class MusicSettings {
    /** The sound of a track, `{track}` standing for its name. */
    @Value("music.sound")
    var sound = "music.{track}"

    /** The sound category the music plays in, whose slider players turn. */
    @Value("music.source")
    var source = Sound.Source.MUSIC

    /** The silence between the end of a track and the next. */
    @Value("music.pause")
    var pause = 60.seconds

    /** Whether the game's own music is stopped while tracks are configured, so that it never plays over them. */
    @Value("music.silence-game-music")
    var silenceGameMusic = true

    /** The tracks regions may name, each with its length. */
    @Value("music.tracks")
    var tracks = emptyMap<String, Duration>()

    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun check() {
        check(TRACK in sound) { "Value at \"music.sound\" is \"$sound\", which lacks \"$TRACK\"; write where the track's name goes, such as music.{track}" }
        for ((track, length) in tracks) {
            check(Key.parseable(keyOf(track))) { "Value at \"music.tracks.$track\" makes the sound \"${keyOf(track)}\", which is no sound key; use lower-case letters, digits, ., _, - and /" }
            check(length.isPositive()) { "Value at \"music.tracks.$track\" is \"$length\"; give the track's length, such as 70s" }
        }
    }

    /** The sound of [track], loud enough to be heard alike within [RANGE] blocks of where it plays. */
    fun soundOf(track: String) = Sound.sound(Key.key(keyOf(track)), source, RANGE / 16f, 1f)

    private fun keyOf(track: String) = sound.replace(TRACK, track)

    companion object {
        /** How far from where a track plays it is heard, in blocks: a sound's volume times 16. */
        const val RANGE = 1600

        private const val TRACK = "{track}"
    }
}
