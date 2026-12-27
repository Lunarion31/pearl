package dev.pearl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import com.mojang.renderpearl.frontend.shaders.PipelineValidator;
import com.mojang.renderpearl.util.*;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.lwjgl.system.MemoryUtil;

/** What shader packs need from Metal that the game has no call for. */
public final class Warm {
  private Warm() {}

  /** Compiles for the attachments of the render pass that is open right now. */
  public static void compile(CompiledRenderPipeline pipeline) {
    ((Pipeline) ((FrontendRenderPipeline) pipeline).backendRenderPipeline()).bind();
  }

  /**
   * Helper threads compile a pack's shaders with these before the render thread needs them. What
   * Metal makes stays with the thread. It remembers what it has compiled, so the same work is done
   * in a moment later.
   */
  public static void rehearse(ByteBuffer code, boolean vertex) {
    formats();
    var type = vertex ? ShaderType.VERTEX : ShaderType.FRAGMENT;
    Metal.command(
        Metal.SHADER,
        Msl.ahead(code, vertex ? Msl.corners(code) : Msl.FRAGMENT),
        type.ordinal());
  }

  /** The same for a compute program, with what {@link Compute} takes. */
  public static void rehearse(ByteBuffer code, int x, int y, int z, int shared) {
    formats();
    Msl.ahead(code, Msl.COMPUTE);
    new Compute(code, x, y, z, shared).close();
  }

  /** The same for a whole pipeline. Its shaders should be there by now. Any thread may use it then. */
  public static void rehearse(CompiledRenderPipeline pipeline) {
    var backend = (Pipeline) ((FrontendRenderPipeline) pipeline).backendRenderPipeline();
    var pass = backend.info.subpass();
    var all = pass.renderPassLayout().attachmentFormats();
    var formats = new long[9];
    for (int slot = 0; slot < pass.colorAttachments().size(); slot++)
      formats[slot] = Metal.pixel(all.get(pass.colorAttachments().getByte(slot)));
    int depth = pass.depthStencilAttachment();
    if (depth != RenderPassLayout.ATTACHMENT_UNUSED) formats[8] = Metal.pixel(all.get(depth));
    formats(formats);
    backend.bind();
    backend.unbind();
  }

  private static void formats(long... formats) {
    Metal.call(Metal.REHEARSE, formats.length == 0 ? new long[9] : formats);
  }

  /** The pack is on or gone, so nobody asks for its shaders again. */
  public static void forget() {
    Msl.forget();
  }

  /** Minecraft frees the bytes when the module closes, so each module gets its own copy. */
  public static SpvModule module(String name, ByteBuffer code, ShaderType type)
      throws ShaderCompileException {
    var bytes = MemoryUtil.memAlloc(code.remaining()).put(code.duplicate()).flip();
    try {
      return RenderSystem.getDevice().createSpvModule(name, bytes, type, "main");
    } catch (ShaderCompileException | RuntimeException e) {
      MemoryUtil.memFree(bytes);
      throw e;
    }
  }

  /** Builds a pipeline with the game's own check. Null if that refuses it. */
  public static CompiledRenderPipeline checked(CompiledRenderPipeline.CreateInfo info)
      throws ShaderCompileException {
    var device = RenderSystem.getDevice();
    PipelineValidator.validatePipelineCreateInfo(device.getDeviceInfo(), info);
    return device.compilePipeline(info).finishCompile();
  }

  /** Whether a pass has the usual one picture and maybe a depth. */
  public static boolean plain(RenderPassDescriptor asked) {
    var layout = asked.layout();
    return layout == RenderPassLayouts.COLOR_DEPTH || layout == RenderPassLayouts.COLOR_ONLY;
  }

  /** Builds a pipeline without the game's own check, which refuses textures with a depth. */
  public static CompiledRenderPipeline pipeline(CompiledRenderPipeline.CreateInfo info) {
    var slots = new IntArrayList();
    info.vertexBuffers().forEach(buffer -> slots.add(buffer.bufferSlot()));
    var bindings = new Object2IntOpenHashMap<String>();
    info.uniforms().forEach(uniform -> bindings.put(uniform.name(), uniform.binding()));
    return new FrontendRenderPipeline(
        info.name(),
        new Pipeline(info),
        slots,
        bindings,
        info.uniforms(),
        info.colorTargetStates(),
        info.depthStencilState() != null,
        info.pushConstantsSize(),
        info.subpass());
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
    return Metal.view(texture, 0, texture.getMipLevels());
  }

  /** Fills the smaller copies of a color texture from its full size. Not inside a render pass. */
  public static void mipmaps(GpuTexture texture) {
    Metal.call(Metal.MIPMAPS, ((Metal.Texture) texture).get());
  }

  /** A sampler for sampler2DShadow, which compares depths before it filters. */
  public static GpuSampler comparing(FilterMode filter) {
    var edge = AddressMode.CLAMP_TO_EDGE;
    return Metal.sampler(edge, edge, filter, filter, 1, OptionalDouble.of(0), true);
  }

  /** Whether a pack's shader makes whole triangles, in the place of a vertex shader. */
  public static boolean mesh(ByteBuffer code) {
    return Msl.mesh(code);
  }
}
