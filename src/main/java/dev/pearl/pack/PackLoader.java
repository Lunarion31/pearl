package dev.pearl.pack;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;

/**
 * Watches the chosen pack and compiles it off the render thread, for the dimension the player is
 * in. A half-copied pack settles first, because a change only counts once two looks in a row agree.
 */
final class PackLoader {
  /** Patterns go deep in long shaders. */
  static final long STACK = 16 << 20;

  /**
   * A finished load. No pack and no error means nothing to draw with: the player switched packs
   * off, or this pack leaves the dimension to the game.
   *
   * @param made what the renderer needs not make again
   * @param begun when, in nanoseconds
   */
  record Result(String name, Pack pack, String error, Rehearsal.Made made, long begun) {
    Result(String name, Pack pack, String error) {
      this(name, pack, error, Rehearsal.Made.NOTHING, 0);
    }
  }

  /** Has Metal compile a pack ahead of time. Tests go without. */
  interface Ahead {
    /**
     * Returns null if it was stopped.
     *
     * @param hurry whether the player is waiting
     * @param wanted turns false when the player wants something else
     */
    Rehearsal.Made compile(Pack pack, boolean hurry, BooleanSupplier wanted, IntConsumer percent);
  }

  private static final String SETTINGS =
      """
      # The shader pack to use: the name of a folder or zip in shaderpacks. Leave empty for none.
      # Changes to this file or the pack apply while the game runs. The pack's own options go into
      # a file next to the pack, named like it with .txt at the end: OPTION=value or profile=NAME.
      shaderPack=
      """;

  private final Path settings;
  private final Path shaderpacks;
  private final AtomicReference<Result> ready = new AtomicReference<>();
  private volatile String dimension = Worlds.OVERWORLD;
  private String previous = "";
  // What the results below were made from.
  private String loaded = "";
  private final Map<String, Result> results = new HashMap<>();
  private String folder = "";
  private final Ahead ahead;
  private volatile String loading;
  private volatile int percent;
  private volatile boolean calm;

