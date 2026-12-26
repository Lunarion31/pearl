package dev.metalpearl;

import com.mojang.renderpearl.api.device.BackendCreationException;
import java.io.*;
import java.lang.reflect.Modifier;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.*;

/**
 * Verifies what a launch loads, repairs the extracted library, and journals how far each launch got.
 * Everything stays in the game directory's metalpearl folder. Nothing is sent anywhere.
 */
final class Startup {
  enum Stage {
    STARTED,
    LIBRARY_LOADED,
    DEVICE_CREATED,
    FIRST_FRAME,
    STABLE,
    CLOSED,
    REPAIRED,
    FAILED,
    STOPPED
  }

  /** Must match ABI in native/src/lib.rs. Raise both when a command changes shape. */
  static final int ABI = 12;

  static final int MAX_FAILED_LAUNCHES = 3;
  private static final int KEPT_LINES = 200;
  private static final long STABLE_NANOS = 60_000_000_000L;
  private static final String LIBRARY = "libmetalpearl.dylib";
  private static final List<String> RENDERERS =
      List.of(
          "iris", "immediatelyfast", "vulkanmod", "nvidium", "canvas", "distanthorizons");
  private static final Logger LOG = LoggerFactory.getLogger("MetalPearl");
  private static Startup current;

  private final Path dir;
  private final String run = Long.toString(System.currentTimeMillis(), 36);
  private long firstFrame;
  private boolean stable;

  Startup(Path dir) {
    this.dir = dir;
  }

  static void load() throws BackendCreationException {
    current = new Startup(FabricLoader.getInstance().getGameDir().resolve("metalpearl"));
    current.start();
  }

  static void reached(Stage stage) {
    if (current != null) current.record(stage, "");
  }

  static BackendCreationException failed(Stage reaching, Throwable cause) {
    if (current != null) current.record(Stage.FAILED, "before " + reaching + ": " + cause);
    var error = failure("MetalPearl failed before " + reaching + ": " + cause.getMessage());
    error.initCause(cause);
    return error;
  }

  static void presented() {
    if (current != null && !current.stable) current.frame(System.nanoTime());
  }

  private void frame(long now) {
    if (firstFrame == 0) {
      firstFrame = now;
      record(Stage.FIRST_FRAME, "");
    } else if (now - firstFrame > STABLE_NANOS) {
      stable = true;
      record(Stage.STABLE, "");
    }
  }

  private void start() throws BackendCreationException {
    if (!System.getProperty("os.name").contains("Mac")
        || !"aarch64".equals(System.getProperty("os.arch")))
      throw failure("MetalPearl requires Apple Silicon and an ARM64 Java runtime.");
    byte[] library = resource(LIBRARY);
    String digest = new String(resource("libmetalpearl.sha256")).trim();
    begin(digest);
    try {
      var missing = unimplemented(Metal.class, Encoder.class, Metal.Buffer.class);
      if (!missing.isEmpty())
        throw failure("This Minecraft version changed its rendering interface: " + missing);
      System.load(library(library, digest).toAbsolutePath().toString());
      String[] device = Metal.describe().split("\\|", 2);
      if (Integer.parseInt(device[0]) != ABI)
        throw failure(
            "The native library speaks version " + device[0] + ", this mod speaks " + ABI + ".");
      report(digest, device[1]);
    } catch (BackendCreationException e) {
      record(Stage.FAILED, e.getMessage());
      throw e;
    } catch (LinkageError | IOException e) {
      throw failed(Stage.LIBRARY_LOADED, e);
    }
    record(Stage.LIBRARY_LOADED, "");
  }

  /** Opens this launch's journal entry, or stops a run of launches that all failed early. */
  void begin(String digest) throws BackendCreationException {
    var lines = journal();
    String id = digest.substring(0, 12);
    int failed = failedLaunches(lines, id);
    String last = lines.isEmpty() ? "" : lines.getLast();
    if (failed == 0 && !last.isEmpty() && !last.matches(".* (CLOSED|STOPPED)\\b.*"))
      LOG.warn("The previous session did not close cleanly. Last step: {}", last);
    record(Stage.STARTED, id);
    if (failed < MAX_FAILED_LAUNCHES) return;
    record(Stage.STOPPED, failed + " failed launches");
    throw failure(
        "MetalPearl stopped after "
            + failed
            + " launches that ended before the first frame. Last step: "
            + last
            + "\nDetails are in the metalpearl folder of your game directory. The next launch will"
            + " try Metal again. To play with Minecraft's own renderer instead, add the Java"
            + " argument -Dmetalpearl.safeMode=true.");
  }

