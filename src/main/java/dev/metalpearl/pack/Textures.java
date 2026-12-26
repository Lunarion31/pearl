package dev.metalpearl.pack;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.GpuFormat;
import java.io.IOException;
import java.nio.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;
import net.minecraft.util.PngInfo;

/** Pictures a pack brings along. Each takes the place of one sampler in some of its programs. */
final class Textures {
  /**
   * @param depth how many layers lie behind each other, or 0 for a flat picture
   * @param texels layer by layer, and row by row from the top
   * @param smooth blends neighboring pixels
   * @param repeat starts over beyond its edges
   * @param game the name of one of the game's own textures, which has none of the above, or null
   */
  record Picture(
      int width,
      int height,
      int depth,
      GpuFormat format,
      ByteBuffer texels,
      boolean smooth,
      boolean repeat,
      String game) {
    Picture(
        int width,
        int height,
        int depth,
        GpuFormat format,
        ByteBuffer texels,
        boolean smooth,
        boolean repeat) {
      this(width, height, depth, format, texels, smooth, repeat, null);
    }

    boolean volume() {
      return depth > 0;
    }
  }

  private static final int LARGEST = 8192;
  private static final int LARGEST_VOLUME = 512;

  /** A file of plain numbers: its path, form, how to store it, its size, and what is in it. */
  private static final Pattern RAW =
      Pattern.compile(
          "(\\S+)\\s+TEXTURE_(2D|3D|1D|RECTANGLE)\\s+(\\w+)((?:\\s+\\d{1,6}){1,3})\\s+(\\w+)\\s+(\\w+)");

  /** Where the red, green, blue and alpha of a pixel are in such a file. */
  private static final Map<String, int[]> ORDERS =
      Map.of(
          "RED", new int[] {0},
          "RG", new int[] {0, 1},
          "RGB", new int[] {0, 1, 2},
          "BGR", new int[] {2, 1, 0},
          "RGBA", new int[] {0, 1, 2, 3},
          "BGRA", new int[] {2, 1, 0, 3});

  /** The stage of everything that draws the world, and the shadow map too. */
  static final String WORLD = "gbuffers";

  /** Pictures for every program, as opposed to those of one stage. */
  private static final String EVERYWHERE = "";

  private final Map<String, Map<String, Picture>> stages = new HashMap<>();
  private final Map<String, Picture> read = new HashMap<>();

  /**
   * Follows one entry of shaders.properties. Returns null for a kind of texture this version does
   * not know and false for a sampler that does not exist.
   */
  Boolean add(PackFiles files, String key, String value, List<String> notes) {
    boolean game = value.matches("\\w+:\\S+");
    var raw = RAW.matcher(value);
    if (raw.matches() && !raw.group(2).matches("[23]D")) return null;
    var parts = key.split("\\.");
    // A number at the end only keeps entries for the same sampler apart.
    boolean numbered = parts.length == 4 && parts[3].matches("\\d");
    String stage;
    String sampler;
    if (key.equals("texture.noise")) {
      stage = EVERYWHERE;
      sampler = "noisetex";
    } else if (parts.length == 2 && parts[0].equals("customTexture")) {
      stage = EVERYWHERE;
      sampler = parts[1];
      if (!sampler.matches("[A-Za-z]\\w*") || Pack.readable(sampler, true)) return false;
    } else if ((parts.length == 3 || numbered)
        && parts[1].matches("gbuffers|setup|begin|shadowcomp|prepare|deferred|composite")) {
      stage = parts[1];
      sampler = parts[2];
      // The game sets these while it draws.
      if (sampler.matches("gtexture|tex|lightmap")) return null;
      if (!sampler.matches("[A-Za-z]\\w*")) return false;
    } else return null;
    try {
      // The shaders folder is the root of all paths, written or not.
      var what = value.replaceFirst("^/+", "");
      var picture = read.get(what);
      if (picture == null)
        read.put(
            what,
            picture =
                game
                    ? new Picture(1, 1, 0, GpuFormat.RGBA8_UNORM, null, false, true, value)
                    : raw.matches() ? read(files, raw) : read(files, what));
      // OpenGL keeps flat textures and volumes apart, so a name can stand for one of each.
      stages
          .computeIfAbsent(stage, s -> new HashMap<>())
          .put((picture.volume() ? Program.VOLUME : "") + plain(sampler), picture);
    } catch (PackException e) {
      notes.add(Rules.FILE + ": " + key + " is left out: " + e.getMessage());
    }
    return true;
  }

