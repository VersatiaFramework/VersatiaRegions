# Instrukcja agentów — VersatiaRegions

Zweryfikowano 2026-12-15 (czytanie kodu, `plugin.yml`, `build.gradle.kts`; `./gradlew build` z jbr-25 przechodzi, testy
bez błędów). W grze i na serwerze nic nie sprawdzano.

## Zakres

- Regiony świata o dowolnym kształcie (`dev.versatia.regions`, Paper 26.3, Kotlin, Versatia). Świat ma **warstwy**
  regionów (od zewnętrznej); w warstwie kolumna (x, z) leży w najwyżej jednym regionie, dziedziczy po regionach
  wszystkich warstw, wygrywa najbardziej wewnętrzny. Region może mieć rodzica (`parents` w `regions.yml`).
- Opis działania dla kontrybutorów: `docs/regions.md`; zdarzenia: `docs/events.md`; ogólnie `README.md`.

## Moduły (`src/main/kotlin/dev/versatia/regions/`)

- `Regions`, `RegionsImpl`, `RegionStackImpl`, `RegionIndex`, `RegionTracker` — publiczne API, indeks siatek, śledzenie
  wejść graczy.
- `geometry/` — `Grid`, `Columns`, `Painting`, `Nesting`; `storage/GridFile` — plik siatki warstwy.
- `config/` — `RegionSettings`, `RegionsFile` (`regions.yml`); `editor/` — edytor w grze (szkice, kontury, `RegionPainter`).
- `command/` — `/regions` (CommandAPI, opcjonalne; bez niego nie narysuje się regionów).
- `markers/` — import znaczników; `title/` — tytuł z nazwami regionów przy wejściu; `music/` — muzyka regionów.
- `event/` — zdarzenia (`PlayerRegionChangeEvent`, `PlayerRegionChangedEvent`, `RegionShapesChangedEvent`,
  `RegionMusicStartEvent`).

## Zależności

- `depend: VersatiaCore`; `softdepend: CommandAPI` (tylko DSL Kotlin CommandAPI jest w JAR-ze pluginu).
- Permission: `versatia.regions.command.regions` (domyślnie op).
- Wersja `0.0.1`, publikowany do mavenLocal jako `dev.versatia:VersatiaRegions` (`publishToMavenLocal`).

## Budowanie i testy

- Z `JAVA_HOME` na jbr-25 (`C:\Users\3ndrj\.jdks\jbr-25.0.4.1`): `./gradlew build` (testy JUnit + `checkPluginYml`).
- JAR na serwer: `build/libs/VersatiaRegions-0.0.1-plugin.jar` (klasy pluginu + DSL CommandAPI); JAR bez dopisku to tylko
  API do publikacji.
- `deployPlugin` kopiuje JAR do serwera tylko przy `local.properties` z `pluginsDir` (plik gitignorowany; brak = pomija).
  Nie wdrażaj bez wyraźnej zgody usera.
- Pliki: `src/main/resources/resources/{config.yml,regions.yml,messages/regions.yml}`; testy pilnują też dostarczanych
  plików (`ShippedFilesTest`).

## Reload i wdrożenie

- `versatia reload regions` przeładowuje też pluginy zależne — używać świadomie (zweryfikowane 2026-12-13, wg `../AGENTS.md`;
  z kodu zależą od regionów `MaRPG-Monsters` i `MaRPG`). Nazwa małymi literami.
- Kształty leżą w folderze świata: `<świat>/VersatiaRegions/regions/<warstwa>.bin`. Zapis w tle po każdej zmianie i przy
  stop/reload.
- Procedura wdrożenia: `../wiedza/wdrozenie.md`.

## Wpływ zmian na inne repozytoria

- `../MaWorldView` (zweryfikowane 2026-12-15 czytaniem kodu: `layout.py`, `regions.py`, `regionedit.py`, `regionapply.py`)
  czyta i zapisuje `plugins/VersatiaRegions/regions.yml` (`worlds.<świat>.<warstwa>.<region>`),
  `plugins/VersatiaRegions/messages/regions.yml` (`region.<id>`) i siatki `<świat>/VersatiaRegions/regions/<warstwa>.bin`
  (format `GridFile`: GZIP, magic `0x5652474E` „VRGN”, format 1, paleta, chunki). Zmiana formatu (podbij `FORMAT`), układu
  `regions.yml` albo kluczy messages = poprawka w MaWorldView.
- API `Regions` (`RegionArea`, `Regions`, `value`) importują `../MaRPG-Monsters` (`link/Links.kt`; `compileOnly`,
  `softdepend` + `@ConditionalOnPlugin("VersatiaRegions")`; czyta wartość `monster-packs`) i `../MaRPG`
  (`region/NpcRegionCondition.kt`, `region/RegionTag.kt` — tag `<region:id>` i warunek dialogu). Zmiana sygnatur API je łamie.
- Zdarzeń VersatiaRegions (`PlayerRegionChange*`, `RegionShapesChangedEvent`, `RegionMusicStartEvent`) nie używa w kodzie
  żaden z `MaRPG-Monsters`, `MaRPG`, `MaRPG-Skills`. `MaRPG-Skills` w ogóle nie odwołuje się do VersatiaRegions.
- Stosuj nadrzędne instrukcje z `../AGENTS.md` i `../VERSATIA.md`.
