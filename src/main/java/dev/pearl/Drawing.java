package dev.pearl;

import static dev.pearl.Metal.*;

import com.mojang.renderpearl.api.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.*;
import java.nio.*;
import org.joml.Vector4fc;
import org.lwjgl.PointerBuffer;

/** Copies, clears and draws. What is drawn with depends on the version of the game. */
abstract class Drawing {
  GpuBuffer index;
  IndexType type;

  /** The kind of shape the current pipeline draws. */
  abstract PrimitiveTopology shape();

  /** Hands Metal what changed since the last draw. Returns {@link #mode}. */
  abstract int bind();

  /** Metal's name for a kind of shape. */
  static int mode(PrimitiveTopology shape) {
    return switch (shape) {
      case TRIANGLE_FAN, QUADS, TRIANGLES, LINES -> 3;
      case TRIANGLE_STRIP -> 4;
      case POINTS -> 0;
      case DEBUG_LINES -> 1;
      case DEBUG_LINE_STRIP -> 2;
      default -> throw new UnsupportedOperationException("Shape " + shape);
    };
  }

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
  static final int CLEAR = 2, CLEAR_PART = 3;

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
        if (timeout < 0) return call(WAIT, serial) != 0;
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

  void draw(boolean indexed, int n, int instances, int first, int base, int start) {
    // Metal has no triangle fan. Preserve the center and winding.
    ByteBuffer indices = indexed ? data(index.slice()).order(ByteOrder.nativeOrder()) : null;
    int width = indexed ? type.bytes : 0;
    if (shape() == PrimitiveTopology.TRIANGLE_FAN) {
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
          shape() == PrimitiveTopology.TRIANGLE_FAN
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
    if (shape() == PrimitiveTopology.TRIANGLE_FAN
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
}
