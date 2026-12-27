package dev.pearl;

import static dev.pearl.Metal.*;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.*;
import java.util.*;
import java.util.function.Supplier;
import org.joml.Vector4fc;

final class Encoder extends Drawing implements CommandEncoderBackend, RenderPassBackend {
  private final Metal metal;

  Encoder(Metal metal) {
    this.metal = metal;
  }

  public TransientMemory transientMemory() {
    return arena;
  }

  private final List<Runnable> copied = new ArrayList<>();

  @Override
  public void submit() {
    super.submit();
    // What was copied is there right away, but nobody expects to hear of it that early.
    var done = List.copyOf(copied);
    copied.clear();
    done.forEach(Runnable::run);
  }

  public void copyTextureToBuffer(GpuTexture t, GpuBuffer b, long o, Runnable then, int mip) {
    copyTextureToBuffer(t, b, o, then, mip, 0, 0, t.getWidth(mip), t.getHeight(mip));
  }

  public void copyTextureToBuffer(
      GpuTexture t, GpuBuffer b, long o, Runnable then, int mip, int x, int y, int w, int h) {
    copyTextureToBuffer(t, b, o, mip, x, y, w, h);
    copied.add(then);
  }

  public void clearColorAndDepthTextures(
      GpuTexture t, Vector4fc c, GpuTexture z, double d, int x, int y, int w, int h) {
    attach(((Texture) t).get(), c, 0, 0, CLEAR_PART, true, true, 0);
    attach(((Texture) z).get(), null, (float) d, 0, CLEAR_PART, true, true, 0);
    call(BEGIN_PASS);
    call(CLEAR_AREA, x, y, w, h);
    call(END_PASS);
  }

  // Timestamp pools always report unavailable.
  public void writeTimestamp(GpuQueryPool pool, int i) {}

  private record Image(GpuTextureView view, GpuSampler sampler) {}

  private record TexelKey(GpuBufferSlice slice, GpuFormat format) {}

  private static final int BUFFERS = 8;

  private final Map<TexelKey, Long> texels = new HashMap<>();
  private final Map<String, GpuBufferSlice> uniforms = new HashMap<>();
  private final Map<String, Image> images = new HashMap<>();
  private final GpuBufferSlice[] vertices = new GpuBufferSlice[BUFFERS];
  private Pipeline pipeline;
  private RenderPass.RenderArea area;
  // The formats of what the open pass draws to.
  private List<GpuFormat> targets;

  // What the native encoder currently has bound. The game writes no buffers inside a pass, and
  // mapped rings hand out a new slice per value, so an equal slice still has the same bytes.
  private Pipeline boundPipeline;
  private final Object[] boundValues = new Object[64];
  private final GpuBufferSlice[] boundVertices = new GpuBufferSlice[BUFFERS];

  // The game changes some buffers between passes that go on in one of Metal's.
  private final int[] boundVersions = new int[64 + BUFFERS];

  private void unbind() {
    boundPipeline = null;
    Arrays.fill(boundValues, null);
    Arrays.fill(boundVertices, null);
  }

  private boolean bound(int at, Object now, Object before, GpuBuffer buffer) {
    int version = ((Metal.Buffer) buffer).version;
    if (now.equals(before) && boundVersions[at] == version) return true;
    boundVersions[at] = version;
    return false;
  }

  public RenderPassBackend createRenderPass(RenderPassDescriptor pass) {
    var plan = PassPlan.of(pass);
    // What the game leaves out in the middle keeps its number.
    int colors = pass.colorAttachments().size();
    if (pass.colorAttachments().contains(null)) {
      var sparse = new ArrayList<PassPlan.Attachment>();
      int next = 0;
      for (var color : pass.colorAttachments())
        sparse.add(color == null ? null : plan.attachments().get(next++));
      if (pass.depthAttachment() != null) sparse.add(plan.attachments().getLast());
      plan = new PassPlan(null, sparse);
    }
    open(plan, pass.renderArea, colors);
    return this;
  }

  /** Starts a pass over a pack's buffers. */
  void open(PassPlan plan, RenderPass.RenderArea area) {
    open(plan, area, plan.attachments().size() - (plan.layout().hasDepth() ? 1 : 0));
  }

  private void open(PassPlan plan, RenderPass.RenderArea area, int colors) {
    uniforms.clear();
    images.clear();
    Arrays.fill(vertices, null);
    index = null;
    pipeline = null;
    this.area = area;
    var formats = new GpuFormat[colors + 1];
    boolean partly = false;
    for (int slot = 0; slot < plan.attachments().size(); slot++) {
      var a = plan.attachments().get(slot);
      if (a == null) continue;
      var view = a.textureView();
      formats[slot] = view.texture().getFormat();
      var value = a.clearValue();
      // Metal clears all of an attachment, but a pass may only be about a part of it.
      int clear = value == null ? 0 : area.fillsTexture(view) ? CLEAR : CLEAR_PART;
      partly |= clear == CLEAR_PART;
      attach(
          id(view),
          value == null ? null : value.color(),
          value == null ? 0 : value.depth(),
          0,
          clear,
          a.load(),
          a.store(),
          slot < colors ? slot : 0);
    }
    targets = Arrays.asList(formats);
    // Metal keeps what is bound while the pass is really the one before.
    if (call(BEGIN_PASS) == 0) unbind();
    if (partly) {
      call(CLEAR_AREA, area.x(), area.y(), area.width(), area.height());
      unbind();
    }
    disableScissor();
  }

  RenderPass.RenderArea area() {
    return area;
  }

  // The game starts a pass for every single thing it draws. Those that follow each other over the
  // same textures become one.
  public void submitRenderPass() {
    call(LEAVE_PASS);
    texels.values().forEach(h -> call(RELEASE, h));
    texels.clear();
  }

