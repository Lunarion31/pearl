package dev.pearl;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.*;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.*;
import com.mojang.blaze3d.vulkan.glsl.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.*;
import org.lwjgl.system.JNI;
import org.lwjgl.system.macosx.ObjCRuntime;
import org.slf4j.*;

/** The renderer Minecraft 26.2 talks to. */
public final class Metal extends Commands implements GpuBackend, GpuDeviceBackend {
  private static final Logger LOG = LoggerFactory.getLogger("Pearl");

  /** Counts the frames shown. */
  private static long frame;

  static native long command(int op, ByteBuffer data, long... args);

  /** Returns the native ABI number, a bar, and the default GPU's capabilities. */
  static native String describe();

  private ShaderSource source;
  private GlslCompiler compiler;
  private Encoder encoder;
  private static Metal current;
  private Object resources = new Object();

  /** The one the game uses. */
  static Metal current() {
    return current;
  }

  Encoder encoder() {
    return encoder;
  }

  /** Another one after every time the shaders are forgotten. */
  Object resources() {
    return resources;
  }

  public String getName() {
    return "Metal";
  }

  public void setWindowHints() {
    GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
  }

  public void handleWindowCreationErrors(GLFWErrorCapture.Error error)
      throws BackendCreationException {
    var why = error == null ? "" : ": GLFW error " + error.error();
    throw new BackendCreationException(
        "Cannot open a window for Metal" + why, BackendCreationException.Reason.GLFW_ERROR);
  }

  public GpuDevice createDevice(
      long window, ShaderSource source, GpuDebugOptions debug, Runnable criticalShaders)
      throws BackendCreationException {
    Startup.load();
    try {
      call(INIT);
    } catch (IllegalStateException e) {
      throw Startup.failed(Startup.Stage.DEVICE_CREATED, e);
    }
    this.source = source;
    compiler = new GlslCompiler();
    encoder = new Encoder(this);
    current = this;
    Startup.reached(Startup.Stage.DEVICE_CREATED);
    return new GpuDevice(this, criticalShaders);
  }

  public DeviceInfo getDeviceInfo() {
    return new DeviceInfo(
        "Apple Silicon",
        "Apple",
        "Metal",
        true,
        "Metal",
        1f,
        new DeviceLimits(1, 256, 16384, 1L << 30, 1 << 20, 8),
        new DeviceFeatures(false, true, true, false, false, true, true),
        Set.of(),
        new HintsAndWorkarounds(false, false),
        DeviceType.INTEGRATED);
  }

  public void close() {
    clearPipelineCache();
    compiler.close();
    call(SHUTDOWN);
    Startup.reached(Startup.Stage.CLOSED);
  }

  public List<String> getLastDebugMessages() {
    return List.of();
  }

  public boolean isDebuggingEnabled() {
    return "1".equals(System.getenv("MTL_DEBUG_LAYER"));
  }

  public long getTimestampNow() {
    return System.nanoTime();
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

  private static long send(long to, String message) {
    return JNI.invokePPP(to, ObjCRuntime.sel_getUid(message), SEND);
  }

  private static final long SEND = ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend");

  /** Gives the window a layer Metal can draw to. GLFW only does this for Vulkan. */
  public GpuSurfaceBackend createSurface(long window) {
    long view = GLFWNativeCocoa.glfwGetCocoaView(window);
    long layer = send(ObjCRuntime.objc_getClass("CAMetalLayer"), "layer");
    if (view == 0 || layer == 0) throw new IllegalStateException("No Metal layer for the window");
    JNI.invokePPPV(view, ObjCRuntime.sel_getUid("setLayer:"), layer, SEND);
    JNI.invokePPV(view, ObjCRuntime.sel_getUid("setWantsLayer:"), true, SEND);
    call(ATTACH, layer);
    return new GpuSurfaceBackend() {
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
      }
    };
  }

  static final class Buffer extends GpuBuffer {
    final ByteBuffer bytes;
    // Buffers without map access change only through encoder writes, so a device copy stays valid
    // across frames. Mapped ones get a copy once a whole frame went by without an open map. The
    // rest, such as rings that are filled every frame, is copied per draw.
    private final boolean keeps, mapped;
    private final Resource copy = new Resource();
    private int writers;
    // Changes with the contents.
    int version;
    private long changed = frame;

    /** Wraps transient memory, which the arena recycles. */
    Buffer(int flags, ByteBuffer bytes) {
      super(flags, bytes.capacity());
      this.bytes = bytes;
      keeps = false;
      mapped = true;
    }

    Buffer(int flags, long size) {
      super(flags, size);
      keeps = size > 0 && size % 4 == 0;
      mapped = (flags & (USAGE_MAP_READ | USAGE_MAP_WRITE)) != 0;
      bytes = alloc(size);
    }

    /** Returns the device copy, created from the current contents on first use, or 0. */
    long stored() {
      if (!keeps || mapped && (writers > 0 || changed == frame)) return 0;
      if (copy.get() == 0) copy.handle = command(BUFFER, bytes.duplicate().clear());
      return copy.handle;
    }

    /** Repeats a CPU-side write on the device copy, widened to four-byte blit alignment. */
    void wrote(long offset, long length) {
      version++;
      if (copy.handle == 0 || length == 0) return;
      int start = (int) offset & ~3;
      int end = (int) (offset + length + 3) & ~3;
      command(WRITE_BUFFER, bytes.slice(start, end - start), copy.handle, start);
    }

    public boolean isClosed() {
      return copy.isClosed();
    }

    public void close() {
      copy.close();
    }