  /**
   * Whether a picture blends its pixels, and whether it ends at its edges.
   *
   * @param plain it is a file of plain numbers, which does both unless a file next to it says
   *     otherwise. Others do neither.
   */
  private static boolean[] look(PackFiles files, String path, boolean plain) throws PackException {
    boolean smooth = plain;
    boolean clamp = plain;
    var meta = files.read(path + ".mcmeta");
    try {
      var texture =
          meta == null ? null : JsonParser.parseString(meta).getAsJsonObject().get("texture");
      if (texture != null) {
        smooth = on(texture.getAsJsonObject(), "blur", plain);
        clamp = on(texture.getAsJsonObject(), "clamp", plain);
      }
    } catch (RuntimeException e) {
      throw new PackException(path + ".mcmeta makes no sense");
    }
    return new boolean[] {smooth, clamp};
  }

  private static byte[] bytes(PackFiles files, String path) throws PackException {
    var bytes = files.bytes(path);
    if (bytes == null) throw new PackException("There is no " + path);
    return bytes;
  }

  /** Plain numbers become the closest format Metal has. */
  private static Picture read(PackFiles files, Matcher raw) throws PackException {
    var path = raw.group(1).replaceFirst("^/+", "");
    boolean volume = raw.group(2).equals("3D");
    var sizes = raw.group(4).strip().split("\\s+");
    if (sizes.length != (volume ? 3 : 2)) throw new PackException(path + " has no proper size");
    var size = Arrays.stream(sizes).mapToInt(Integer::parseInt).toArray();
    int largest = volume ? LARGEST_VOLUME : LARGEST;
    long texels = 1;
    for (int side : size) {
      if (side < 1 || side > largest)
        throw new PackException(path + " is not between 1 and " + largest + " pixels");
      texels *= side;
    }
    var order = ORDERS.get(raw.group(5));
    int width =
        switch (raw.group(6)) {
          case "UNSIGNED_BYTE", "BYTE" -> 1;
          case "UNSIGNED_SHORT", "SHORT", "HALF_FLOAT" -> 2;
          case "FLOAT" -> 4;
          default -> 0;
        };
    if (order == null || width == 0 || !raw.group(3).matches("(R|RG|RGB|RGBA)(8|16|16F|32F)"))
      throw new PackException(
          path + " is " + raw.group(3) + " " + raw.group(5) + " " + raw.group(6)
              + ", which is not supported yet");
    var bytes = bytes(files, path);
    if (bytes.length < texels * order.length * width)
      throw new PackException(path + " is smaller than its size says");
    var look = look(files, path, true);
    boolean small = raw.group(3).matches("[RGBA]+8");
    int channels = raw.group(3).startsWith("RGB") || !small ? 4 : raw.group(3).startsWith("RG") ? 2 : 1;
    var format =
        !small
            ? raw.group(3).endsWith("32F")
                ? GpuFormat.RGBA32_FLOAT
                : GpuFormat.RGBA16_FLOAT
            : channels == 4 ? GpuFormat.RGBA8_UNORM : channels == 2 ? GpuFormat.RG8_UNORM : GpuFormat.R8_UNORM;
    var from = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
    var to = ByteBuffer.allocateDirect((int) texels * format.blockSize()).order(ByteOrder.nativeOrder());
    // What the file stores but the format leaves out is dropped, and what is missing is black.
    int kept = raw.group(3).replaceAll("\\d+F?$", "").length();
    for (int i = 0; i < texels; i++)
      for (int channel = 0; channel < channels; channel++) {
        float value = channel == 3 ? 1 : 0;
        if (channel < Math.min(kept, order.length)) {
          int at = (i * order.length + order[channel]) * width;
          value =
              switch (raw.group(6)) {
                case "UNSIGNED_BYTE" -> (from.get(at) & 0xff) / 255f;
                case "BYTE" -> Math.max(from.get(at) / 127f, -1);
                case "UNSIGNED_SHORT" -> (from.getShort(at) & 0xffff) / 65535f;
                case "SHORT" -> Math.max(from.getShort(at) / 32767f, -1);
                case "HALF_FLOAT" -> Float.float16ToFloat(from.getShort(at));
                default -> from.getFloat(at);
              };
        }
        if (small) to.put((byte) Math.round(Math.clamp(value, 0, 1) * 255));
        else if (format == GpuFormat.RGBA32_FLOAT) to.putFloat(value);
        else to.putShort(Float.floatToFloat16(value));
      }
    return new Picture(
        size[0], size[1], volume ? size[2] : 0, format, to.flip(), look[0], !look[1]);
  }

