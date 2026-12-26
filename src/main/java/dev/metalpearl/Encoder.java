package dev.metalpearl;

import static dev.metalpearl.Metal.*;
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
import org.lwjgl.PointerBuffer;

final class Encoder implements CommandEncoderBackend, RenderPassBackend {
  final Arena arena = new Arena();

  public TransientMemory transientMemory() {
    return arena;
  }

  public void submit() {
    call(SUBMIT);
    arena.rotate();
  }

  static long bits(float x) {
    return Float.floatToIntBits(x);
  }

  // Metal clears all of an attachment. The second is ours and keeps what is outside the area.
  private static final int CLEAR = 2, CLEAR_PART = 3;

  void attach(
      long t,
      Vector4fc c,
      float d,
      int stencil,
      int clear,
      boolean load,
      boolean store,
      int slot) {
    call(
        ATTACHMENT,
        t,
        clear != 0 ? clear : load ? 1 : 0,
        store ? 1 : 0,
        bits(c == null ? 0 : c.x()),
        bits(c == null ? 0 : c.y()),
        bits(c == null ? 0 : c.z()),
        bits(c == null ? 0 : c.w()),
        bits(d),
        stencil,
        slot);
  }

  public void clearColorTexture(GpuTexture t, Vector4fc c) {
    attach(((Texture) t).get(), c, 0, 0, CLEAR, false, true, 0);
    call(BEGIN_PASS);
    call(END_PASS);
  }

  public void clearDepthTexture(GpuTexture t, double d) {
    attach(((Texture) t).get(), null, (float) d, 0, CLEAR, false, true, 0);
    call(BEGIN_PASS);
    call(END_PASS);
  }

  public void clearStencilTexture(GpuTexture t, byte b) {
    throw new UnsupportedOperationException("Stencil clear");
  }

  public void clearColorAndDepthTextures(GpuTexture t, Vector4fc c, GpuTexture z, double d) {
    attach(((Texture) t).get(), c, 0, 0, CLEAR, false, true, 0);
    clearDepthTexture(z, d);
  }

  public void writeToBuffer(GpuBufferSlice dst, ByteBuffer b) {
    long length = b.remaining();
    data(dst).put(b.duplicate());
    ((Metal.Buffer) dst.buffer()).wrote(dst.offset(), length);
  }

  public void copyToBuffer(GpuBufferSlice s, GpuBufferSlice t) {
    data(t).put(data(s));
    ((Metal.Buffer) t.buffer()).wrote(t.offset(), s.length());
  }

  static void upload(
      GpuTexture dst, ByteBuffer src, int mip, int layer, int x, int y, int w, int h, int stride) {
    command(
        UPLOAD,
        src.slice(),
        ((Texture) dst).get(),
        mip,
        layer,
        x,
        y,
        w,
        h,
        stride,
        dst.getFormat().blockSize());
  }

  public void writeToTexture(
      GpuTexture t, ByteBuffer b, int mip, int layer, int x, int y, int w, int h) {
    upload(t, b, mip, layer, x, y, w, h, w);
  }

  public void copyBufferToTexture(
      GpuBufferSlice s,
      int sx,
      int sy,
      int sw,
      int sh,
      GpuTexture t,
      int x,
      int y,
      int w,
      int h,
      int m,
      int l) {
    upload(t, data(s).position((sy * sw + sx) * t.getFormat().blockSize()), m, l, x, y, w, h, sw);
  }

  public void copyTextureToBuffer(
      GpuTexture t, GpuBuffer b, long o, int mip, int x, int y, int w, int h) {
    command(
        READBACK,
        data(b.slice(o, b.size() - o)),
        ((Texture) t).get(),
        mip,
        x,
        y,
        w,
        h,
        t.getFormat().blockSize());
    ((Metal.Buffer) b).wrote(o, (long) w * h * t.getFormat().blockSize());
  }

  public void copyTextureToTexture(
      GpuTexture s, GpuTexture t, int mip, int x, int y, int sx, int sy, int w, int h) {
    call(COPY, ((Texture) s).get(), ((Texture) t).get(), mip, x, y, sx, sy, w, h);
  }

  public GpuFence createFence() {
    long serial = call(FENCE);
    return new GpuFence() {
      public boolean awaitCompletion(long timeout) {
        if (timeout == NO_TIMEOUT) return call(WAIT, serial) != 0;
        long start = System.nanoTime();
        while (call(POLL, serial) == 0) {
          long left = timeout - (System.nanoTime() - start);
          if (left <= 0) return false;
          java.util.concurrent.locks.LockSupport.parkNanos(Math.min(left, 50000L));
        }
        return true;
      }

      public void close() {}
    };
  }

  // Timestamp pools always report unavailable.
  public void writeTimestamp(GpuQueryPool pool, int i) {}

  record TexelKey(GpuBufferSlice slice, GpuFormat format) {}

  final Map<TexelKey, Long> texels = new HashMap<>();
  Pipeline pipeline;
  GpuBuffer index;
  IndexType type;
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

