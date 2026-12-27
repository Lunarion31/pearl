package dev.pearl;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.textures.*;
import com.mojang.blaze3d.vulkan.glsl.ShaderCompileException;
import java.nio.ByteBuffer;
import java.util.*;

/** What shader packs need from Metal that the game has no call for. */
public final class Warm {
  private Warm() {}

  /** Compiles for the attachments of the render pass that is open right now. */
  public static void compile(PackPipeline pipeline) {
    PackPass.encoder().compile((Pipeline) pipeline);
  }

  /**
   * Helper threads compile a pack's shaders with these before the render thread needs them. What
   * Metal makes stays with the thread. It remembers what it has compiled, so the same work is done
   * in a moment later.
   */
  public static void rehearse(ByteBuffer code, boolean vertex) {
    formats();
    Metal.command(
        Metal.SHADER, Msl.ahead(code, vertex ? Msl.corners(code) : Msl.FRAGMENT), vertex ? 0 : 1);
  }

  /** The same for a compute program, with what {@link Compute} takes. */
  public static void rehearse(ByteBuffer code, int x, int y, int z, int shared) {
    formats();
    Msl.ahead(code, Msl.COMPUTE);
    new Compute(code, x, y, z, shared).close();
  }

  /** The same for a whole pipeline. Its shaders should be there by now. Any thread may use it then. */
  public static void rehearse(PackPipeline pipeline) {
    var own = (Pipeline) pipeline;
    var targets = own.target.targets();
    var formats = new long[9];
    for (int slot = 0; slot < targets.size() - 1; slot++)
      formats[slot] = Metal.pixel(targets.get(slot));
    if (targets.getLast() != null) formats[8] = Metal.pixel(targets.getLast());
    formats(formats);
    own.bind(targets);
    own.unbind();
  }

  private static void formats(long... formats) {
    Metal.call(Metal.REHEARSE, formats.length == 0 ? new long[9] : formats);
  }

  /** The pack is on or gone, so nobody asks for its shaders again. */
  public static void forget() {
    Msl.forget();
  }

  public static SpvModule module(String name, ByteBuffer code, ShaderType type)
      throws ShaderCompileException {
    return new SpvModule(code, type);
  }

  public static PackPipeline pipeline(PackPipeline.CreateInfo info) {
    return new Pipeline(info);
  }

  /** The game has no check of its own for these. */
  public static PackPipeline checked(PackPipeline.CreateInfo info) throws ShaderCompileException {
    return pipeline(info);
  }

  /** The game's shaders in a pass with more buffers. Null if the game cannot use them either. */
  public static PackPipeline original(
      RenderPipeline pipeline, List<ColorState> states, DepthStencilState depth) {
    var usual = Metal.current().pipeline(pipeline);
    return usual.isValid() ? new Pipeline(pipeline, usual, states, depth) : null;
  }

  /** Whether Pearl draws the game at all. */
  public static boolean on() {
    return Metal.current() != null;
  }

  /** Another one after every time the game has loaded its shaders again. */
  public static Object resources() {
    return Metal.current().resources();
  }

  /** Whether a pass has the usual one picture and maybe a depth. */
  public static boolean plain(PassPlan asked) {
    return asked.attachments().size() <= 2;
  }

  /** What the game wants to draw to, or null if it has more than one color. */
  public static PassPlan plan(RenderPassDescriptor asked) {
    return asked.colorAttachments().size() == 1 && asked.colorAttachments().getFirst() != null
        ? PassPlan.of(asked)
        : null;
  }

  /**
   * A texture with a depth. It stays as it is.
   *
   * @param texels layer by layer
   */
  public static GpuTexture volume(
      String label, GpuFormat format, int width, int height, int depth, ByteBuffer texels) {
    int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | Metal.USAGE_VOLUME;
    var texture = Metal.texture(label, usage, format, width, height, depth, 1);
    int size = width * height * format.blockSize();
    for (int layer = 0; layer < depth; layer++)
      Encoder.upload(
          texture, texels.slice(layer * size, size), 0, layer, 0, 0, width, height, width);
    return texture;
  }

  /** The whole of a texture, for binding. */
  public static GpuTextureView view(GpuTexture texture) {
    return new Metal.View(texture, 0, texture.getMipLevels());
  }

  /** Fills the smaller copies of a color texture from its full size. Not inside a render pass. */
  public static void mipmaps(GpuTexture texture) {
    Metal.call(Metal.MIPMAPS, ((Metal.Texture) texture).get());
  }

  /** A sampler for sampler2DShadow, which compares depths before it filters. */
  public static GpuSampler comparing(FilterMode filter) {
    var edge = AddressMode.CLAMP_TO_EDGE;
    return new Metal.Sampler(edge, edge, filter, filter, 1, OptionalDouble.of(0), true);
  }

  /** Whether a pack's shader makes whole triangles, in the place of a vertex shader. */
  public static boolean mesh(ByteBuffer code) {
    return Msl.mesh(code);
  }
}
