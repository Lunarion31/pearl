package dev.metalpearl.keeper;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.*;

/** What the JAR does when it is opened by itself: shows its version, looks for updates, goes back. */
public final class Helper {
  static final String CORE = "META-INF/jars/metalpearl-core.jar";
  private static final String LIBRARY = "macos-arm64/libmetalpearl";

  public static void main(String[] args) throws Exception {
    var own = own();
    if (args.length == 1 && args[0].equals("--check")) {
      try {
        System.out.println(check(own));
      } catch (IOException e) {
        System.out.println(e.getMessage());
        System.exit(1);
      }
      return;
    }
    var ask = new Ask.Mac();
    try {
      run(own, ask);
    } catch (IOException e) {
      ask.tell(e.getMessage());
    }
  }

  private static Path own() throws URISyntaxException {
    return Path.of(Helper.class.getProtectionDomain().getCodeSource().getLocation().toURI());
  }

  private static void run(Path own, Ask ask) throws IOException {
    var folder = own.toAbsolutePath().getParent();
    // From the mods folder or from the versions kept beside it.
    var game = folder.endsWith("mods") ? folder.getParent()
        : folder.endsWith(Path.of("metalpearl", "versions")) ? folder.getParent().getParent() : null;
    if (game == null || !Files.isDirectory(game.resolve("mods"))) {
      ask.tell("This is MetalPearl " + Store.describe(own).version() + ", a mod for Minecraft with Fabric.\n\nPut this file into the mods folder of your game.");
      return;
    }
    try (var store = new Store(game.resolve("metalpearl"))) {
      if (!store.lock()) {
        ask.tell("Minecraft is running from this folder. Please quit it first.");
        return;
      }
      if (store.get("minecraft").isEmpty()) {
        ask.tell("Start Minecraft with MetalPearl once, then this helper knows which version you play.");
        return;
      }
      var jar = installed(game.resolve("mods"));
      var last = new Release.Game(store.get("minecraft"), store.get("loader"), Integer.parseInt(store.get("java")));
      new Keeper(store, jar, Store.describe(jar), last, Feed.built(), ask, Helper::rehearse).choose();
    }
  }

  private static Path installed(Path mods) throws IOException {
    var found = new ArrayList<Path>();
    try (var files = Files.newDirectoryStream(mods, "*.jar")) {
      for (var file : files)
        try (var zip = new ZipFile(file.toFile())) {
          if (zip.getEntry(Store.INFO) != null) found.add(file);
        } catch (IOException e) {
          // Not our file, and not our business.
        }
    }
    if (found.size() == 1) return found.getFirst();
    throw new IOException(found.isEmpty() ? "There is no MetalPearl in the mods folder." : "There is more than one MetalPearl in the mods folder. Keep only one of them.");
  }

  /** Makes sure that this JAR is whole, down to the library inside the mod inside it. */
  static String check(Path own) throws IOException {
    var release = Store.describe(own);
    try (var zip = new ZipFile(own.toFile())) {
      var entry = zip.getEntry(CORE);
      if (entry == null) throw new IOException("The mod itself is missing.");
      byte[] library = null;
      String digest = null;
      try (var core = new ZipInputStream(zip.getInputStream(entry))) {
        for (ZipEntry inner; (inner = core.getNextEntry()) != null; )
          if (inner.getName().equals(LIBRARY + ".dylib")) library = core.readAllBytes();
          else if (inner.getName().equals(LIBRARY + ".sha256")) digest = new String(core.readAllBytes()).strip();
      }
      if (library == null || digest == null) throw new IOException("The Metal library is missing.");
      var file = Files.createTempFile("metalpearl", ".check");
      try {
        Files.write(file, library);
        if (!Store.sha256(file).equals(digest)) throw new IOException("The Metal library is damaged.");
      } finally {
        Files.deleteIfExists(file);
      }
    }
    return "MetalPearl keeper " + release.version();
  }

  /** Has a new version check itself in a process of its own before it may replace this one. */
  static void rehearse(Path jar, Release release) throws IOException {
    var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    var process = new ProcessBuilder(java, "-cp", jar.toAbsolutePath().toString(), Helper.class.getName(), "--check")
        .redirectErrorStream(true).start();
    try {
      process.getOutputStream().close();
      if (!process.waitFor(30, TimeUnit.SECONDS)) throw new IOException("Its self-check took too long.");
      var said = new String(process.getInputStream().readAllBytes()).strip();
      if (process.exitValue() != 0 || !said.lines().toList().contains("MetalPearl keeper " + release.version()))
        throw new IOException("Its self-check failed: " + said.lines().findFirst().orElse("no answer"));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted", e);
    } finally {
      process.destroyForcibly();
    }
  }
}
