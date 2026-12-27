package dev.pearl;

import static dev.pearl.Metal.*;
import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLMetal.*;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.util.spvc.Spvc.*;

import com.mojang.renderpearl.api.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.backend.api.*;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import java.nio.*;
import java.util.*;
import java.util.function.*;
import org.joml.Vector4fc;

final class Encoder extends Drawing implements CommandEncoderBackend, RenderPassBackend {
  public void clearStencilTexture(GpuTexture t, byte b) {
    throw new UnsupportedOperationException("Stencil clear");
  }

  // Timestamp pools always report unavailable.
  public void writeTimestamp(GpuQueryPool pool, int i) {}

  record TexelKey(GpuBufferSlice slice, GpuFormat format) {}

  final Map<TexelKey, Long> texels = new HashMap<>();
  Pipeline pipeline;
  Object[] uniforms = new Object[64];
  GpuBufferSlice[] vertices = new GpuBufferSlice[8];
  RenderPass.RenderArea area;
  RenderPassDescriptor descriptor;
  int subpass;
  final BitSet touched = new BitSet();
  private boolean partly;
  long[] viewport, scissor;

  // What the native encoder currently has bound. The frontend rejects buffer writes inside a pass,
  // and mapped rings hand out a new slice per value, so an equal slice still has the same bytes.
  Pipeline boundPipeline;
  final Object[] boundUniforms = new Object[64];
  final GpuBufferSlice[] boundVertices = new GpuBufferSlice[8];
  private ByteBuffer constants;
  private boolean boundConstants;

  private void unbind() {
    boundConstants = false;
    boundPipeline = null;
    Arrays.fill(boundUniforms, null);
    Arrays.fill(boundVertices, null);
  }

  public RenderPassBackend createRenderPass(RenderPassDescriptor desc) {
    Arrays.fill(uniforms, null);
    Arrays.fill(vertices, null);
    index = null;
    pipeline = null;
    constants = null;
    area = desc.renderArea();
    descriptor = desc;
    subpass = 0;
    touched.clear();
    viewport = null;
    scissor = null;
    beginSubpass();
    disableScissor();
    return this;
  }

  // Metal has no subpasses. Each one becomes a render pass over its own attachments, loading what
  // earlier subpasses wrote. Input attachments are then ordinary textures.
  private void beginSubpass() {
    unbind();
    var current = descriptor.layout().subpass(subpass);
    var colors = current.colorAttachments();
    partly = false;
    for (int slot = 0; slot < colors.size(); slot++) attach(colors.getByte(slot), slot);
    attach(current.depthStencilAttachment(), 0);
    call(BEGIN_PASS);
    if (partly) call(CLEAR_AREA, area.x(), area.y(), area.width(), area.height());
  }

  private void attach(int attachment, int slot) {
    if (attachment == RenderPassLayout.ATTACHMENT_UNUSED) return;
    var a = descriptor.attachments().get(attachment);
    var c = a.clearValue();
    boolean first = !touched.get(attachment);
    touched.set(attachment);
    int clear = first && c != null ? covers(a.textureView()) ? CLEAR : CLEAR_PART : 0;
    partly |= clear == CLEAR_PART;
    attach(
        id(a.textureView()),
        c == null ? null : c.color(),
        c == null ? 0 : c.depth(),
        c == null ? 0 : c.stencil(),
        clear,
        !first || a.load(),
        a.store() || usedLater(attachment),
        slot);
  }

  /** Whether the pass may draw everywhere. The game fills its icons one small area at a time. */
  private boolean covers(GpuTextureView view) {
    return area.x() <= 0
        && area.y() <= 0
        && area.x() + area.width() >= view.getWidth(0)
        && area.y() + area.height() >= view.getHeight(0);
  }

  private boolean usedLater(int attachment) {
    var subpasses = descriptor.layout().subpasses();
    for (int i = subpass + 1; i < subpasses.size(); i++) {
      var s = subpasses.get(i);
      if (s.depthStencilAttachment() == attachment
          || s.colorAttachments().contains((byte) attachment)
          || s.inputAttachments().contains((byte) attachment)) return true;
    }
    return false;
  }

  public void submitRenderPass() {
    call(END_PASS);
    texels.values().forEach(h -> call(RELEASE, h));
    texels.clear();
  }

  public void nextSubpass() {
    call(END_PASS);
    subpass++;
    beginSubpass();
    // Dynamic state outlives a subpass, but not a Metal encoder.
    if (viewport != null) call(VIEWPORT, viewport);
    call(SCISSOR, scissor);
  }

