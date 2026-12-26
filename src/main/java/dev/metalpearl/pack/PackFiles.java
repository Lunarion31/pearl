package dev.metalpearl.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Reads a shader pack folder or zip without ever leaving its shaders folder. */
final class PackFiles implements AutoCloseable {
  private static final long MAX_TEXT = 4 << 20;
  private static final long MAX_PICTURE = 64 << 20;

  final String name;
  private final FileSystem zip;
  private final Path root;

  private PackFiles(String name, FileSystem zip, Path root) {
    this.name = name;
    this.zip = zip;
    this.root = root;
  }

  static PackFiles open(Path shaderpacks, String name) throws PackException {
    Path pack;
    try {
      pack = shaderpacks.resolve(name).normalize();
    } catch (InvalidPathException e) {
      throw new PackException("\"" + name + "\" is not a valid pack name");
    }
    if (name.isBlank() || !shaderpacks.normalize().equals(pack.getParent()))
      throw new PackException("\"" + name + "\" is not the name of a pack in shaderpacks");
    if (!Files.exists(pack)) throw new PackException("There is no " + name + " in shaderpacks");
    FileSystem zip = null;
    try {
      if (!Files.isDirectory(pack)) zip = FileSystems.newFileSystem(pack);
      var top = zip == null ? pack : zip.getPath("/");
      return new PackFiles(name, zip, shaders(top, name).toRealPath());
    } catch (IOException | ProviderNotFoundException | PackException e) {
      if (zip != null) closeQuietly(zip);
      if (e instanceof PackException known) throw known;
      throw new PackException(name + " cannot be opened as a folder or zip", e);
    }
  }

  // Zips often wrap everything in one extra folder.
  private static Path shaders(Path top, String name) throws IOException, PackException {
    if (Files.isDirectory(top.resolve("shaders"))) return top.resolve("shaders");
    try (var children = Files.newDirectoryStream(top)) {
      for (var child : children)
        if (Files.isDirectory(child.resolve("shaders"))) return child.resolve("shaders");
    }
    throw new PackException(name + " has no shaders folder");
  }

  /** Returns a file by its path below shaders, or null when the pack does not have it. */
  String read(String path) throws PackException {
    var bytes = bytes(path, MAX_TEXT);
    return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
  }

  /** The same for a file that is not text. */
  byte[] bytes(String path) throws PackException {
    return bytes(path, MAX_PICTURE);
  }

  private byte[] bytes(String path, long most) throws PackException {
    var file = root.resolve(path.replaceFirst("^/+", "")).normalize();
    if (!file.startsWith(root)) throw new PackException(path + " points outside the pack");
    try {
      if (!Files.isRegularFile(file)) return null;
      // A link inside a folder pack could still lead elsewhere.
      if (!file.toRealPath().startsWith(root))
        throw new PackException(path + " points outside the pack");
      if (Files.size(file) > most)
        throw new PackException(path + " is larger than " + (most >> 20) + " MiB");
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new PackException("Cannot read " + path, e);
    }
  }

  /** Lists what is directly inside a folder below shaders, or returns null if there is none. */
  List<String> list(String folder) throws PackException {
    var at = root.resolve(folder.replaceFirst("^/+", "")).normalize();
    if (!at.startsWith(root)) throw new PackException(folder + " points outside the pack");
    if (!Files.isDirectory(at)) return null;
    try (var files = Files.list(at)) {
      if (!at.toRealPath().startsWith(root))
        throw new PackException(folder + " points outside the pack");
      return files.map(f -> f.getFileName().toString().replaceFirst("/$", "")).sorted().toList();
    } catch (IOException e) {
      throw new PackException("Cannot list " + name, e);
    }
  }

  /** The shaders folder itself, as "", and every folder directly inside it. */
  List<String> folders() throws PackException {
    var out = new ArrayList<>(List.of(""));
    for (var name : list("")) if (Files.isDirectory(root.resolve(name))) out.add(name);
    return out;
  }

  private static void closeQuietly(FileSystem zip) {
    try {
      zip.close();
    } catch (IOException ignored) {
      // Read-only access has nothing to lose here.
    }
  }

  @Override
  public void close() {
    if (zip != null) closeQuietly(zip);
  }
}
