package dev.metalpearl.keeper;

import java.util.*;

/** One version of MetalPearl and what it runs with. */
record Release(
    String version, List<String> minecraft, String loader, int java, long size, String sha256, String file) {

  /** What the game was last started with. */
  record Game(String minecraft, String loader, int java) {}

  /** Says in one sentence why this version cannot run, or nothing if it can. */
  Optional<String> misfit(Game game) {
    if (!minecraft.contains(game.minecraft))
      return Optional.of(
          "It is made for Minecraft " + String.join(", ", minecraft) + ", and this is Minecraft " + game.minecraft + ".");
    if (compare(game.loader, loader) < 0)
      return Optional.of("It needs Fabric Loader " + loader + " or newer, and this is " + game.loader + ".");
    if (game.java < java)
      return Optional.of("It needs Java " + java + " or newer, and this is Java " + game.java + ".");
    return Optional.empty();
  }

  static Release read(Properties from) {
    return of(
        from.getProperty("version", ""),
        from.getProperty("minecraft", ""),
        from.getProperty("loader", ""),
        from.getProperty("java", "0"),
        from.getProperty("size", "0"),
        from.getProperty("sha256", ""),
        from.getProperty("file", ""));
  }

  static Release of(
      String version, String minecraft, String loader, String java, String size, String sha256, String file) {
    // The version ends up in file names, so nothing else may be in it.
    if (!version.matches("[0-9]+(\\.[0-9]+){1,3}(-[A-Za-z0-9.]+)?") || minecraft.isBlank())
      throw new IllegalArgumentException("Not a release: " + version);
    return new Release(
        version, List.of(minecraft.split(",")), loader, Integer.parseInt(java), Long.parseLong(size), sha256, file);
  }

  /** Compares versions number by number. 1.0-beta comes before 1.0. */
  static int compare(String a, String b) {
    var x = a.split("\\+")[0].split("-", 2);
    var y = b.split("\\+")[0].split("-", 2);
    var m = x[0].split("\\.");
    var n = y[0].split("\\.");
    for (int i = 0; i < Math.max(m.length, n.length); i++) {
      int c = Long.compare(number(m, i), number(n, i));
      if (c != 0) return c;
    }
    if (x.length != y.length) return x.length > y.length ? -1 : 1;
    return x.length == 1 ? 0 : x[1].compareTo(y[1]);
  }

  private static long number(String[] parts, int i) {
    if (i >= parts.length) return 0;
    try {
      return Long.parseLong(parts[i]);
    } catch (NumberFormatException e) {
      return 0;
    }
  }
}