  public void pushDebugGroup(Supplier<String> l) {}

  public void popDebugGroup() {}

  public void setPipeline(BackendRenderPipeline p) {
    pipeline = (Pipeline) p;
  }

  public void setUniform(int i, Object o) {
    uniforms[i] = o;
  }

  public void pushConstants(ByteBuffer b) {
    // Metal rounds constant structs up to their vector alignment.
    constants = arena.take((b.remaining() + 15) & ~15, 16);
    constants.put(b.duplicate()).clear();
    boundConstants = false;
  }

  public void setViewport(int x, int y, int w, int h) {
    viewport = new long[] {x, y, w, h};
    call(VIEWPORT, viewport);
  }

  public void enableScissor(int x, int y, int w, int h) {
    scissor = new long[] {x, y, w, h};
    call(SCISSOR, scissor);
  }

  public void disableScissor() {
    enableScissor(area.x(), area.y(), area.width(), area.height());
  }

  public void setVertexBuffer(int i, GpuBufferSlice s) {
    vertices[i] = s;
  }

  public void setIndexBuffer(GpuBuffer b, IndexType t) {
    index = b;
    type = t;
  }

  PrimitiveTopology shape() {
    return pipeline.info.primitiveTopology();
  }

  int bind() {
    var info = pipeline.info;
    int mode = mode(info.primitiveTopology());
    if (pipeline != boundPipeline) {
      unbind();
      var depth = info.depthStencilState();
      call(
          BIND_PIPELINE,
          pipeline.bind(),
          info.cull() ? 1 : 0,
          bits(depth == null ? 0 : depth.depthBiasConstant()),
          bits(depth == null ? 0 : depth.depthBiasScaleFactor()));
      boundPipeline = pipeline;
    }
    if (info.pushConstantsSize() != 0 && !boundConstants) {
      command(BIND_BUFFER, constants, Msl.PUSH_CONSTANTS, 1);
      boundConstants = true;
    }
    for (var b : info.vertexBuffers()) {
      int slot = b.bufferSlot();
      var part = vertices[slot];
      if (part.equals(boundVertices[slot])) continue;
      boundVertices[slot] = part;
      long stored = part.offset() % 4 == 0 ? ((Metal.Buffer) part.buffer()).stored() : 0;
      if (stored != 0) call(BIND_STORED, stored, part.offset(), 23 + slot);
      else command(BIND_BUFFER, data(part), 23 + slot, 0);
    }
    for (var u : info.uniforms()) {
      int i = u.binding();
      Object val = uniforms[i];
      if (val != null && val.equals(boundUniforms[i])) continue;
      boundUniforms[i] = val;
      if (u.type() == UniformType.TEXEL_BUFFER) {
        var buf = (GpuBufferSlice) val;
        int format =
            switch (u.gpuFormat()) {
              case RGBA32_UINT -> 123;
              case R8_SINT -> 14;
              case R32_SINT -> 54;
              case R32_UINT -> 53;
              default -> throw new UnsupportedOperationException("Texel buffer " + u);
            };
        // Texel views need an aligned offset. 256 covers every Metal format.
        long stored = buf.offset() % 256 == 0 ? ((Metal.Buffer) buf.buffer()).stored() : 0;
        if (stored != 0) {
          call(BIND_TEXELS, stored, i, format, buf.offset(), buf.length());
          continue;
        }
        var key = new TexelKey(buf, u.gpuFormat());
        var cached = texels.get(key);
        if (cached == null) texels.put(key, command(BIND_BUFFER, data(buf), i, format));
        else call(BIND_TEXTURE, i, cached, 0);
        continue;
      }
      if (val instanceof GpuBufferSlice buf) {
        var bytes = data(buf); // Metal rounds constant structs up to their vector alignment.
        if (u.type() == UniformType.UNIFORM_BUFFER && bytes.remaining() % 16 != 0) {
          var padded = arena.take((bytes.remaining() + 15) & ~15, 16);
          padded.put(bytes);
          bytes = padded.clear();
        }
        command(BIND_BUFFER, bytes, i, 1);
      } else if (val instanceof TextureViewAndSampler ts)
        call(BIND_TEXTURE, i, id(ts.view()), ((Sampler) ts.sampler()).get());
      else if (u.type() == UniformType.INPUT_ATTACHMENT && val instanceof GpuTextureView view)
        call(BIND_TEXTURE, i, id(view), 0);
      else throw new UnsupportedOperationException(info.name() + " " + u + " " + val);
    }
    return mode;
  }

  public void drawIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }

  public void drawIndexedIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }
}
