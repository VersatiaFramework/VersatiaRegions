# VersatiaRegions

Regions of any shape for Paper 26.3, built on [Versatia](https://versatia.dev/). A world has layers of regions,
outermost first; in each layer a column lies in at most one region, and a column inherits from the regions of every
layer it lies in, the innermost one winning. Builders paint the shapes in game; they are kept in the world's folder, so
they travel with the map.

## Plugins it needs

| Plugin | Dependency |
|---|---|
| VersatiaCore | required |

## Building

```
./gradlew build
```

Java 25 is required. Copy `local.properties.example` as `local.properties` and set `pluginsDir` to have the build copy
the JAR to your server; without it the copy is skipped.

## License

Apache License 2.0, see [LICENSE](LICENSE).
