package dev.metalpearl.pack;

import com.mojang.renderpearl.api.GpuFormat;
import java.util.*;

/** How a pack wants its color buffers and the colors of its shadow map stored. */
final class Formats {
  /** For programs of our own. Every buffer has the usual format. */
  static final Formats NONE = new Formats(Map.of());

  private static final String USUAL = "RGBA8";

  private final Map<String, String> settings;

  /**
   * @param settings the constants of all shaders of the pack
   */
  Formats(Map<String, String> settings) {
    this.settings = settings;
  }

  /** What the pack says about a buffer, or the usual format. */
  String asked(String name) {
    int buffer = Pack.buffer(name);
    int shadow = Pack.shadowColor(name);
    if (shadow >= 0) return settings.getOrDefault("shadowcolor" + shadow + "Format", USUAL);
    if (buffer < 0) return USUAL;
    var usual = settings.getOrDefault(Pack.oldName(buffer) + "Format", USUAL);
    return settings.getOrDefault("colortex" + buffer + "Format", usual);
  }

  /**
   * The letter GLSL puts before the types of what a buffer holds: u or i for whole numbers, or
   * nothing.
   *
   * @param name such as colortex3 or shadowcolor0
   */
  String letter(String name) {
    return letter(of(asked(name)));
  }

  /** Whether what programs read from a color of the shadow map is blended between its texels. */
  boolean smooth(int shadowColor) {
    return !Light.sharp(settings).contains("shadowcolor" + shadowColor);
  }

  static String letter(GpuFormat format) {
    if (format == null) return "";
    return format.name().endsWith("_UINT") ? "u" : format.name().endsWith("_SINT") ? "i" : "";
  }

  /** Whether a format holds whole numbers, which nothing can blend or smooth. */
  static boolean whole(GpuFormat format) {
    return !letter(format).isEmpty();
  }

  /**
   * The format that stores everything a format of OpenGL does, by its name there. Returns null for
   * names this version does not know.
   */
  static GpuFormat of(String name) {
    return switch (name) {
      case "R8" -> GpuFormat.R8_UNORM;
      case "RG8" -> GpuFormat.RG8_UNORM;
      // The small ones are from times when memory was short. Nothing reads less from more bits.
      case "RGBA", "RGB8", "RGBA8", "RGBA2", "RGBA4", "RGB4", "RGB5", "RGB5_A1", "RGB565",
              "R3_G3_B2" ->
          GpuFormat.RGBA8_UNORM;
      case "R8_SNORM" -> GpuFormat.R8_SNORM;
      case "RG8_SNORM" -> GpuFormat.RG8_SNORM;
      case "RGB8_SNORM", "RGBA8_SNORM" -> GpuFormat.RGBA8_SNORM;
      case "R16" -> GpuFormat.R16_UNORM;
      case "RG16" -> GpuFormat.RG16_UNORM;
      case "RGB16", "RGBA16", "RGB12", "RGBA12" -> GpuFormat.RGBA16_UNORM;
      case "R16_SNORM" -> GpuFormat.R16_SNORM;
      case "RG16_SNORM" -> GpuFormat.RG16_SNORM;
      case "RGB16_SNORM", "RGBA16_SNORM" -> GpuFormat.RGBA16_SNORM;
      case "R16F" -> GpuFormat.R16_FLOAT;
      case "RG16F" -> GpuFormat.RG16_FLOAT;
      case "RGB16F", "RGBA16F", "RGB9_E5" -> GpuFormat.RGBA16_FLOAT;
      case "R32F" -> GpuFormat.R32_FLOAT;
      case "RG32F" -> GpuFormat.RG32_FLOAT;
      case "RGB32F", "RGBA32F" -> GpuFormat.RGBA32_FLOAT;
      case "R11F_G11F_B10F" -> GpuFormat.RG11B10_FLOAT;
      case "RGB10_A2", "RGB10" -> GpuFormat.RGB10A2_UNORM;
      case "R8UI" -> GpuFormat.R8_UINT;
      case "RG8UI" -> GpuFormat.RG8_UINT;
      case "RGB8UI", "RGBA8UI" -> GpuFormat.RGBA8_UINT;
      case "R16UI" -> GpuFormat.R16_UINT;
      case "RG16UI" -> GpuFormat.RG16_UINT;
      case "RGB16UI", "RGBA16UI", "RGB10_A2UI" -> GpuFormat.RGBA16_UINT;
      case "R32UI" -> GpuFormat.R32_UINT;
      case "RG32UI" -> GpuFormat.RG32_UINT;
      case "RGB32UI", "RGBA32UI" -> GpuFormat.RGBA32_UINT;
      case "R8I" -> GpuFormat.R8_SINT;
      case "RG8I" -> GpuFormat.RG8_SINT;
      case "RGB8I", "RGBA8I" -> GpuFormat.RGBA8_SINT;
      case "R16I" -> GpuFormat.R16_SINT;
      case "RG16I" -> GpuFormat.RG16_SINT;
      case "RGB16I", "RGBA16I" -> GpuFormat.RGBA16_SINT;
      case "R32I" -> GpuFormat.R32_SINT;
      case "RG32I" -> GpuFormat.RG32_SINT;
      case "RGB32I", "RGBA32I" -> GpuFormat.RGBA32_SINT;
      default -> null;
    };
  }
}