  /** Counts the latest launches of this library that ended before showing a frame. */
  static int failedLaunches(List<String> lines, String id) {
    int failed = 0;
    boolean open = false;
    for (var line : lines) {
      var part = line.split(" ", 4);
      if (part.length < 3) continue;
      if (part[2].equals(Stage.STARTED.name())) {
        if (open) failed++;
        if (part.length < 4 || !part[3].trim().equals(id)) {
          failed = 0;
          open = false;
        } else open = true;
      } else if (part[2].equals(Stage.FIRST_FRAME.name())
          || part[2].equals(Stage.CLOSED.name())
          || part[2].equals(Stage.STOPPED.name())) {
        failed = 0;
        open = false;
      }
    }
    return open ? failed + 1 : failed;
  }

  /** Returns a verified copy of the packaged library, replacing a damaged one. */
  Path library(byte[] packaged, String digest) throws IOException, BackendCreationException {
    if (!digest.equals(sha256(packaged)))
      throw failure("The MetalPearl JAR is damaged. Download it again.");
    var file = dir.resolve("native").resolve(digest.substring(0, 12)).resolve(LIBRARY);
    if (Files.exists(file)) {
      if (digest.equals(sha256(Files.readAllBytes(file)))) return file;
      record(Stage.REPAIRED, "replaced a damaged extracted library");
      LOG.warn("Replaced a damaged extracted library");
    }
    Files.createDirectories(file.getParent());
    var temporary = Files.createTempFile(file.getParent(), "extract", ".tmp");
    try {
      Files.write(temporary, packaged);
      Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(temporary);
    }
    if (!digest.equals(sha256(Files.readAllBytes(file))))
      throw failure("The extracted library does not match the JAR. Check the disk.");
    return file;
  }

  /** Lists interface methods these classes no longer implement. */
  static List<String> unimplemented(Class<?>... classes) {
    var out = new ArrayList<String>();
    for (var c : classes)
      for (var m : c.getMethods())
        if (Modifier.isAbstract(m.getModifiers()))
          out.add(m.getDeclaringClass().getSimpleName() + "." + m.getName());
    return out;
  }

  private void report(String digest, String device) throws IOException {
    var loader = FabricLoader.getInstance();
    var renderers = new ArrayList<String>();
    for (var id : RENDERERS) if (loader.isModLoaded(id)) renderers.add(id + " " + version(id));
    if (!renderers.isEmpty())
      LOG.warn("Untested alongside MetalPearl and may conflict: {}", renderers);
    var text =
        String.join(
            "\n",
            "MetalPearl " + version("metalpearl"),
            "Minecraft " + version("minecraft"),
            "Fabric Loader " + version("fabricloader"),
            "Java " + Runtime.version() + " " + System.getProperty("os.arch"),
            "macOS " + System.getProperty("os.version"),
            "GPU " + device,
            "Native ABI " + ABI,
            "Native library sha256 " + digest,
            "Other renderers " + (renderers.isEmpty() ? "none" : renderers),
            "");
    try {
      Files.writeString(dir.resolve("diagnostics.txt"), text);
    } catch (IOException e) {
      LOG.warn("Cannot write diagnostics", e);
    }
    LOG.info("Startup checks passed: {}", text.trim().replace("\n", ", "));
  }

  private static String version(String mod) {
    return FabricLoader.getInstance()
        .getModContainer(mod)
        .map(m -> m.getMetadata().getVersion().getFriendlyString())
        .orElse("unknown");
  }

  private List<String> journal() {
    try {
      return Files.readAllLines(dir.resolve("startup.log"));
    } catch (IOException e) {
      return List.of();
    }
  }

  /** The journal is only a record, so failing to write it never stops the game. */
  void record(Stage stage, String detail) {
    try {
      Files.createDirectories(dir);
      var file = dir.resolve("startup.log");
      var lines = stage == Stage.STARTED ? journal() : List.<String>of();
      if (lines.size() > KEPT_LINES)
        Files.write(file, lines.subList(lines.size() - KEPT_LINES / 2, lines.size()));
      var time = Instant.now().truncatedTo(ChronoUnit.SECONDS);
      var line = time + " " + run + " " + stage + " " + detail.replaceAll("\\s+", " ");
      Files.writeString(
          file,
          line.trim() + "\n",
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    } catch (IOException e) {
      LOG.warn("Cannot write the startup journal", e);
    }
  }

  private static byte[] resource(String name) throws BackendCreationException {
    try (var in = Startup.class.getResourceAsStream("/macos-arm64/" + name)) {
      if (in != null) return in.readAllBytes();
    } catch (IOException e) {
      LOG.error("Cannot read {}", name, e);
    }
    throw failure("The MetalPearl JAR is incomplete: " + name + " is missing.");
  }

  static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  private static BackendCreationException failure(String message) {
    return new BackendCreationException(message, BackendCreationException.Reason.PLATFORM_ERROR);
  }
}
