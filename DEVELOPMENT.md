# Building and testing Pearl

## Build and run

Use an ARM64 JDK (tested with Temurin 27, Java release target 25), Rust with the aarch64-apple-darwin standard library and Xcode command line tools. Fabric Loader 0.20.1 and Loom 1.20.2 are pinned.

```sh
./gradlew build
MTL_DEBUG_LAYER=1 ./gradlew runClient
```

For a launcher test, put build/libs/pearl-0.21.0.jar in the test instance's mods directory. No extra shader binaries are required. The old triangle diagnostic still runs with JVM flags -Dpearl.triangle=true -Dpearl.frames=600. Leave those flags out for Minecraft.

## Single-player regression scene

Run `MTL_DEBUG_LAYER=1 ./gradlew runClient -PworldSmoke` in the development checkout. Complete first-run onboarding if prompted. Keep the client focused. The development-only mixin creates a new UUID-named creative save under run/saves using seed 12345, disables the tutorial and enters the world. It sends local commands only after verifying the integrated server save directory. At 140 active ticks it builds a platform above the forest, sets noon and places a campfire, pig and cow. At 560 ticks it selects midnight and at 980 it restores noon. Close normally to save. A normal build excludes the mixin and never creates a test world.

Compare [terrain](docs/forest.png), [daylight](docs/world-day.png), [moving particles](docs/world-particles.png) and [night lighting](docs/world-night.png). Look for visible leaf cutouts, clouds, a first-person hand, both textured animals, changing smoke and embers, a darkened forest and local light around the fire. See the [run log excerpt](docs/world-run.log.txt).

## Feature tour

Run `MTL_DEBUG_LAYER=1 ./gradlew runClient -Ptour=metal`, then `./gradlew runClient -Ptour=vanilla`. Each creates its own world, visits 20 stops in about two minutes, ignores the keyboard and mouse, and quits. Compare the numbered screenshots in run/tour-metal and run/tour-vanilla.

`./gradlew startupTest` injects damaged files and failed launches without opening the game.

## Test packs

To try it, copy src/test/resources/shaderpacks/tiny. It [splits the screen in four](docs/pack-tiny.png): the frame, its history, distance from the camera, and a color pattern that is greener towards the top and redder towards the right.

src/test/resources/shaderpacks/world draws terrain, water, mobs and the held item with its own shaders. Change `VIEW` in its shaders/lib/settings.glsl to [see each buffer](docs/pack-world.png): color, surface directions, light levels, and the depth behind water and glass.

src/test/resources/shaderpacks/shadow [casts shadows](docs/pack-shadow.png) from the sun and moon, colored ones through stained glass. Its `VIEW` shows the shadow map, the map's colors, and shadows worked out from the finished picture.

src/test/resources/shaderpacks/ids [paints everything in the color of its id](docs/pack-ids.png). Its block.properties, entity.properties and item.properties say what gets which number, and changes to them show at once. Its `VIEW` shows the way to each block's center, the ids in the shadow map, and the held items.

src/test/resources/shaderpacks/settings [has options, two profiles and its own Nether](docs/pack-settings.png). Its shaders.properties hides the sun and clouds, changes how glass mixes and draws two buffers small.

src/test/resources/shaderpacks/deferred [lights the world after drawing it](docs/pack-deferred.png). A prepare pass makes a table of sky colors, deferred passes light everything solid, and water and glass then bend what is behind them. Its `VIEW` shows what counts as see-through or as the hand, surface directions, the picture in eight sizes, the picture before water, and the table.

src/test/resources/shaderpacks/values [checks its own pictures and calculated values](docs/pack-values.png). The squares are green if what they stand for holds. The bars show rain, light, effects and more, so they move when you walk into a cave or it starts to rain. Mobs are blue because their texture is no atlas.

src/test/resources/shaderpacks/lights [spreads colored light from lamps](docs/pack-lights.png), block by block, in images of its own. Red glass colors what comes through. Its option `SIZE` sets how far the light reaches. The small square in the lower left corner is green while the pack's setup and begin programs run when they should.

`./gradlew packTest` loads good and broken packs without opening the game. `MTL_DEBUG_LAYER=1 ./gradlew runClient -Ptour=packs` loads, edits, breaks and repairs the tiny pack in a world of its own, then quits after about a minute. `-Ptour=world` and `-Ptour=world2` do the same with the world pack: the first shows its buffers, hurt flash, name tags and the dying dragon next to the game's own picture, the second edits, reloads and visits other places. `-Ptour=shadow` and `-Ptour=shadow2` follow shadows through the day, over natural terrain and into the Nether. `-Ptour=ids` lines up one of everything that carries an id. `-Ptour=settings` and `-Ptour=settings2` go through options, shaders.properties and dimensions. `-Ptour=deferred` and `-Ptour=deferred2` do the same for the deferred pack, with different things in hand, fire, water and a pack without world shaders. `-Ptour=values` takes the values pack through rain, snow, darkness, effects and other dimensions. `-Ptour=lights` lights a dark room with eight lamps, then changes the option, the window and the dimension. `-Ptour=menu` picks a pack and changes its settings with clicks.

## Regression checks

1. Look for Metal API Validation Enabled, the Pearl device line, Minecraft's Metal backend selection and cocoa window creation. The development account can produce a Realms authorization warning.
2. Check the [loading screen](docs/loading.png), first-run accessibility prompt if enabled, and title screen. Confirm that the panorama animates, lettering is upright, the splash is yellow and GUI elements align.
3. Resize the window. Compare [the resized menu](docs/menu-resized.png) and close the window. Check the log for clean shutdown and validation errors. For frame capture launch the client JVM under Xcode with GPU frame capture enabled.
4. Run bash shaders/check.sh for the separate offline fixtures. Tested with glslangValidator 16.7.0, SPIRV-Tools 2026.4 and spirv-cross 1.4.370.0 on PATH. Pass --update to regenerate the triangle MSL.

See [architecture](ARCHITECTURE.md), [compatibility](COMPATIBILITY.md) and [roadmap](ROADMAP.md).
