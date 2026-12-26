package dev.metalpearl;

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
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

public final class Metal implements GpuBackend, GpuDeviceBackend {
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
  static final int MEMORY = 49, BIND_MEMORY = 50, PEEK = 51;

  /** Counts the frames shown. */
  private static long frame;

  /** Texture uses the game has no name for: a depth instead of layers, and writes by shaders. */
  static final int USAGE_VOLUME = 1 << 30, USAGE_SHADER_WRITE = 1 << 29;

  static native long command(int op, ByteBuffer data, long... args);

  /** Returns the native ABI number, a bar, and the default GPU's capabilities. */
  static native String describe();

  static long call(int op, long... args) {
    return command(op, null, args);
  }

  public String getName() {
    return "Metal";
  }

  public void loadLibrary() throws BackendCreationException {
    Startup.load();
  }

  public void unloadLibrary() {}

  public long createWindow(String name, int w, int h, long flags) {
    return SDL_CreateWindow(name, w, h, flags | SDL_WINDOW_METAL);
  }

  public GpuDevice createDevice(String name, int version, GpuDebugOptions debug)
      throws BackendCreationException {
    try {
      call(INIT);
    } catch (IllegalStateException e) {
      throw Startup.failed(Startup.Stage.DEVICE_CREATED, e);
    }
    Startup.reached(Startup.Stage.DEVICE_CREATED);
    return new FrontendGpuDevice(this, debug);
  }

  public DeviceInfo getDeviceInfo() {
    return new DeviceInfo(
        "Apple Silicon",
        "Apple",
        "Metal",
        true,
        "Metal",
        1f,
        new DeviceLimits(1, 256, 16384, 1L << 30, 1 << 20, 0, 16777216),
        new DeviceFeatures(false, false, false, true, true, false, false, true, true),
        Set.of(),
        new HintsAndWorkarounds(false, false, false, false),
        DeviceType.INTEGRATED);
  }

  public void close() {
    call(SHUTDOWN);
    Startup.reached(Startup.Stage.CLOSED);
  }

  public List<String> getLastDebugMessages() {
    return List.of();
  }

  public boolean isDebuggingEnabled() {
    return "1".equals(System.getenv("MTL_DEBUG_LAYER"));
  }

  public long getTimestampCalibrationOffset() {
    return 0;
  }

  public GpuQueryPool createTimestampQueryPool(int n) {
    return new GpuQueryPool() {
      public int size() {
        return n;
      }

      public OptionalLong getValue(int i) {
        return OptionalLong.empty();
      }

      public OptionalLong[] getValues(int i, int count) {
        var out = new OptionalLong[count];
        Arrays.fill(out, OptionalLong.empty());
        return out;
      }

      public void close() {}
    };
  }

