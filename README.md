# Pearl 0.21.0

A Metal renderer for Minecraft on Apple silicon. It is a Fabric mod for Minecraft Java Edition 26.4.1, with Metal as the game's only graphics backend. It is experimental, so **test it in a separate instance.** Remove the mod to get the game's own renderer back.

- **Shader packs.** 58 packs were tried with their default settings, among them the 54 most downloaded on Modrinth besides Complementary Reimagined, Photon, BSL and Sildur's Vibrant Shaders. All of them load, and nearly all look right. The gaps are listed [pack by pack](COMPATIBILITY.md#shader-packs-tried). Colored lights work in Photon, BSL and Complementary Reimagined.
- **Sodium.** Pearl is made to [run together with it](#sodium). Complementary Reimagined, Photon, BSL and Sildur's were tried with Sodium 0.9.4 and look the same as without it.
- **Other mods.** 73 other mods have been run with Pearl all at once, and later with Sodium alongside them. What each one was seen doing is listed under [mods tried](COMPATIBILITY.md#mods-tried). A mod that is not on the list may or may not work.

Vanilla single-player has been tested in the Overworld, Nether and End. Online play has not been tested.

![Minecraft title screen rendered by Pearl](docs/menu.png)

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

## Sodium

Pearl is made to run together with [Sodium](https://modrinth.com/mod/sodium). If it is missing, Pearl asks once at the start. With a yes it downloads the original file from Modrinth into the mods folder, and Sodium is there from the next start on. It is a separate mod by CaffeineMC with [a license of its own](https://polyformproject.org/licenses/shield/1.0.0), and no part of it is inside Pearl.

- **One place for settings.** Sodium's video settings have an entry for Pearl that leads to the shader packs.
- **A file is only used if it is the right one.** Pearl knows its size and SHA-256. If another mod does not run together with Sodium, nothing is installed and Pearl says which one.
- **It is yours from then on.** Update, turn off or delete it like any other mod. Pearl does not bring it back. To be asked again, delete pearl/keeper-state.txt.

Pearl also runs without it.

**Everything in one step.** Every release also has a file ending in with-sodium.mrpack. Prism, the Modrinth App and other launchers open it as a new instance with Fabric, Pearl and the original Sodium, and nothing has to be asked. `./gradlew build` puts one into build/modpack.

## Updates and going back

The JAR in the mods folder is a small keeper with Pearl inside. If Pearl does not fit your Minecraft, Fabric Loader or Java, the game still starts, and a dialog says why and what can be done: quit, play with Minecraft's own renderer, or use a version that fits.

- **Nothing is installed without a yes.** A new version is checked first, and the old one is kept in the game directory's pearl/versions folder.
- **A new version is on trial.** If it ends twice before showing a picture, the old one comes back by itself. If it shows a picture but the game never closes normally, the keeper asks.
- **By hand.** Quit the game and open the JAR in the mods folder with Java (`java -jar pearl-0.21.0.jar`). It goes back to the version before or looks for updates.
- **When it looks online.** Only when you press the button. `check=always` in pearl/updates.txt looks at every start and asks at the next one, `check=never` turns looking off. It only reads a list from GitHub and sends nothing about you or your Mac. Like any website, GitHub sees your internet address.

Updates come from this project's GitHub releases and are signed. A build without the release key in it only offers versions already on the Mac. The keeper cannot help if another mod keeps Fabric from starting.

## Shader packs

In the game, open Options and then Shader Packs, or Shader Packs in Sodium's video settings. Open Pack Folder shows where packs belong, as a zip or a folder. New ones appear in the list by themselves. A click on a pack turns it on, and Off turns it off again.

![The list of shader packs in the game](docs/pack-screen.png)

The choice is kept in config/pearl.properties, which can also be edited by hand:

```properties
shaderPack=tiny
```

The game picks up changes to that file and to the pack while it runs. If a pack does not load, chat shows the file and line, and the last working pack stays on. An empty name switches packs off. The first time, a big pack takes about five seconds on an M5 Pro and longer on smaller Macs. The line above the hotbar shows how far it is, and the game goes on meanwhile. After that it takes one or two seconds. The log lists every part of a pack that is not used yet.

### Settings

Pack Settings in the list of packs, or a double click, opens the pack's own menu with its pages, sliders, profiles and translations. Values that are not the pack's usual ones are yellow. Apply shows them in the world behind the menu, Done keeps them, and Reset All goes back to what the pack came with.

They are kept in a text file next to the pack, named like the pack with .txt at the end. For shaderpacks/settings that is shaderpacks/settings.txt:

```properties
profile=DRAWN
VIEW=1
WARM=off
```

`profile` picks one of the pack's own presets. Lines with an option win over the profile. Switches take on and off. Everything else takes one of the values the pack lists. A line the pack does not know, or a value it does not allow, is left out, and chat says which ones are allowed. The menu leaves comments and lines it does not know in that file. The pack's own files are never changed. Iris and OptiFine keep a pack's options in the same kind of file, but without the `profile` line.

A pack can bring other shaders for each dimension. They change when you go through a portal. In a dimension the pack leaves out, the game draws for itself.

### Test packs

To try it, copy src/test/resources/shaderpacks/tiny. It [splits the screen in four](docs/pack-tiny.png): the frame, its history, distance from the camera, and a color pattern that is greener towards the top and redder towards the right.

src/test/resources/shaderpacks/world draws terrain, water, mobs and the held item with its own shaders. Change `VIEW` in its shaders/lib/settings.glsl to [see each buffer](docs/pack-world.png): color, surface directions, light levels, and the depth behind water and glass.

src/test/resources/shaderpacks/shadow [casts shadows](docs/pack-shadow.png) from the sun and moon, colored ones through stained glass. Its `VIEW` shows the shadow map, the map's colors, and shadows worked out from the finished picture.

src/test/resources/shaderpacks/ids [paints everything in the color of its id](docs/pack-ids.png). Its block.properties, entity.properties and item.properties say what gets which number, and changes to them show at once. Its `VIEW` shows the way to each block's center, the ids in the shadow map, and the held items.

src/test/resources/shaderpacks/settings [has options, two profiles and its own Nether](docs/pack-settings.png). Its shaders.properties hides the sun and clouds, changes how glass mixes and draws two buffers small.

src/test/resources/shaderpacks/deferred [lights the world after drawing it](docs/pack-deferred.png). A prepare pass makes a table of sky colors, deferred passes light everything solid, and water and glass then bend what is behind them. Its `VIEW` shows what counts as see-through or as the hand, surface directions, the picture in eight sizes, the picture before water, and the table.

src/test/resources/shaderpacks/values [checks its own pictures and calculated values](docs/pack-values.png). The squares are green if what they stand for holds. The bars show rain, light, effects and more, so they move when you walk into a cave or it starts to rain. Mobs are blue because their texture is no atlas.

src/test/resources/shaderpacks/lights [spreads colored light from lamps](docs/pack-lights.png), block by block, in images of its own. Red glass colors what comes through. Its option `SIZE` sets how far the light reaches. The small square in the lower left corner is green while the pack's setup and begin programs run when they should.

`./gradlew packTest` loads good and broken packs without opening the game. `MTL_DEBUG_LAYER=1 ./gradlew runClient -Ptour=packs` loads, edits, breaks and repairs the tiny pack in a world of its own, then quits after about a minute. `-Ptour=world` and `-Ptour=world2` do the same with the world pack: the first shows its buffers, hurt flash, name tags and the dying dragon next to the game's own picture, the second edits, reloads and visits other places. `-Ptour=shadow` and `-Ptour=shadow2` follow shadows through the day, over natural terrain and into the Nether. `-Ptour=ids` lines up one of everything that carries an id. `-Ptour=settings` and `-Ptour=settings2` go through options, shaders.properties and dimensions. `-Ptour=deferred` and `-Ptour=deferred2` do the same for the deferred pack, with different things in hand, fire, water and a pack without world shaders. `-Ptour=values` takes the values pack through rain, snow, darkness, effects and other dimensions. `-Ptour=lights` lights a dark room with eight lamps, then changes the option, the window and the dimension. `-Ptour=menu` picks a pack and changes its settings with clicks.

## If the game does not start

Look in the pearl folder of the game directory. startup.log shows how far each launch got and diagnostics.txt lists versions and hardware. A damaged extracted library is replaced automatically. To play with Minecraft's own renderer, add the Java argument `-Dpearl.safeMode=true` or remove the mod.

## Regression checks

1. Look for Metal API Validation Enabled, the Pearl device line, Minecraft's Metal backend selection and cocoa window creation. The development account can produce a Realms authorization warning.
2. Check the [loading screen](docs/loading.png), first-run accessibility prompt if enabled, and title screen. Confirm that the panorama animates, lettering is upright, the splash is yellow and GUI elements align.
3. Resize the window. Compare [the resized menu](docs/menu-resized.png) and close the window. Check the log for clean shutdown and validation errors. For frame capture launch the client JVM under Xcode with GPU frame capture enabled.
4. Run bash shaders/check.sh for the separate offline fixtures. Tested with glslangValidator 16.7.0, SPIRV-Tools 2026.4 and spirv-cross 1.4.370.0 on PATH. Pass --update to regenerate the triangle MSL.

See [architecture](ARCHITECTURE.md), [compatibility](COMPATIBILITY.md) and [roadmap](ROADMAP.md).

## License

Pearl is free software under the [GNU General Public License](LICENSE), version 3 or later. You may use, change and share it. If you share a changed version, it must stay under the same license, with its source code. [NOTICE.txt](NOTICE.txt) adds the permission to combine it with Minecraft and Fabric Loader, which have other licenses. The open-source libraries inside are listed in [THIRD-PARTY.txt](THIRD-PARTY.txt).

Pearl is not an official Minecraft product. It is not approved by or associated with Mojang or Microsoft.