  void setViewport(int x, int y, int w, int h) {
    call(VIEWPORT, x, y, w, h);
  }

  public void pushDebugGroup(Supplier<String> l) {}

  public void popDebugGroup() {}

  public void setPipeline(RenderPipeline info) {
    var next = metal.pipeline(info);
    if (!next.isValid())
      throw new IllegalStateException("The shaders of " + info.getLocation() + " do not work");
    pipeline = next;
  }

  void setPipeline(PackPipeline next) {
    pipeline = (Pipeline) next;
  }

  /** Compiles for the pass that is open. */
  void compile(Pipeline next) {
    next.bind(targets);
  }

  public void bindTexture(String name, GpuTextureView view, GpuSampler sampler) {
    if (view == null || sampler == null) images.remove(name);
    else images.put(name, new Image(view, sampler));
  }

  public void setUniform(String name, GpuBuffer value) {
    uniforms.put(name, value.slice());
  }

  public void setUniform(String name, GpuBufferSlice value) {
    uniforms.put(name, value);
  }

  public void enableScissor(int x, int y, int w, int h) {
    call(SCISSOR, x, y, w, h);
  }

  public void disableScissor() {
    enableScissor(area.x(), area.y(), area.width(), area.height());
  }

  public void setVertexBuffer(int i, GpuBufferSlice s) {
    if (i < BUFFERS) vertices[i] = s;
    else if (s != null) throw new UnsupportedOperationException("Vertex buffer slot " + i);
  }

  public void setIndexBuffer(GpuBuffer b, IndexType t) {
    index = b;
    type = t;
  }

  PrimitiveTopology shape() {
    return pipeline.shape;
  }

  private <T> T wanted(Map<String, T> values, String name) {
    var value = values.get(name);
    if (value == null)
      throw new IllegalStateException(pipeline.name + " is missing " + name);
    return value;
  }

  int bind() {
    if (pipeline != boundPipeline) {
      // Another pipeline finds other things in the same places.
      unbind();
      var depth = pipeline.depth;
      call(
          BIND_PIPELINE,
          pipeline.bind(targets),
          pipeline.cull ? 1 : 0,
          bits(depth == null ? 0 : depth.depthBiasConstant()),
          bits(depth == null ? 0 : depth.depthBiasScaleFactor()));
      boundPipeline = pipeline;
    }
    var buffers = pipeline.buffers;
    for (int slot = buffers.nextSetBit(0); slot >= 0; slot = buffers.nextSetBit(slot + 1)) {
      var part = vertices[slot];
      if (part == null)
        throw new IllegalStateException(pipeline.name + " is missing vertices " + slot);
      if (bound(64 + slot, part, boundVertices[slot], part.buffer())) continue;
      boundVertices[slot] = part;
      long stored = part.offset() % 4 == 0 ? ((Metal.Buffer) part.buffer()).stored() : 0;
      if (stored != 0) call(BIND_STORED, stored, part.offset(), 23 + slot);
      else command(BIND_BUFFER, data(part), 23 + slot, 0);
    }
    for (var input : pipeline.inputs) {
      int i = input.binding();
      if (input.type() == UniformType.COMBINED_IMAGE_SAMPLER) {
        var image = wanted(images, input.name());
        if (image.equals(boundValues[i])) continue;
        boundValues[i] = image;
        call(BIND_TEXTURE, i, id(image.view), ((Sampler) image.sampler).get());
        continue;
      }
      var part = wanted(uniforms, input.name());
      if (bound(i, part, boundValues[i], part.buffer())) continue;
      boundValues[i] = part;
      if (input.type() == UniformType.TEXEL_BUFFER) {
        bindTexels(i, part, input.format());
        continue;
      }
      var bytes = data(part); // Metal rounds constant structs up to their vector alignment.
      if (bytes.remaining() % 16 != 0) {
        var padded = arena.take((bytes.remaining() + 15) & ~15, 16);
        padded.put(bytes);
        bytes = padded.clear();
      }
      command(BIND_BUFFER, bytes, i, 1);
    }
    return mode(pipeline.shape);
  }

  private void bindTexels(int i, GpuBufferSlice part, GpuFormat format) {
    int pixel =
        switch (format) {
          case RGBA32_UINT, R8_SINT, R32_SINT, R32_UINT -> pixel(format);
          default -> throw new UnsupportedOperationException("Texel buffer " + format);
        };
    // Texel views need an aligned offset. 256 covers every Metal format.
    long stored = part.offset() % 256 == 0 ? ((Metal.Buffer) part.buffer()).stored() : 0;
    if (stored != 0) {
      call(BIND_TEXELS, stored, i, pixel, part.offset(), part.length());
      return;
    }
    var key = new TexelKey(part, format);
    var cached = texels.get(key);
    if (cached == null) texels.put(key, command(BIND_BUFFER, data(part), i, pixel));
    else call(BIND_TEXTURE, i, cached, 0);
  }

  public <T> void drawMultipleIndexed(
      Collection<RenderPass.Draw<T>> draws,
      GpuBuffer usualIndices,
      IndexType usualType,
      Collection<String> changing,
      T argument) {
    for (var draw : draws) {
      if (draw.uniformUploaderConsumer() != null)
        draw.uniformUploaderConsumer().accept(argument, this::setUniform);
      setIndexBuffer(
          draw.indexBuffer() == null ? usualIndices : draw.indexBuffer(),
          draw.indexType() == null ? usualType : draw.indexType());
      setVertexBuffer(draw.slot(), draw.vertexBuffer().slice());
      drawIndexed(draw.indexCount(), 1, draw.firstIndex(), draw.baseVertex(), 0);
    }
  }

  public void drawIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }

  public void drawIndexedIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }
}