  public GpuSurfaceBackend createSurface(long window, BooleanSupplier iconified, boolean dxgi) {
    long view = SDL_Metal_CreateView(window);
    if (view == 0) throw new IllegalStateException(SDL_GetError());
    long layer = SDL_Metal_GetLayer(view);
    if (layer == 0) throw new IllegalStateException(SDL_GetError());
    call(ATTACH, layer);
    return new GpuSurfaceBackend() {
      public boolean isDXGI() {
        return false;
      }

      public boolean isSuboptimal() {
        return false;
      }

      public Collection<GpuSurface.PresentMode> supportedPresentModes() {
        return List.of(GpuSurface.PresentMode.FIFO, GpuSurface.PresentMode.IMMEDIATE);
      }

      public void configure(GpuSurface.Configuration c) {
        call(
            CONFIGURE,
            c.width(),
            c.height(),
            c.presentMode() == GpuSurface.PresentMode.FIFO ? 1 : 0);
      }

      public void acquireNextTexture() throws SurfaceException {
        // Minecraft skips the frame and reconfigures the surface.
        if (call(ACQUIRE) == 0) throw new SurfaceException("No Metal drawable available");
      }

      public void blitFromTexture(CommandEncoderBackend e, GpuTextureView v) {
        call(BLIT, id(v));
      }

      public void present() {
        call(PRESENT);
        frame++;
        Startup.presented();
      }

      public void close() {
        call(DETACH);
        SDL_Metal_DestroyView(view);
      }
    };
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

  static class Buffer extends Resource implements GpuBuffer {
    final int flags;
    final ByteBuffer bytes;
    // Buffers without map access change only through encoder writes, so a device copy stays valid
    // across frames. Mapped ones get a copy once a whole frame went by without an open map. The
    // rest, such as rings that are filled every frame, is copied per draw.
    private final boolean keeps, mapped;
    private int writers;
    private long changed = frame;

    /** Wraps transient memory, which the arena recycles. */
    Buffer(int flags, ByteBuffer bytes) {
      this.flags = flags;
      this.bytes = bytes;
      keeps = false;
      mapped = true;
    }

    Buffer(int flags, long size) {
      this.flags = flags;
      keeps = size > 0 && size % 4 == 0;
      mapped = (flags & (USAGE_MAP_READ | USAGE_MAP_WRITE)) != 0;
      bytes = alloc(size);
    }

    /** Returns the device copy, created from the current contents on first use, or 0. */
    long stored() {
      if (!keeps || mapped && (writers > 0 || changed == frame)) return 0;
      if (get() == 0) handle = command(BUFFER, bytes.duplicate().clear());
      return handle;
    }

    /** Repeats a CPU-side write on the device copy, widened to four-byte blit alignment. */
    void wrote(long offset, long length) {
      if (handle == 0 || length == 0) return;
      int start = (int) offset & ~3;
      int end = (int) (offset + length + 3) & ~3;
      command(WRITE_BUFFER, bytes.slice(start, end - start), handle, start);
    }

    public long size() {
      return bytes.capacity();
    }

    /** Shaders may read corners by themselves too, which packs do with Sodium's. */
    public int usage() {
      return (flags & USAGE_VERTEX) == 0 ? flags : flags | USAGE_UNIFORM_TEXEL_BUFFER;
    }

    public GpuBufferSlice.MappedView map(long o, long l, boolean r, boolean w) {
      var view = bytes.slice((int) o, (int) l).order(ByteOrder.nativeOrder());
      if (!w) return new GpuBufferSlice.MappedView(slice(o, l), view, () -> {});
      writers++;
      if (handle != 0) call(RELEASE, handle);
      handle = 0;
      var open = new AtomicBoolean(true);
      return new GpuBufferSlice.MappedView(
          slice(o, l),
          view,
          () -> {
            if (!open.getAndSet(false)) return;
            writers--;
            changed = frame;
          });
    }
  }

  static ByteBuffer data(GpuBufferSlice s) {
    return ((Buffer) s.buffer()).bytes.slice((int) s.offset(), (int) s.length());
  }

  public GpuBuffer createBuffer(Supplier<String> l, int u, long n) {
    return new Buffer(u, n);
  }

  public GpuBuffer createBuffer(Supplier<String> l, int u, ByteBuffer b) {
    var out = new Buffer(u, b.remaining());
    out.bytes.put(b.duplicate()).clear();
    return out;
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

  static class Texture extends Resource implements GpuTexture {
    String label;
    int u, w, h, d, m;
    GpuFormat f;

    public int usage() {
      return u;
    }

    public String getLabel() {
      return label;
    }

    public GpuFormat getFormat() {
      return f;
    }

    public int getWidth(int l) {
      return Math.max(1, w >> l);
    }

    public int getHeight(int l) {
      return Math.max(1, h >> l);
    }

    public int getDepthOrLayers() {
      return d;
    }

    public int getMipLevels() {
      return m;
    }
  }

  public GpuTexture createTexture(String label, int u, GpuFormat f, int w, int h, int d, int m) {
    return texture(label, u, f, w, h, d, m);
  }

  static Texture texture(String label, int u, GpuFormat f, int w, int h, int d, int m) {
    Texture t = new Texture();
    t.label = Objects.toString(label, "Metal texture");
    t.f = f;
    t.u = u;
    t.w = w;
    t.h = h;
    t.d = d;
    t.m = m;
    t.handle = call(TEXTURE, pixel(f), w, h, d, m, u);
    return t;
  }

  static class View extends Resource implements GpuTextureView {
    Texture t;
    int base, count;

    public GpuTexture texture() {
      return t;
    }

    public int baseMipLevel() {
      return base;
    }

    public int mipLevels() {
      return count;
    }

    public int getWidth(int m) {
      return t.getWidth(m + base);
    }

    public int getHeight(int m) {
      return t.getHeight(m + base);
    }
  }

  static long id(GpuTextureView v) {
    View x = (View) v;
    return x.get();
  }

  public GpuTextureView createTextureView(GpuTexture t, int base, int count) {
    return view(t, base, count);
  }

  static View view(GpuTexture t, int base, int count) {
    var v = new View();
    v.t = (Texture) t;
    v.base = base;
    v.count = count;

    v.handle = call(VIEW, v.t.get(), base, count, t.getDepthOrLayers());
    return v;
  }

  static class Sampler extends Resource implements GpuSampler {
    AddressMode u, v;
    FilterMode min, mag;
    int a;
    OptionalDouble lod;

    public AddressMode getAddressModeU() {
      return u;
    }

    public AddressMode getAddressModeV() {
      return v;
    }

    public FilterMode getMinFilter() {
      return min;
    }

    public FilterMode getMagFilter() {
      return mag;
    }

    public int getMaxAnisotropy() {
      return a;
    }

    public OptionalDouble getMaxLod() {
      return lod;
    }
  }

  public GpuSampler createSampler(
      AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int a, OptionalDouble lod) {
    return sampler(u, v, min, mag, a, lod, false);
  }

  static Sampler sampler(
      AddressMode u,
      AddressMode v,
      FilterMode min,
      FilterMode mag,
      int a,
      OptionalDouble lod,
      boolean compare) {
    var s = new Sampler();
    s.u = u;
    s.v = v;
    s.min = min;
    s.mag = mag;
    s.a = a;
    s.lod = lod;
    s.handle =
        call(
            SAMPLER,
            u.ordinal(),
            v.ordinal(),
            min.ordinal(),
            mag.ordinal(),
            (long) lod.orElse(1000),
            compare ? 1 : 0);
    return s;
  }

  public CommandEncoderBackend createCommandEncoder() {
    return new Encoder();
  }

  public BackendRenderPipeline.Pending compilePipeline(CompiledRenderPipeline.CreateInfo info) {
    var p = new Pipeline(info);
    return () -> p;
  }
}
