package dev.metalpearl.pack;

import com.mojang.renderpearl.api.GpuFormat;
import dev.metalpearl.Compute;
import java.util.*;

/**
 * An image a pack asks for by a line such as {@code image.name = ...} and fills as it likes, from
 * any of its programs. Colored lights spread through one that maps the blocks around the camera.
 *
 * @param slot where all programs find it, see {@link #OWN}
 * @param sampler the name to read it by, or null
 * @param clear whether every frame starts with an empty image
 * @param width in texels, or in screens if it is relative
 * @param depth 0 for a flat one
 */
record Store(
    String name,
    int slot,
    String sampler,
    GpuFormat format,
    boolean clear,
    boolean relative,
    float width,
    float height,
    int depth) {
  /** What the documentation allows. */
  static final int MOST = 16;

  /**
   * Images are bound without a sampler, far above the textures a program reads. First the pack's
   * own, then its color buffers, then the colors of the shadow map. Programs that only read the
   * pack's own find them at {@link Compute#SMOOTH} or {@link Compute#SHARP}.
   */
  static final int OWN = 32, COLORS = OWN + MOST, SHADOWS = COLORS + Pack.BUFFERS;

  /** Where programs find color buffers that they read when they are out of samplers. */
  static final int READ = Compute.SMOOTH + MOST;

  /** The same for depth, which nothing blends. */
  static final int DEPTHS = Compute.SHARP + MOST;

  /** The same for the colors of the shadow map, unless the pack wants them hard. */
  static final int SHADOW_READ = Compute.MORE;

  private static final List<String> DEPTH_NAMES =
      List.of("depthtex0", "depthtex1", "depthtex2", "shadowtex0", "shadowtex1");

  private static final int LARGEST = 16384, LARGEST_VOLUME = 2048;

  /** Reads the value of such a line. Returns null if it makes no sense. */
  static Store of(String name, int slot, String value) {
    var words = value.strip().split("\\s+");
    if (words.length < 8 || words.length > 9) return null;
    // Here the names come in any case.
    var format = Formats.of(words[2].toUpperCase(Locale.ROOT));
    if (format == null || !words[4].matches("true|false") || !words[5].matches("true|false"))
      return null;
    boolean relative = words[5].equals("true");
    int largest = words.length > 8 ? LARGEST_VOLUME : LARGEST;
    var sizes = new float[3];
    for (int i = 6; i < words.length; i++) {
      boolean screens = relative && i < 8;
      if (!words[i].matches(screens ? "\\d{1,2}(\\.\\d*)?|\\.\\d+" : "\\d{1,5}")) return null;
      sizes[i - 6] = Float.parseFloat(words[i]);
      if (sizes[i - 6] <= 0 || sizes[i - 6] > (screens ? 8 : largest)) return null;
    }
    return new Store(
        name,
        slot,
        words[0].equals("none") ? null : words[0],
        format,
        words[4].equals("true"),
        relative,
        sizes[0],
        sizes[1],
        (int) sizes[2]);
  }

  /** The letter GLSL puts before the names of its types: u, i or nothing. */
  String letter() {
    return Formats.letter(format);
  }

  /** What follows sampler or image in the name of the type. */
  String shape() {
    return depth > 0 ? "3D" : "2D";
  }

  int width(int screen) {
    return size(width, screen);
  }

  int height(int screen) {
    return size(height, screen);
  }

  private int size(float size, int screen) {
    return Math.clamp((int) (relative ? size * screen : size), 1, LARGEST);
  }

  /**
   * The slot of an image a shader names, or -1 if there is none.
   *
   * @param stores the pack's own
   * @param formats what kind of numbers the buffers hold
   */
  static int slot(Stage.Variable image, Collection<Store> stores, Formats formats) {
    if (!image.array().isEmpty()) return -1;
    for (var store : stores)
      if (store.name.equals(image.name()))
        return image.type().equals(store.letter() + "image" + store.shape()) ? store.slot : -1;
    var buffer = image.name().replaceFirst("^colorimg", "colortex").replaceFirst("^(shadowcolor)img", "$1");
    if (buffer.equals(image.name()) || !image.type().equals(formats.letter(buffer) + "image2D"))
      return -1;
    int shadow = Pack.shadowColor(buffer);
    return shadow >= 0 ? SHADOWS + shadow : Pack.buffer(buffer) < 0 ? -1 : COLORS + Pack.buffer(buffer);
  }

  /**
   * The slot of an image a shader reads through a sampler, or -1 if there is none. Metal has room
   * for 16 samplers, which packs with colored lights need for other things.
   */
  static int read(Stage.Variable sampler, Collection<Store> stores) {
    if (!sampler.array().isEmpty()) return -1;
    for (var store : stores)
      if (sampler.name().equals(store.sampler))
        return sampler.type().equals(store.letter() + "sampler" + store.shape())
            ? store.slot - OWN + (store.letter().isEmpty() ? Compute.SMOOTH : Compute.SHARP)
            : -1;
    return -1;
  }

  /** The place in the list of the pack's own images, or -1 if a slot is for something else. */
  static int own(int slot) {
    for (int first : new int[] {OWN, Compute.SMOOTH, Compute.SHARP})
      if (slot >= first && slot < first + MOST) return slot - first;
    return -1;
  }

  /** Whether a slot stands for a color of the shadow map, which is slot - SHADOWS then. */
  static boolean shadow(int slot) {
    return slot >= SHADOWS && slot < SHADOWS + Pack.SHADOW_COLORS;
  }

  /** Whether a program writes one of the color buffers at a slot, which is slot - COLORS then. */
  static boolean color(int slot) {
    return slot >= COLORS && slot < SHADOWS;
  }

  /** The slot to read a color or depth buffer at without a sampler, or -1. */
  static int read(String sampler, Formats formats) {
    int depth = DEPTH_NAMES.indexOf(sampler);
    if (depth >= 0) return DEPTHS + depth;
    int shadow = Pack.shadowColor(sampler);
    if (shadow >= 0)
      return sampler.indexOf(' ') < 0 && formats.smooth(shadow) ? SHADOW_READ + shadow : -1;
    // Whole numbers would need the sharp ones, and those have no room.
    return sampler.indexOf(' ') < 0 && Pack.buffer(sampler) >= 0
        ? READ + Pack.buffer(sampler)
        : -1;
  }

  /** What a program reads at such a slot, or null if a slot is for something else. */
  static String name(int slot) {
    if (colorRead(slot)) return "colortex" + (slot - READ);
    if (slot >= SHADOW_READ && slot < SHADOW_READ + Pack.SHADOW_COLORS)
      return "shadowcolor" + (slot - SHADOW_READ);
    return slot >= DEPTHS && slot < DEPTHS + DEPTH_NAMES.size()
        ? DEPTH_NAMES.get(slot - DEPTHS)
        : null;
  }

  /** An image that a shader names and the pack does not have. It is as small as they come. */
  static Store blank(Stage.Variable image, int slot) {
    var format =
        image.type().startsWith("u")
            ? GpuFormat.R32_UINT
            : image.type().startsWith("ii") ? GpuFormat.R32_SINT : GpuFormat.RGBA8_UNORM;
    int depth = image.type().endsWith("3D") ? 1 : 0;
    return new Store(image.name(), slot, null, format, true, false, 1, 1, depth);
  }

  /** Whether a program reads one of the color buffers at a slot, which is slot - READ then. */
  static boolean colorRead(int slot) {
    return slot >= READ && slot < READ + Pack.BUFFERS;
  }
}