  private static Picture read(PackFiles files, String path) throws PackException {
    var bytes = bytes(files, path);
    var look = look(files, path, false);
    try {
      // A small file can hold a picture too large for memory.
      var size = PngInfo.fromBytes(bytes);
      if (Math.max(size.width(), size.height()) > LARGEST)
        throw new PackException(path + " is larger than " + LARGEST + " pixels");
      try (var image = NativeImage.read(bytes)) {
        var pixels = image.getPixelsABGR();
        var texels = ByteBuffer.allocateDirect(pixels.length * 4).order(ByteOrder.nativeOrder());
        texels.asIntBuffer().put(pixels);
        return new Picture(
            image.getWidth(),
            image.getHeight(),
            0,
            GpuFormat.RGBA8_UNORM,
            texels,
            look[0],
            !look[1]);
      }
    } catch (IOException | RuntimeException e) {
      throw new PackException(path + " is not a PNG file the game can read");
    }
  }

  private static boolean on(JsonObject texture, String name, boolean usual) {
    return texture.has(name) ? texture.get(name).getAsBoolean() : usual;
  }

  /** One texture may go by two names. */
  private static String plain(String sampler) {
    if (sampler.startsWith(Program.VOLUME))
      return Program.VOLUME + plain(sampler.substring(Program.VOLUME.length()));
    int buffer = Pack.buffer(sampler);
    if (buffer >= 0) return "colortex" + buffer;
    return switch (sampler) {
      case "gdepthtex" -> "depthtex0";
      case "shadowcolor" -> "shadowcolor0";
      default -> sampler;
    };
  }

  /** The part of shaders.properties a program belongs to. The world and its shadows share one. */
  static String stage(String program) {
    if (!Rules.fullScreen(program)) return WORLD;
    var group = Pack.group(program);
    return group.equals("final") ? "composite" : group;
  }

  /** Returns null when no picture stands in for this sampler. */
  Picture find(String stage, String sampler) {
    // A picture holds no whole numbers.
    if (sampler.startsWith("usampler") || sampler.startsWith("isampler")) return null;
    var name = plain(sampler);
    var own = stages.getOrDefault(stage, Map.of()).get(name);
    return own == null ? stages.getOrDefault(EVERYWHERE, Map.of()).get(name) : own;
  }

  /**
   * The buffers that earlier passes of the same stage have written, for each pass. A picture only
   * stands in for a buffer until then.
   */
  static List<Set<Integer>> written(List<Program> passes) {
    var sofar = new HashMap<String, Set<Integer>>();
    var out = new ArrayList<Set<Integer>>();
    for (var pass : passes) {
      var stage = sofar.computeIfAbsent(stage(pass.name()), s -> new TreeSet<>());
      out.add(Set.copyOf(stage));
      if (!Pack.colorsShadow(pass.name())) stage.addAll(pass.targets());
    }
    return out;
  }

  /** The pictures a program reads. */
  List<Picture> of(Program program) {
    var stage = stage(program.name());
    return program.samplers().keySet().stream()
        .map(s -> find(stage, s))
        .filter(Objects::nonNull)
        .toList();
  }

  /** What a program reads that is not one of these pictures. */
  List<String> others(Program program) {
    var stage = stage(program.name());
    return Stream.concat(
            program.samplers().keySet().stream().filter(s -> find(stage, s) == null),
            program.images().stream().map(Store::name).filter(Objects::nonNull))
        .toList();
  }
}
