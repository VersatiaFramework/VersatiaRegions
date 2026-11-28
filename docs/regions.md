# How VersatiaRegions works

For contributors: how the regions are kept, read and painted. Plugin authors and server admins read
the site (VersatiaRegions under Plugins, and its page of the server admin guide).

## Model

A world of `regions.yml` has layers in the order of the file, outermost first. In a layer a column
(x, z) lies in at most one region; a region is 2D, the whole column. The regions a column lies in,
one per layer, are its `RegionStack`, and a value is read from the innermost region that sets it.
No region records a parent: what a column inherits follows from where it lies, so a region of the
second layer may cross the border of two regions of the first.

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

## Painting

The outline a builder draws (`editor/Draft`) is a set of columns, shared by everyone drawing the
region, with the lines that put them there so that a whole line can be removed. Lines step by
sides only (`lineOf`), so that a fill never slips through a diagonal.

`Painting.fill` floods by sides from the column the builder looks at, inside a box; reaching the
box's edge means the shape is open.

1. First the walls are the outline alone, the box the outline's plus one. A closed shape is the
   flood plus the outline's columns touching it, diagonally included so that the corners stay;
   the columns it shares with other regions of the layer are counted, and the builder chooses
   which side loses them.
2. When that is open, the walls are the outline and every region of the layer, the builder's own
   included, and the box all of them. The missing border is then the border of the regions around,
   so nothing overlaps; an arc drawn on a region's own border grows it.

The flood and the cut run on `Dispatchers.Default` from the grid as it was; `RegionPainter`
applies the result only while the layer still has that grid. A border is never stored: it is the
columns of a region touching another region or none by a side (`Grid.isBorder`), so a cut moves
the loser's border one column into it by itself.

## Players and events

`RegionTracker` keeps each player's stack and compares it with that of every column they come to,
firing the events of [events.md](events.md); it checks the players of a world again after its
shapes changed and after a reload.
