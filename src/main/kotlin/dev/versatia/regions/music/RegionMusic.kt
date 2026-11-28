package dev.versatia.regions.music

import dev.versatia.Phase
import dev.versatia.VersatiaEngine
import dev.versatia.di.LocalBean
import dev.versatia.lifecycle.AutoInvoke
import dev.versatia.onlinePlayers
import dev.versatia.regions.RegionIndex
import dev.versatia.regions.RegionStackImpl
import dev.versatia.regions.event.RegionMusicStartEvent
import dev.versatia.task.PluginScope
import dev.versatia.task.delayTicks
import dev.versatia.task.everyTicks
import dev.versatia.task.keyedJobs
import java.util.UUID
import java.util.logging.Logger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.sound.SoundStop
import org.bukkit.Registry
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent

/**
 * The music of the regions: from a player's join to their quit, a track their column's music names for the time of day
 * in their world (night from tick 13000 to 23000), then the pause, then the next, chosen where they stand then; a track
 * plays to its end wherever they walk meanwhile. It plays at the place the player stands as it starts, loud enough to
 * fill [MusicSettings.RANGE] blocks around: a sound bound to the player would die whenever the client makes their
 * entity anew, as a changed skin does. So a teleport farther than [FAR] blocks or into another world, and a respawn,
 * start the music anew where the player arrives, a tick later, once the client is there. Without music where they
 * stand, it looks again every five seconds.
 * While tracks are configured, the game's own music is stopped every half a second (`music.silence-game-music`): the
 * whole `music` category when the tracks play in another, otherwise each of its `music.*` sounds by name, after which
 * the client waits its usual while before it tries again. Server thread only. See docs/regions.md, Music.
 */
@LocalBean
internal class RegionMusic(private val settings: MusicSettings, private val index: RegionIndex, private val logger: Logger, private val scope: PluginScope) : Listener {
    private val players = scope.keyedJobs<UUID>()
    private val warned = HashSet<String>()
    private val gameMusic = Registry.SOUND_EVENT.keyStream().filter { it.key.startsWith("music.") }.map { SoundStop.named(it) }.toList()

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        start(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) {
        if (event.from.world != event.to.world || event.from.distance(event.to) > FAR) start(event.player, afterArrival = true)
    }

    @EventHandler
    fun onRespawn(event: PlayerRespawnEvent) {
        start(event.player, afterArrival = true)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        players.cancel(event.player.uniqueId)
    }

    /** For the players already online when the plugin starts. */
    @AutoInvoke(Phase.PLUGIN_START_ONLY)
    fun startAll() {
        VersatiaEngine.onlinePlayers.forEach { start(it) }
        scope.launch { everyTicks(SILENCE_EVERY) { silenceGameMusic() } }
    }

    /** Names, once each, the tracks regions.yml gives regions and config.yml lacks. */
    @AutoInvoke(Phase.PLUGIN_RELOAD_OR_START)
    fun checkTracks() {
        warned.clear()
        for (layer in index.worlds.values.flatten()) for (region in layer.regions.values) for (key in MusicChoice.KEYS) {
            val value = region.definition.values[key] ?: continue
            MusicChoice.names(value).forEach { known(it, "${region.definition.path}.$key") }
        }
    }

    private fun start(player: Player, afterArrival: Boolean = false) = players.launch(player.uniqueId) {
        if (afterArrival) delayTicks(1)
        while (true) {
            val track = next(player)
            if (track == null) {
                delay(LOOK_AGAIN)
                continue
            }
            val sound = settings.soundOf(track)
            val at = player.location
            player.playSound(sound, at.x, at.y, at.z)
            try {
                delay(settings.tracks.getValue(track) + settings.pause)
            } finally {
                if (player.isOnline) player.stopSound(sound)
            }
        }
    }

    private fun silenceGameMusic() {
        if (!settings.silenceGameMusic || settings.tracks.isEmpty()) return
        for (player in VersatiaEngine.onlinePlayers) {
            if (settings.source != Sound.Source.MUSIC) player.stopSound(SoundStop.source(Sound.Source.MUSIC)) else gameMusic.forEach(player::stopSound)
        }
    }

    /** The track [player] hears next, null for silence. */
    private fun next(player: Player): String? {
        val location = player.location
        val here = index.worlds[location.world.name].orEmpty().mapNotNull { it[location.blockX, location.blockZ] }
        val time = player.world.time
        val tracks = MusicChoice.tracks(here.map { it.definition.values }, night = time in NIGHT).filter { known(it, null) }
        if (tracks.isEmpty()) return null
        val event = RegionMusicStartEvent(player, RegionStackImpl(here), tracks.random())
        if (!event.callEvent()) return null
        return event.track.takeIf { known(it, null) }
    }

    /** Whether config.yml has [track]; a missing one is logged once, with the value naming it ([at]) where known. */
    private fun known(track: String, at: String?): Boolean {
        if (track in settings.tracks) return true
        if (warned.add(track)) {
            val where = at?.let { "Value at \"$it\" names" } ?: "The music names"
            logger.warning("$where the track \"$track\", which config.yml lacks under music.tracks (tracks: ${settings.tracks.keys.joinToString()}); add it with its length")
        }
        return false
    }

    private companion object {
        val LOOK_AGAIN = 5.seconds
        const val SILENCE_EVERY = 10
        const val FAR = 200.0
        val NIGHT = 13000L..<23000L
    }
}