    public GpuBufferSlice.MappedView map(long o, long l, boolean r, boolean w) {
      var view = bytes.slice((int) o, (int) l).order(ByteOrder.nativeOrder());
      if (!w) return new GpuBufferSlice.MappedView(slice(o, l), view, () -> {});
      writers++;
      version++;
      if (copy.handle != 0) call(RELEASE, copy.handle);
      copy.handle = 0;
      var open = new AtomicBoolean(true);
      return new GpuBufferSlice.MappedView(
          slice(o, l),
          view,
          () -> {
            if (!open.getAndSet(false)) return;
            writers--;
            version++;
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

  static final class Texture extends GpuTexture {
    private final Resource own = new Resource();

    Texture(String label, int u, GpuFormat f, int w, int h, int d, int m) {
      super(u, Objects.toString(label, "Metal texture"), f, w, h, d, m);
      own.handle = call(TEXTURE, pixel(f), w, h, d, m, u);
    }

    long get() {
      return own.get();
    }

    public void close() {
      own.close();
    }

    public boolean isClosed() {
      return own.isClosed();
    }
  }

  public GpuTexture createTexture(
      Supplier<String> label, int u, GpuFormat f, int w, int h, int d, int m) {
    return new Texture(label == null ? null : label.get(), u, f, w, h, d, m);
  }

  public GpuTexture createTexture(String label, int u, GpuFormat f, int w, int h, int d, int m) {
    return new Texture(label, u, f, w, h, d, m);
  }

  static Texture texture(String label, int u, GpuFormat f, int w, int h, int d, int m) {
    return new Texture(label, u, f, w, h, d, m);
  }

  static final class View extends GpuTextureView {
    private final Resource own = new Resource();

    View(GpuTexture t, int base, int count) {
      super(t, base, count);
      own.handle = call(VIEW, ((Texture) t).get(), base, count, t.getDepthOrLayers());
    }

    public void close() {
      own.close();
    }

    public boolean isClosed() {
      return own.isClosed();
    }
  }

  static long id(GpuTextureView v) {
    return ((View) v).own.get();
  }

  public GpuTextureView createTextureView(GpuTexture t) {
    return new View(t, 0, t.getMipLevels());
  }

  public GpuTextureView createTextureView(GpuTexture t, int base, int count) {
    return new View(t, base, count);
  }

  static final class Sampler extends GpuSampler {
    private final Resource own = new Resource();
    private final AddressMode u, v;
    private final FilterMode min, mag;
    private final int anisotropy;
    private final OptionalDouble lod;

    Sampler(
        AddressMode u,
        AddressMode v,
        FilterMode min,
        FilterMode mag,
        int anisotropy,
        OptionalDouble lod,
        boolean compare) {
      this.u = u;
      this.v = v;
      this.min = min;
      this.mag = mag;
      this.anisotropy = anisotropy;
      this.lod = lod;
      own.handle =
          call(
              SAMPLER,
              u.ordinal(),
              v.ordinal(),
              min.ordinal(),
              mag.ordinal(),
              (long) lod.orElse(1000),
              compare ? 1 : 0);
    }

    long get() {
      return own.get();
    }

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
      return anisotropy;
    }

    public OptionalDouble getMaxLod() {
      return lod;
    }

    public void close() {
      own.close();
    }
  }

  public GpuSampler createSampler(
      AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int a, OptionalDouble lod) {
    return new Sampler(u, v, min, mag, a, lod, false);
  }

  public CommandEncoderBackend createCommandEncoder() {
    return encoder;
  }

  private record Shader(Identifier id, ShaderType type, ShaderDefines defines) {}

  // The game hands over shaders as text, by name, and asks to forget them when resources reload.
  private final Map<Shader, IntermediaryShaderModule> shaders = new HashMap<>();
  private final Map<RenderPipeline, Pipeline> pipelines = new IdentityHashMap<>();

  private IntermediaryShaderModule shader(Shader shader, ShaderSource from)
      throws ShaderCompileException {
    var known = shaders.get(shader);
    if (known != null) return known;
    var text = from.get(shader.id, shader.type);
    if (text == null) throw new ShaderCompileException("There is no " + shader.id);
    var name = shader.id.toDebugFileName();
    text = GlslPreprocessor.injectDefines(text, shader.defines);
    if (shader.type == ShaderType.VERTEX) text = Corners.hide(shader.id, text);
    var made = compiler.createIntermediary(name, text, shader.type);
    shaders.put(shader, made);
    return made;
  }

  Pipeline pipeline(RenderPipeline info, ShaderSource from) {
    var known = pipelines.get(info);
    if (known != null) return known;
    Pipeline made;
    try {
      var defines = info.getShaderDefines();
      made =
          Pipeline.of(
              info,
              shader(new Shader(info.getVertexShader(), ShaderType.VERTEX, defines), from),
              shader(new Shader(info.getFragmentShader(), ShaderType.FRAGMENT, defines), from));
    } catch (ShaderCompileException e) {
      LOG.error("Cannot use {}: {}", info.getLocation(), e.getMessage());
      made = new Pipeline(info);
    }
    pipelines.put(info, made);
    return made;
  }

  Pipeline pipeline(RenderPipeline info) {
    return pipeline(info, source);
  }

  public CompiledRenderPipeline precompilePipeline(RenderPipeline info, ShaderSource custom) {
    return pipeline(info, custom == null ? source : custom);
  }

  public void clearPipelineCache() {
    resources = new Object();
    pipelines.values().forEach(Pipeline::close);
    pipelines.clear();
    shaders.values().forEach(IntermediaryShaderModule::close);
    shaders.clear();
  }
}
