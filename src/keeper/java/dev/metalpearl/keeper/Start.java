package dev.metalpearl.keeper;

import java.nio.file.*;
import net.fabricmc.loader.api.*;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Fabric calls this before Minecraft starts, whatever version of it that is. */
public final class Start implements PreLaunchEntrypoint {
  /** Held until the game ends, so that nobody swaps files under it. */
  private static Store store;

  @Override
  public void onPreLaunch() {
    // The player asked for Minecraft's own renderer. That says nothing about the installed version.
    if (Boolean.getBoolean("metalpearl.safeMode")) return;
    try {
      var loader = FabricLoader.getInstance();
      store = new Store(loader.getGameDir().resolve("metalpearl"));
      var origin = loader.getModContainer("metalpearl-keeper").orElseThrow().getOrigin();
      if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return;
      var jar = origin.getPaths().getFirst();
      if (!Files.isRegularFile(jar)) return;
      if (!store.lock()) {
        store.log("Another game or helper uses this folder, so versions stay as they are.");
        return;
      }
      var me = Store.describe(jar);
      var core = loader.getModContainer("metalpearl").map(m -> m.getMetadata().getVersion().getFriendlyString());
      if (core.isPresent() && !core.get().equals(me.version()))
        store.log("MetalPearl " + core.get() + " runs in place of " + me.version() + ". Is there an older JAR in the mods folder?");
      var game = new Release.Game(version(loader, "minecraft"), version(loader, "fabricloader"), Runtime.version().feature());
      var keeper = new Keeper(store, jar, me, game, Feed.built(), new Ask.Mac(), Helper::rehearse);
      if (keeper.start(core.isPresent()) == Keeper.Next.QUIT) System.exit(0);
      var look = new Thread(keeper::look, "MetalPearl updates");
      look.setDaemon(true);
      look.start();
    } catch (Exception e) {
      // Whatever goes wrong here must not keep anyone from playing.
      if (store != null) store.log("The keeper gave up: " + e);
      else e.printStackTrace();
    }
  }

  private static String version(FabricLoader loader, String mod) {
    return loader.getModContainer(mod).orElseThrow().getMetadata().getVersion().getFriendlyString();
  }
}
