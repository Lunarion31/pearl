# Using Pearl

## Shader packs

In the game, open Options and then Shader Packs, or Shader Packs in Sodium's video settings. Open Pack Folder shows where packs belong, as a zip or a folder. New ones appear in the list by themselves. A click on a pack turns it on, and Off turns it off again.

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

## If the game does not start

Look in the pearl folder of the game directory. startup.log shows how far each launch got and diagnostics.txt lists versions and hardware. A damaged extracted library is replaced automatically. To play with Minecraft's own renderer, add the Java argument `-Dpearl.safeMode=true` or remove the mod.
