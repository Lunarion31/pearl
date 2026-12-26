package dev.metalpearl.pack;

import java.nio.file.Path;
import java.util.*;

/** Finds the folder with a pack's shaders for one dimension. */
final class Worlds {
  static final String OVERWORLD = "minecraft:overworld";

  /** The game's own dimensions. */
  static final List<String> KNOWN = List.of(OVERWORLD, "minecraft:the_nether", "minecraft:the_end");

  private Worlds() {}

  static String folder(Path shaderpacks, String pack, String dimension) throws PackException {
    try (var files = PackFiles.open(shaderpacks, pack)) {
      return folder(files, dimension);
    }
  }

  /**
   * Returns the folder below shaders, "" for shaders itself, or null when the pack leaves this
   * dimension to the game. A dimension's folder stands alone and never borrows from shaders.
   */
  static String folder(PackFiles files, String dimension) throws PackException {
    var listed = PropertiesFile.read(files, "dimension.properties", Pack.MACROS);
    var folder = listed == null ? numbered(files, dimension) : named(listed, dimension);
    var programs = files.list(folder);
    if (programs == null)
      throw new PackException("/dimension.properties names " + folder + ", which is not there");
    if (programs.stream().anyMatch(f -> f.matches(".+\\.[fvc]sh"))) return folder;
    // Without any dimension folders the pack is simply broken, and loading it says how.
    return folder.isEmpty() && files.folders().stream().noneMatch(f -> f.matches("world-?\\d+"))
            && listed == null
        ? folder
        : null;
  }

  private static String numbered(PackFiles files, String dimension) throws PackException {
    var folder =
        switch (dimension) {
          case "minecraft:the_nether" -> "world-1";
          case "minecraft:the_end" -> "world1";
          // Other mods' dimensions count as the Overworld.
          default -> "world0";
        };
    return files.list(folder) == null ? "" : folder;
  }

  private static String named(Map<String, String> listed, String dimension) {
    var other = "";
    for (var line : listed.entrySet()) {
      if (!line.getKey().startsWith("dimension.")) continue;
      var folder = line.getKey().substring(10);
      for (var name : line.getValue().split("\\s+")) {
        if (name.equals("*")) other = folder;
        else if ((name.contains(":") ? name : "minecraft:" + name).equals(dimension)) return folder;
      }
    }
    return other;
  }
}
