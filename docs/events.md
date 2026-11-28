# Events

Every event VersatiaRegions fires, all in the package `dev.versatia.regions.event` and on the
server thread. An event fired before something happens is named in the present and may be denied;
one fired after it is named in the past and only informs.

| Event | When | A listener can |
|---|---|---|
| [`PlayerRegionChangeEvent`](#playerregionchangeevent) | before a player moves or teleports into other regions | deny it, with a reason the player reads |
| [`PlayerRegionChangedEvent`](#playerregionchangedevent) | after a player's regions changed | read which regions they entered and left |
| [`RegionShapesChangedEvent`](#regionshapeschangedevent) | after a builder filled, cut or deleted regions | read which regions changed |
| [`RegionMusicStartEvent`](#regionmusicstartevent) | before a track of the regions' music plays to a player | cancel it, or play another track |

## Listening

A plugin listening to these events compiles against VersatiaRegions
(`compileOnly("dev.versatia:VersatiaRegions:<version>")`) and names it in `plugin.yml`: under
`depend` when it needs it, under `softdepend` when it runs without it too. A Versatia plugin of the
second kind marks the listener `@ConditionalOnPlugin("VersatiaRegions")`, so that the listener,
which names VersatiaRegions' classes, exists only on a server running it.

A denied event takes a whole sentence from the denying plugin's messages; one cancelled without a
reason (`isCancelled = true`) shows VersatiaRegions' own sentence, `move.denied` of its messages.

```kotlin
@ConditionalOnPlugin("VersatiaRegions")
class ArenaRules(private val combat: CombatTags, private val messages: Messages) : Listener {
    @EventHandler
    fun onChange(event: PlayerRegionChangeEvent) {
        if (event.left.any { it.id == "arena" } && combat.isTagged(event.player)) event.deny(messages["arena.no-escape"].get())
    }
}
```

## PlayerRegionChangeEvent

Before `player` walks, swims, flies or rides into a column, or teleports to one (through a portal
too), whose regions differ from those they are in, comparing the regions of every layer by id.
Denied, the move or the teleport does not happen and the player reads the reason: a move's on the
action bar, so that pushing against a border does not fill the chat, a teleport's in the chat.
Joining and respawning cannot be denied; they fire only `PlayerRegionChangedEvent`.

| Property | |
|---|---|
| `from` | the regions the player is in, one per layer |
| `to` | the regions of the column they would come to |
| `cause` | `MOVE` or `TELEPORT` |
| `entered`, `left` | the regions of any layer in `to` and not in `from`, and the other way round |

## PlayerRegionChangedEvent

After `player`'s regions changed: they moved, teleported, joined (`from` is then empty, and the
event fires only when they join inside a region), respawned, or a builder painted or deleted the
regions under them while they stood there (cause `REGIONS`, right after
`RegionShapesChangedEvent`), and after a reload changed regions.yml or the grids.

| Property | |
|---|---|
| `from` | the regions the player was in |
| `to` | the regions they are in now |
| `cause` | `MOVE`, `TELEPORT`, `JOIN`, `RESPAWN` or `REGIONS` |
| `entered`, `left` | the regions of any layer they entered and left |

## RegionShapesChangedEvent

After a builder's fill took columns for a region, cut other regions, or `/regions delete` emptied
one; the new shapes are in place and being saved.

| Property | |
|---|---|
| `world` | the world |
| `layer` | the layer whose regions changed |
| `regions` | the regions that gained or lost columns |

## RegionMusicStartEvent

Before a track of the regions' music plays to `player`: as they join, and after each track and its
pause, chosen at random among those the music of `regions` names for the time of day (see
[docs/regions.md](regions.md#music)). Cancelled, the player hears nothing, and VersatiaRegions looks
again five seconds later, which suits a place with music of its own, such as a lobby.

| Property | |
|---|---|
| `regions` | the regions where the player stands |
| `track` | the track to play, which a listener may set to another of `music.tracks` in config.yml |
