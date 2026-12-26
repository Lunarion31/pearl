package dev.pearl.keeper;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.*;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.api.metadata.*;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/** Fabric calls this before Minecraft starts, whatever version of it that is. */
public final class Start implements PreLaunchEntrypoint {
  /** Held until the game ends, so that nobody swaps files under it. */
  private static Store store;

  @Override
  public void onPreLaunch() {
    // The player asked for Minecraft's own renderer. That says nothing about the installed version.
    if (Boolean.getBoolean("pearl.safeMode")) return;
    try {
      var loader = FabricLoader.getInstance();
      store = new Store(loader.getGameDir().resolve("pearl"));
      var origin = loader.getModContainer("pearl-keeper").orElseThrow().getOrigin();
      if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return;
      var jar = origin.getPaths().getFirst();
      if (!Files.isRegularFile(jar)) return;
      if (!store.lock()) {
        store.log("Another game or helper uses this folder, so versions stay as they are.");
        return;
      }
      var me = Store.describe(jar);
      var core = loader.getModContainer("pearl").map(m -> m.getMetadata().getVersion().getFriendlyString());
      if (core.isPresent() && !core.get().equals(me.version()))
        store.log("Pearl " + core.get() + " runs in place of " + me.version() + ". Is there an older JAR in the mods folder?");
      var game = new Release.Game(version(loader, "minecraft"), version(loader, "fabricloader"), Runtime.version().feature());
      var keeper = new Keeper(store, jar, me, game, Feed.built(), new Ask.Mac(), Helper::rehearse);
      if (keeper.start(core.isPresent()) == Keeper.Next.QUIT) System.exit(0);
      if (core.isPresent()
          && !loader.isModLoaded("sodium")
          && Sodium.offer(Sodium.tested(), store, jar.toAbsolutePath().getParent(), game, new Ask.Mac(), file -> clash(loader, file)) == Keeper.Next.QUIT)
        System.exit(0);
      var look = new Thread(keeper::look, "Pearl updates");
      look.setDaemon(true);
      look.start();
    } catch (Exception e) {
      // Whatever goes wrong here must not keep anyone from playing.
      if (store != null) store.log("The keeper gave up: " + e);
      else e.printStackTrace();
    }
  }

  /** Fabric would not start the game at all with two mods that rule each other out. */
  private static Optional<String> clash(FabricLoader loader, Path jar) throws IOException {
    try (var zip = new ZipFile(jar.toFile()); var in = new InputStreamReader(zip.getInputStream(zip.getEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
      var sodium = JsonParser.parseReader(in).getAsJsonObject();
      var version = Version.parse(sodium.get("version").getAsString());
      var breaks = sodium.has("breaks") ? sodium.getAsJsonObject("breaks") : new JsonObject();
      // It can stand in for other mods, and then goes by their names as well.
      var names = new HashSet<>(Set.of("sodium"));
      if (sodium.has("provides")) for (var name : sodium.getAsJsonArray("provides")) names.add(name.getAsString());
      for (var mod : loader.getAllMods()) {
        var about = mod.getMetadata();
        var refused = breaks.get(about.getId());
        boolean clash = names.contains(about.getId()) || !Collections.disjoint(names, about.getProvides());
        if (refused != null)
          for (var range : refused.isJsonArray() ? refused.getAsJsonArray() : List.of(refused))
            clash |= VersionPredicate.parse(range.getAsString()).test(about.getVersion());
        for (var rule : about.getDependencies())
          clash |= rule.getKind() == ModDependency.Kind.BREAKS && names.contains(rule.getModId()) && rule.matches(version);
        if (clash) return Optional.of("It does not run together with " + about.getName() + " " + about.getVersion().getFriendlyString() + ".");
      }
      return Optional.empty();
    } catch (VersionParsingException | RuntimeException e) {
      throw new IOException("Its description cannot be read: " + e.getMessage(), e);
    }
  }

  private static String version(FabricLoader loader, String mod) {
    return loader.getModContainer(mod).orElseThrow().getMetadata().getVersion().getFriendlyString();
  }
}