  /** Every pack in shaderpacks, by name. */
  static List<String> packs(Path game) {
    try (var files = Files.list(game.resolve("shaderpacks"))) {
      return files
          .filter(f -> Files.isDirectory(f) ? shaders(f) : f.toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
          .map(f -> f.getFileName().toString())
          .sorted(String.CASE_INSENSITIVE_ORDER)
          .toList();
    } catch (IOException | UncheckedIOException e) {
      return List.of();
    }
  }

  // A folder may hold the pack in another one, as zips often do.
  private static boolean shaders(Path folder) {
    if (Files.isDirectory(folder.resolve("shaders"))) return true;
    try (var inside = Files.list(folder)) {
      return inside.anyMatch(f -> Files.isDirectory(f.resolve("shaders")));
    } catch (IOException | UncheckedIOException e) {
      return false;
    }
  }

  /** The pack the player chose, or an empty text. */
  static String chosen(Path game) {
    try {
      return selected(game.resolve("config/pearl.properties"));
    } catch (IOException e) {
      return "";
    }
  }

  /** Has this pack used from now on, or none. */
  static void choose(Path game, String name) throws IOException {
    var file = game.resolve("config/pearl.properties");
    var lines =
        new ArrayList<>(Files.exists(file) ? Files.readAllLines(file) : SETTINGS.lines().toList());
    var line = "shaderPack=" + name.replace("\\", "\\\\");
    boolean found = false;
    for (int i = 0; i < lines.size(); i++)
      if (lines.get(i).matches("\\s*shaderPack\\s*[=:].*")) {
        lines.set(i, line);
        found = true;
      }
    if (!found) lines.add(line);
    Files.createDirectories(file.getParent());
    Menu.replace(file, lines);
  }

  PackLoader(Path game) {
    this(game, (pack, hurry, wanted, percent) -> Rehearsal.Made.NOTHING);
  }

  PackLoader(Path game, Ahead ahead) {
    this.ahead = ahead;
    settings = game.resolve("config/pearl.properties");
    shaderpacks = game.resolve("shaderpacks");
  }

  void start() {
    Thread.ofPlatform()
        .daemon()
        .stackSize(STACK)
        .name("Pearl shader packs")
        .start(this::watch);
  }

  /** Returns a finished load once. */
  Result take() {
    return ready.getAndSet(null);
  }

  /** The pack being compiled right now, or null. */
  String loading() {
    return loading;
  }

  /** How much of it is done. */
  int percent() {
    return percent;
  }

  /** The pack is on. Its other dimensions can be compiled in peace. */
  void on() {
    calm = true;
  }

  /** The player is in this dimension now. */
  void enter(String dimension) {
    if (dimension.equals(this.dimension)) return;
    this.dimension = dimension;
    synchronized (this) {
      notifyAll();
    }
  }

  private void watch() {
    try {
      if (!Files.exists(settings)) {
        Files.createDirectories(settings.getParent());
        Files.writeString(settings, SETTINGS);
      }
      Files.createDirectories(shaderpacks);
    } catch (IOException e) {
      System.out.println("Pearl: cannot create " + settings + ": " + e);
    }
    while (true) {
      poll();
      idle();
      try {
        synchronized (this) {
          wait(500);
        }
      } catch (InterruptedException e) {
        return;
      }
    }
  }

  void poll() {
    var name = "";
    var state = "";
    try {
      name = selected();
      state = name.isEmpty() ? "" : name + "\n" + fingerprint(name);
    } catch (IOException | RuntimeException | Error e) {
      // The pack may be mid-copy. A lasting problem gives the same text twice and is reported.
      state = name + "\n" + e;
    }
    boolean settled = state.equals(previous);
    previous = state;
    if (!settled) return;
    boolean same = state.equals(loaded);
    if (!same) results.clear();
    loaded = state;
    var here = dimension;
    var folder = name.isEmpty() ? "" : folder(name, here);
    if (same && folder.equals(this.folder)) return;
    this.folder = folder;
    long begun = System.nanoTime();
    calm = false;
    percent = 0;
    if (!name.isEmpty()) loading = name;
    // Going back and forth through a portal should not compile everything again.
    var result = results.get(folder);
    if (result == null) results.put(folder, result = load(name, here));
    var made =
        result.pack == null
            ? result.made
            : ahead.compile(result.pack, true, wanted(name, here), p -> percent = p);
    if (made == null) {
      // Something else is wanted by now, so the next look starts over.
      this.folder = "?stopped";
    } else {
      var old = ready.getAndSet(new Result(name, result.pack, result.error, made, begun));
      if (old != null) old.made.close();
    }
    loading = null;
  }

  private BooleanSupplier wanted(String name, String here) {
    return () -> {
      try {
        return here.equals(dimension) && name.equals(selected());
      } catch (IOException e) {
        return true;
      }
    };
  }

  /**
   * Metal takes long for shaders it has never seen, so it gets to see those behind the portals
   * before the player goes there.
   */
  void idle() {
    if (!calm) return;
    calm = false;
    var name = loaded.lines().findFirst().orElse("");
    var wanted = wanted(name, dimension);
    for (var place : Worlds.KNOWN) {
      if (!wanted.getAsBoolean()) return;
      var folder = folder(name, place);
      if (results.containsKey(folder)) continue;
      long begun = System.nanoTime();
      var result = load(name, place);
      if (result.pack != null) {
        var made = ahead.compile(result.pack, false, wanted, p -> {});
        if (made == null) return;
        made.close();
        // The game's log only takes whole lines.
        System.out.println(
            String.format(
                Locale.ROOT,
                "Pearl: Shader pack %s compiled for %s in %.1f s, in the background",
                name,
                place,
                (System.nanoTime() - begun) / 1e9));
      }
      results.put(folder, result);
    }
  }

  /** What tells the shaders of one dimension from another's. Problems show up again on loading. */
  private String folder(String name, String dimension) {
    try {
      return Objects.requireNonNullElse(Worlds.folder(shaderpacks, name, dimension), "?none");
    } catch (PackException | RuntimeException | Error e) {
      return "?broken";
    }
  }

  private Result load(String name, String dimension) {
    if (name.isEmpty()) return new Result(name, null, null);
    try {
      return new Result(name, Pack.load(shaderpacks, name, dimension), null);
    } catch (PackException e) {
      return new Result(name, null, e.getMessage());
    } catch (RuntimeException | Error e) {
      // A strange pack must never take the watcher down with it, not even by running out of memory.
      // Nobody expected this, so the log says where it happened. A full trace can be 1000 lines.
      System.out.println("Pearl: " + e);
      Arrays.stream(e.getStackTrace()).limit(20).forEach(at -> System.out.println("  at " + at));
      return new Result(name, null, "Unexpected problem: " + e);
    }
  }

  private String selected() throws IOException {
    return selected(settings);
  }

  private static String selected(Path settings) throws IOException {
    if (!Files.exists(settings)) return "";
    var properties = new Properties();
    try (Reader in = Files.newBufferedReader(settings)) {
      properties.load(in);
    } catch (IllegalArgumentException e) {
      throw new IOException(e);
    }
    return properties.getProperty("shaderPack", "").strip();
  }

  private String fingerprint(String name) throws IOException {
    var pack = shaderpacks.resolve(name).normalize();
    if (!shaderpacks.normalize().equals(pack.getParent()) || !Files.exists(pack)) return "missing";
    var out = new StringBuilder();
    try (var files = Files.walk(pack)) {
      for (var file : files.sorted().toList()) fingerprint(file, out);
    }
    fingerprint(Pack.choices(shaderpacks, name), out);
    return out.toString();
  }

  private static void fingerprint(Path file, StringBuilder out) throws IOException {
    if (Files.isRegularFile(file))
      out.append(file).append(' ').append(Files.size(file)).append(' ')
          .append(Files.getLastModifiedTime(file).toMillis()).append('\n');
  }
}
