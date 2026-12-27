package dev.pearl;

import com.mojang.renderpearl.api.GpuFormat;
import java.nio.*;

/** What the native library understands. The same for every version of the game. */
abstract class Commands {
  static final int INIT = 0;
  static final int SHUTDOWN = 1;
  static final int ATTACH = 2;
  static final int CONFIGURE = 3;
  static final int ACQUIRE = 4;
  static final int BLIT = 5;
  static final int PRESENT = 6;
  static final int DETACH = 7;
  static final int RELEASE = 8;
  static final int TEXTURE = 9;
  static final int VIEW = 10;
  static final int SAMPLER = 11;
  static final int SHADER = 12;
  static final int LAYOUT = 13;
  static final int ATTRIBUTE = 14;
  static final int BLEND = 15;
  static final int PIPELINE = 16;
  static final int SUBMIT = 17;
  static final int ATTACHMENT = 18;
  static final int BEGIN_PASS = 19;
  static final int END_PASS = 20;
  static final int UPLOAD = 21;
  static final int READBACK = 22;
  static final int COPY = 23;
  static final int VIEWPORT = 24;
  static final int SCISSOR = 25;
  static final int RESET_SCISSOR = 26;
  static final int BIND_PIPELINE = 27;
  static final int BIND_BUFFER = 28;
  static final int BIND_TEXTURE = 29;
  static final int DRAW = 30, FENCE = 31, POLL = 32, WAIT = 33;
  static final int BUFFER = 34, WRITE_BUFFER = 35, BIND_TEXELS = 36, DRAW_STORED = 37;
  static final int COLOR_TARGET = 38, MIPMAPS = 39;
  static final int COMPUTE = 40, BEGIN_COMPUTE = 41, COMPUTE_TEXTURE = 42, DISPATCH = 43;
  static final int CLEAR_AREA = 44;
  static final int DRAW_MANY = 45;
  static final int BIND_STORED = 46;
  static final int WIPE = 47, REHEARSE = 48;
  static final int MEMORY = 49, BIND_MEMORY = 50, PEEK = 51, LEAVE_PASS = 52;

  /** Texture uses the game has no name for: a depth instead of layers, and writes by shaders. */
  static final int USAGE_VOLUME = 1 << 30, USAGE_SHADER_WRITE = 1 << 29;

  static long call(int op, long... args) {
    return Metal.command(op, null, args);
  }

  static class Resource implements AutoCloseable {
    long handle;
    boolean closed;

    public void close() {
      if (!closed && handle != 0) call(RELEASE, handle);
      closed = true;
    }

    public boolean isClosed() {
      return closed;
    }

    long get() {
      if (closed) throw new IllegalStateException("Retired Metal resource " + getClass());
      return handle;
    }
  }

  static ByteBuffer alloc(long size) {
    return ByteBuffer.allocateDirect(Math.toIntExact(size)).order(ByteOrder.nativeOrder());
  }

  static int pixel(GpuFormat f) {
    return switch (f) {
      case RGBA8_UNORM -> 70;
      case R8_UNORM -> 10;
      case RG8_UNORM -> 30;
      case D32_FLOAT -> 252;
      case D32_FLOAT_S8_UINT -> 260;
      case RGBA16_FLOAT -> 115;
      case R32_FLOAT -> 55;
      case RGBA32_FLOAT -> 125;
      case RG11B10_FLOAT -> 92;
      // Only shader packs ask for these.
      case R8_SNORM -> 12;
      case R16_SNORM -> 22;
      case RG8_SNORM -> 32;
      case RG16_SNORM -> 62;
      case RGBA8_SNORM -> 72;
      case RGBA16_SNORM -> 112;
      case R16_UNORM -> 20;
      case R16_FLOAT -> 25;
      case RG16_UNORM -> 60;
      case RG16_FLOAT -> 65;
      case RGB10A2_UNORM -> 90;
      case RG32_FLOAT -> 105;
      case RGBA16_UNORM -> 110;
      case R8_UINT -> 13;
      case R8_SINT -> 14;
      case R16_UINT -> 23;
      case R16_SINT -> 24;
      case RG8_UINT -> 33;
      case RG8_SINT -> 34;
      case R32_UINT -> 53;
      case R32_SINT -> 54;
      case RG16_UINT -> 63;
      case RG16_SINT -> 64;
      case RGBA8_UINT -> 73;
      case RGBA8_SINT -> 74;
      case RG32_UINT -> 103;
      case RG32_SINT -> 104;
      case RGBA16_UINT -> 113;
      case RGBA16_SINT -> 114;
      case RGBA32_UINT -> 123;
      case RGBA32_SINT -> 124;
      default -> throw new UnsupportedOperationException("Metal texture " + f);
    };
  }
}
