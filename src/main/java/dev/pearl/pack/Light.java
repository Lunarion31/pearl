package dev.pearl.pack;

import java.util.*;
import java.util.regex.Pattern;

/**
 * How a pack wants its shadow map, from constants in its shaders.
 *
 * @param distance how far shadows reach to each side of the camera, in blocks
 * @param drawn how far from the camera terrain gets into the map, in blocks, along each axis of the
 *     world
 * @param voxels how far from the camera a pack may want everything in the map, seen or not
 * @param interval the step in blocks in which the map follows the camera
 * @param sunPath how far the sun's path leans, in degrees
 * @param sharp the shadow textures to read without smoothing
 * @param smaller the shadow textures that need smaller copies of themselves
 */
record Light(
    int resolution,
    float distance,
    float drawn,
    float voxels,
    float interval,
    float sunPath,
    Set<String> sharp,
    Set<String> smaller) {
  static final float NEAR = 0.05f;
  static final float FAR = 256;

  /** How far behind the camera the sun looks from. */
  static final float BACK = 100;

  private static final int LARGEST = 16384;
  private static final Pattern SMALLER =
      Pattern.compile("generateShadow(Color)?Mipmap|shadow(tex|[cC]olor|)([0-7])?Mipmap");

  static Light of(Map<String, String> settings, List<String> notes) {
    float resolution = number(settings, "shadowMapResolution", 1024, 1, LARGEST, notes);
    float distance = number(settings, "shadowDistance", 160, 1, 4096, notes);
    // Nothing or a negative number means no limit.
    float share = number(settings, "shadowDistanceRenderMul", -1, -1, 1024, notes);
    float drawn = share > 0 ? distance * share : Float.POSITIVE_INFINITY;
    float voxels = number(settings, "voxelDistance", distance, 0, 4096, notes);
    float interval = number(settings, "shadowIntervalSize", 2, 0, 1024, notes);
    float sunPath = number(settings, "sunPathRotation", 0, -90, 90, notes);
    number(settings, "ambientOcclusionLevel", 1, 0, 1, notes);
    return new Light(
        (int) resolution, distance, drawn, voxels, interval, sunPath, sharp(settings), smaller(settings));
  }

  /** The shadow textures a pack wants to read without smoothing. */
  static Set<String> sharp(Map<String, String> settings) {
    var sharp = new TreeSet<String>();
    for (var kind : List.of("shadowtex", "shadowcolor"))
      for (int i = 0; i < (kind.equals("shadowtex") ? 2 : Pack.SHADOW_COLORS); i++)
        for (var name :
            List.of(
                kind + i + "Nearest",
                kind + "Nearest",
                kind + i + "MinMagNearest",
                kind.equals("shadowtex") ? "shadow" + i + "MinMagNearest" : ""))
          if ("true".equals(settings.get(name))) sharp.add(kind + i);
    return sharp;
  }

  /** The shadow textures a pack wants to read in smaller sizes too. */
  static Set<String> smaller(Map<String, String> settings) {
    var smaller = new TreeSet<String>();
    settings.forEach(
        (name, value) -> {
          if (!value.equals("true")) return;
          var named = SMALLER.matcher(name);
          if (!named.matches()) return;
          boolean color = named.group(1) != null || "color".equalsIgnoreCase(named.group(2));
          var kind = color ? "shadowcolor" : "shadowtex";
          // Without a number it means all of them.
          for (int i = 0; i < (color ? Pack.SHADOW_COLORS : 2); i++)
            if (named.group(3) == null || named.group(3).equals("" + i)) smaller.add(kind + i);
        });
    return smaller;
  }

  /** How strongly the corners of blocks darken. */
  static float corners(Map<String, String> settings) {
    return number(settings, "ambientOcclusionLevel", 1, 0, 1, new ArrayList<>());
  }

  static float number(
      Map<String, String> settings,
      String name,
      float usual,
      float least,
      float most,
      List<String> notes) {
    var text = settings.get(name);
    if (text == null) return usual;
    var plain = text.replaceAll("[()\\s]|[fF]$", "");
    if (plain.matches("[-+]?(\\d+\\.?\\d*|\\.\\d+)")) {
      float value = Float.parseFloat(plain);
      if (value >= least && value <= most) return value;
    }
    notes.add(name + " cannot be " + text + ", so it stays at " + usual);
    return usual;
  }
}
