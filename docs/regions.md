# How VersatiaRegions works

For contributors: how the regions are kept, read and painted. Plugin authors and server admins read
the site (VersatiaRegions under Plugins, and its page of the server admin guide).

## Model

A world of `regions.yml` has layers in the order of the file, outermost first. In a layer a column
(x, z) lies in at most one region; a region is 2D, the whole column. The regions a column lies in,
one per layer, are its `RegionStack`, and a value is read from the innermost region that sets it.
No region records a parent: what a column inherits follows from where it lies, so a region of the
second layer may cross the border of two regions of the first, unless the region has a parent.

## Regions drawn within a region

`parents` of `regions.yml` may give any region a parent: one region of a layer before its own, in the
same world. Its columns then lie in that region only: a fill and a fill's preview are cut to it
(`Painting.fill`), and whatever takes columns from the parent (a fill, a delete, an import) takes
them from the region too, and from regions drawn within it in turn (`geometry/Nesting`,
`editor/RegionNesting`). The columns are gone for good, so a fill or a delete that would cut says
what and waits for a confirmation. Deleting the parent leaves the link, and nothing can be painted in
the region until a region of that id exists again or `/regions parent <region> none` removes it. A
load never cuts, so that a typo in the file loses nothing; it warns of columns outside their parent.

## Grids

`geometry/Grid` holds one layer: per chunk either `Cells.Uniform` (every column in one region) or
`Cells.Mixed` (256 palette indices), index 0 for none. A grid is immutable; `edit` builds a copy
that shares the chunks it did not touch. `RegionIndex` keeps the grids of every world in one
`@Volatile` map, so any thread reads a whole state, and `replace` swaps in a changed grid on the
server thread.

Each layer's grid is a file in the world's folder, `<world>/VersatiaRegions/regions/<layer>.bin`,
so that it travels with the map (`storage/GridFile`): GZIP, a magic number, the format
(`GridFile.FORMAT`, bumped on any change), the palette of the regions that have columns, then the
chunks. A write goes through a temporary file and a move, in the background after every change
and again when the plugin stops or reloads, always writing the grid the layer has when the write
starts.

## Areas

`Regions.areaOrNull(id)` hands out a region's columns as a `RegionArea`: its `Area` (`Grid.areaOf`),
worked out once per layer and region (`Layer.areaOf`) and kept with the layer, whose grid never
changes, so a changed shape comes with a new layer and a new area. `randomColumn` takes column
number `n` of the area (`Area.nth`, the order of `forEach`) for a random `n`, so every column is as
likely. `Region.value` reads the region's own value, not what the column inherits.

## Painting

The outline a builder edits (`editor/Draft`) is a set of columns, shared by everyone editing the
region: it starts as the region's saved border (`Grid.borderOf`), and holds the lines drawn since
so that a whole line can be removed. A fill replaces the region with the shape the outline gives,
leaving out the holes and enclaves the saved border enclosed, and the outline starts again from
the new border. Lines step by
sides only (`lineOf`), so that a fill never slips through a diagonal.

The saved border has no lines, so sneaking left click takes its straight side instead
(`Draft.removeSideThrough`): from the column clicked it grows a chain of saved columns on both
ends while every column stays within 0.8 of the line between the chain's ends and no two steps lie
more than a quarter turn apart, which a stepped slope passes and a corner fails. Each end grows by
the first such neighbour, sides before diagonals, and again by the straightest one; the longer
chain wins, since either alone can be misled where a diagonal looks straighter before the steps
show. An end another side goes on from stays.

`Painting.fill` works from the outline alone, never from where the builder looks: the shape is the
outline's columns and every area it encloses, found by flooding by sides from each side of each of
its columns; a flood reaching the edge of its box is open, and what it visited is not tried again.

1. First the walls are the outline alone, the box the outline's plus one. The columns the shape
   shares with other regions of the layer are counted, and the builder chooses which side loses
   them.
2. When the outline encloses nothing by itself, the walls are the outline and every other region of
   the layer, and the box all of them: an outline drawn up to other regions ends at their borders.
3. When that encloses nothing either, the builder's chain of lines is closed (its last column joined
   to its first) and the next fill tries again; an outline that cannot be closed is written as the
   columns it is.

The flood and the cut run on `Dispatchers.Default` from the grid as it was; `RegionPainter`
applies the result only while the layer still has that grid. A border is never stored: it is the
columns of a region touching another region or none by a side (`Grid.isBorder`), so a cut moves
the loser's border one column into it by itself.

## Importing

`markers/MarkerImporter` (`/regions import <file>`) turns blocks under a map into regions. It lists
the chunks a world holds from the tables at the head of its region files (`RegionFiles`), never
generating one, and loads them through the server, 32 at a time, since a chunk of an older version
is in an older format until the server brings it up to date. Every reader runs on the server
thread, so `MarkerHarvest` needs no lock: per column it looks up each layer's block, outermost
first, by the region of the layer before it lies in (`within`), keeps the region numbers chunk by
chunk and counts the blocks that marked none. Nothing is written until the last chunk is read; then
each layer's grid is the current one with the marked columns put in, worked out on
`Dispatchers.Default` and worked out again on the server thread if a builder changed the layer
meanwhile.

## Music

`RegionMusic` keeps a coroutine per online player (a `KeyedJobs` of the plugin's scope, cancelled
at quit): it picks a track where the player stands, plays it at that place with volume 100, heard
alike within 1600 blocks, waits the track's length and `music.pause`, stops the sound and picks
again. A sound bound to the player (`Sound.Emitter.self()`) would die whenever the client makes
their entity anew, as a changed skin does, so a teleport farther than 200 blocks or into another
world, and a respawn, start the loop anew a tick later. A track plays to its end wherever the
player walks meanwhile; without music where they stand, it looks
again every five seconds. `MusicChoice` decides from the values of the column's regions, the
innermost first: the first region naming tracks for the time of day wins, `music-day` or
`music-night` by the world's time (night from tick 13000 to 23000), or `music` where a region sets
neither of those two; an empty value is silence. A value is a list or one text split at commas, so
that `/regions set <region> music a,b` works. A track config.yml lacks is logged once and skipped.
`RegionMusicStartEvent` fires before each track. While tracks are configured and
`music.silence-game-music` is on, every ten ticks the game's own music is stopped for every player:
the whole `music` category when the tracks play in another, otherwise each `music.*` sound of the
`SOUND_EVENT` registry by name; the client's music manager then waits its usual delay.

## Players and events

`RegionTracker` keeps each player's stack and compares it with that of every column they come to,
firing the events of [events.md](events.md); it checks the players of a world again after its
shapes changed and after a reload.

## Titles

`title/RegionTitle` listens to `PlayerRegionChangedEvent` and shows the named regions of the column
(those `messages/regions.yml` names), outermost first: two as the title, `outer - inner`, the third
as the subtitle and each further one in brackets after it, since a title has no line breaks. It shows
when those named regions change, not for changes among unnamed ones, on leaving all of them, or for
shapes painted under the player. Times and `title.enabled` are in config.yml.
