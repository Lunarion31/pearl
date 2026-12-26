package dev.metalpearl.keeper;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipFile;

/**
 * Everything the keeper has on disk, all of it in the game directory's metalpearl folder.
 *
 * <p>The JAR in the mods folder is only ever replaced by renaming a finished, checked copy over it.
 * Whenever the Mac loses power, that name holds either the old version or the new one.
 */
final class Store implements Closeable {
  static final String INFO = "metalpearl-keeper/release.properties";
  private static final int KEPT_VERSIONS = 3;

  final Path dir;
  final Properties state = new Properties();
  private FileChannel lockFile;

  Store(Path dir) throws IOException {
    this.dir = dir;
    Files.createDirectories(versions());
    var file = dir.resolve("keeper-state.txt");
    if (Files.exists(file))
      try (var in = Files.newBufferedReader(file)) {
        state.load(in);
      } catch (IOException | IllegalArgumentException e) {
        // Without it only the memory of a running trial is lost.
        log("The keeper's state was unreadable and starts afresh: " + e);
        state.clear();
      }
  }

  Path versions() {
    return dir.resolve("versions");
  }

  /** False if another game or helper window is using this folder. The lock lasts until close. */
  boolean lock() throws IOException {
    if (lockFile != null) return true;
    var file = FileChannel.open(dir.resolve("keeper.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    try {
      if (file.tryLock() != null) {
        lockFile = file;
        return true;
      }
    } catch (OverlappingFileLockException e) {
      // Another keeper in this process.
    }
    file.close();
    return false;
  }

  @Override
  public void close() throws IOException {
    if (lockFile != null) lockFile.close();
    lockFile = null;
  }

  String get(String key) {
    return state.getProperty(key, "");
  }

  /** Changes these values together. An empty one is forgotten. */
  synchronized void set(String... pairs) throws IOException {
    for (int i = 0; i < pairs.length; i += 2)
      if (pairs[i + 1].isEmpty()) state.remove(pairs[i]);
      else state.setProperty(pairs[i], pairs[i + 1]);
    var text = new StringWriter();
    state.store(text, "What MetalPearl's keeper remembers. Deleting this file is safe.");
    var part = Files.createTempFile(dir, "state", ".tmp");
    try {
      write(part, text.toString().getBytes(StandardCharsets.UTF_8));
      Files.move(part, dir.resolve("keeper-state.txt"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(part);
    }
  }

  Set<String> failed() {
    var all = new LinkedHashSet<>(List.of(get("failed").split(",")));
    all.remove("");
    return all;
  }

  /** Reads what a MetalPearl JAR says about itself. */
  static Release describe(Path jar) throws IOException {
    try (var zip = new ZipFile(jar.toFile())) {
      var entry = zip.getEntry(INFO);
      if (entry == null) throw new IOException(jar.getFileName() + " is not a MetalPearl with a keeper.");
      var info = new Properties();
      try (var in = zip.getInputStream(entry)) {
        info.load(in);
      }
      info.setProperty("size", Long.toString(Files.size(jar)));
      info.setProperty("sha256", sha256(jar));
      info.setProperty("file", jar.getFileName().toString());
      return Release.read(info);
    } catch (RuntimeException e) {
      throw new IOException(jar.getFileName() + " has a damaged description.", e);
    }
  }

  /** The versions kept here that can be read, newest first. */
  List<Release> kept() throws IOException {
    var all = new ArrayList<Release>();
    try (var files = Files.newDirectoryStream(versions(), "metalpearl-*.jar")) {
      for (var file : files)
        try {
          all.add(describe(file));
        } catch (IOException e) {
          log("Left out a kept version: " + e.getMessage());
        }
    }
    all.sort((a, b) -> Release.compare(b.version(), a.version()));
    return all;
  }

  Path place(Release release) {
    return versions().resolve("metalpearl-" + release.version() + ".jar");
  }

  /** Keeps a copy of this JAR, unless there is one already. */
  void keep(Path jar, Release release) throws IOException {
    var to = place(release);
    if (Files.exists(to) && sha256(to).equals(release.sha256())) return;
    copy(jar, to, release.sha256());
  }

  /**
   * Puts a version in the place of the one in the mods folder and returns where it is now. The name
   * follows the version where it held the old one.
   */
  Path replace(Path jar, String oldVersion, Path by, Release release) throws IOException {
    checkReplaceable(jar);
    copy(by, jar, release.sha256());
    var name = jar.getFileName().toString();
    var better = jar.resolveSibling(name.replace(oldVersion, release.version()));
    if (better.equals(jar) || Files.exists(better)) return jar;
    try {
      return Files.move(jar, better, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      log("The new version keeps the old file name: " + e);
      return jar;
    }
  }

  static void checkReplaceable(Path jar) throws IOException {
    if (!Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS))
      throw new IOException(jar.getFileName() + " is a link or not a file. Replace it by hand.");
    if (!Files.isWritable(jar.toAbsolutePath().getParent()))
      throw new IOException("The folder of " + jar.getFileName() + " cannot be changed.");
  }

  /** Copies beside the target first, and renames only what has reached the disk and is right. */
  private static void copy(Path from, Path to, String sha256) throws IOException {
    var part = to.resolveSibling(".metalpearl-" + ProcessHandle.current().pid() + ".tmp");
    try {
      write(part, Files.readAllBytes(from));
      if (!sha256(part).equals(sha256)) throw new IOException(from.getFileName() + " is damaged.");
      Files.move(part, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(part);
    }
  }

  private static void write(Path file, byte[] bytes) throws IOException {
    try (var out = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
      var rest = java.nio.ByteBuffer.wrap(bytes);
      while (rest.hasRemaining()) out.write(rest);
      out.force(true);
    }
  }

  /** Removes unfinished copies of ours, and old versions beyond the newest few. */
  void tidy(Path mods, List<String> wanted) throws IOException {
    for (var folder : List.of(mods, versions()))
      try (var files = Files.newDirectoryStream(folder, ".metalpearl-*.tmp")) {
        for (var file : files) Files.deleteIfExists(file);
      }
    int left = KEPT_VERSIONS;
    for (var release : kept())
      if (!wanted.contains(release.sha256()) && --left < 0) Files.deleteIfExists(versions().resolve(release.file()));
  }

  static String sha256(Path file) throws IOException {
    try (var in = Files.newInputStream(file)) {
      var digest = MessageDigest.getInstance("SHA-256");
      var buffer = new byte[1 << 16];
      for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  void log(String text) {
    System.out.println("[MetalPearl keeper] " + text);
    try {
      var file = dir.resolve("keeper.log");
      if (Files.exists(file) && Files.size(file) > 1 << 18) Files.delete(file);
      Files.writeString(
          file,
          java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS) + " " + text.replaceAll("\\s+", " ") + "\n",
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    } catch (IOException e) {
      // The log is only a record.
    }
  }
}
