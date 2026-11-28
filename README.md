# VersatiaRegions

Regions of any shape for Paper 26.3, built on [Versatia](https://versatia.dev/). A world has layers of regions,
outermost first; in each layer a column lies in at most one region, and a column inherits from the regions of every
layer it lies in, the innermost one winning. Builders paint the shapes in game; they are kept in the world's folder, so
they travel with the map.

Plugin authors read [VersatiaRegions](https://versatia.dev/experimental/plugins/regions) on the site, server admins
its [admin page](https://versatia.dev/admin/experimental/regions); [docs/regions.md](docs/regions.md) explains the
inside for contributors.

## Plugins it needs

| Plugin | Dependency |
|---|---|
| VersatiaCore | required |
| CommandAPI | optional: `/regions`, without which regions cannot be drawn |

## Events

VersatiaRegions fires an event before a player moves or teleports into other regions, which another
plugin may deny, one after, one when a builder changes the shapes, and one before each track of the
regions' music; [docs/events.md](docs/events.md)
lists them.

## Building

```
./gradlew build
```

Java 25 is required. Copy `local.properties.example` as `local.properties` and set `pluginsDir` to have the build copy
the JAR to your server; without it the copy is skipped.

## License

Apache License 2.0, see [LICENSE](LICENSE).