  /** Hands Metal what changed since the last draw. Returns Metal's name for the kind of shape. */
  private int bind() {
    var info = pipeline.info;
    int mode =
        switch (info.primitiveTopology()) {
          case TRIANGLE_FAN, QUADS, TRIANGLES, LINES -> 3;
          case TRIANGLE_STRIP -> 4;
          case POINTS -> 0;
          case DEBUG_LINES -> 1;
          case DEBUG_LINE_STRIP -> 2;
          default -> throw new UnsupportedOperationException(info.name());
        };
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
      command(BIND_BUFFER, constants, Pipeline.PUSH_CONSTANTS, 1);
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

  void draw(boolean indexed, int n, int instances, int first, int base, int start) {
    var info = pipeline.info;
    // Metal has no triangle fan. Preserve the center and winding.
    ByteBuffer indices = indexed ? data(index.slice()).order(ByteOrder.nativeOrder()) : null;
    int width = indexed ? type.bytes : 0;
    if (info.primitiveTopology() == PrimitiveTopology.TRIANGLE_FAN) {
      if (n < 3) return;
      int count = Math.multiplyExact(n - 2, 3);
      var expanded = arena.take(4L * count, 4);
      for (int j = 1; j < n - 1; j++) {
        for (int k : new int[] {0, j, j + 1}) {
          int pos = first + k;
          expanded.putInt(
              !indexed
                  ? pos
                  : width == 2
                      ? Short.toUnsignedInt(indices.getShort(pos * 2))
                      : indices.getInt(pos * 4));
        }
      }
      indices = expanded.flip();
      width = 4;
      n = count;
      first = 0;
    }
    int mode = bind();

    // Chunk draws share a large index arena. Draw from its device copy, or
    // copy only the referenced range of a transient or mapped buffer.
    if (indices != null) {
      if (n == 0) return;
      long stored =
          info.primitiveTopology() == PrimitiveTopology.TRIANGLE_FAN
              ? 0
              : ((Metal.Buffer) index).stored();
      if (stored != 0) {
        call(DRAW_STORED, mode, n, instances, first, base, start, width, stored);
        return;
      }
      indices = indices.slice(Math.multiplyExact(first, width), Math.multiplyExact(n, width));
      first = 0;
    }
    command(DRAW, indices, mode, n, instances, first, base, start, width);
  }

  public void drawIndexed(int n, int i, int first, int base, int start) {
    draw(true, n, i, first, base, start);
  }

  public void draw(int n, int i, int first, int start) {
    draw(false, n, i, first, 0, start);
  }

  /** One of many draws: the first index or vertex, how many, and what is added to each index. */
  private interface Draws {
    int get(int draw, int part);
  }

  private static final int FIRST = 0, COUNT = 1, BASE = 2;

  // One call into the native library for all of them. Sodium draws its terrain this way.
  private void many(boolean indexed, int n, int instances, int start, Draws draws) {
    if (n == 0) return;
    long stored = indexed ? ((Metal.Buffer) index).stored() : 0;
    if (pipeline.info.primitiveTopology() == PrimitiveTopology.TRIANGLE_FAN
        || indexed && stored == 0) {
      for (int i = 0; i < n; i++)
        draw(
            indexed, draws.get(i, COUNT), instances, draws.get(i, FIRST), draws.get(i, BASE), start);
      return;
    }
    int mode = bind();
    var list = arena.take(12L * n, 4);
    for (int i = 0; i < n; i++)
      list.putInt(draws.get(i, FIRST)).putInt(draws.get(i, COUNT)).putInt(draws.get(i, BASE));
    command(DRAW_MANY, list.flip(), mode, instances, start, indexed ? type.bytes : 0, stored);
  }

  public void multiDrawIndexed(IntBuffer b, int i, int f, int n) {
    int at = b.position();
    many(true, n, i, f, (draw, part) -> b.get(at + 3 * draw + part));
  }

  // The offsets are in bytes here.
  public void multiDrawIndexed(PointerBuffer b, IntBuffer c, IntBuffer v, int n) {
    int at = b.position(), counts = c.position(), bases = v.position(), width = type.bytes;
    many(
        true,
        n,
        1,
        0,
        (draw, part) ->
            switch (part) {
              case FIRST -> Math.toIntExact(b.get(at + draw) / width);
              case COUNT -> c.get(counts + draw);
              default -> v.get(bases + draw);
            });
  }

  public void multiDraw(IntBuffer b, int i, int f, int n) {
    int at = b.position();
    many(false, n, i, f, (draw, part) -> part == BASE ? 0 : b.get(at + 2 * draw + part));
  }

  public void multiDraw(IntBuffer b, IntBuffer c, int n) {
    int at = b.position(), counts = c.position();
    many(
        false,
        n,
        1,
        0,
        (draw, part) ->
            part == FIRST ? b.get(at + draw) : part == COUNT ? c.get(counts + draw) : 0);
  }

  public void drawIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }

  public void drawIndexedIndirect(GpuBufferSlice b, int n) {
    throw new UnsupportedOperationException("Metal indirect draws are unavailable");
  }
}
