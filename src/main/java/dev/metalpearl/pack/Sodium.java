package dev.metalpearl.pack;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import dev.metalpearl.Hooks;
import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Direction;
import org.lwjgl.system.MemoryUtil;

/**
 * Sodium builds and draws the terrain itself, with 20 bytes for every corner of a face. While a pack
 * draws the world, 12 more follow them with what packs want to know: the block, its place, the side
 * and the color before shading. {@link Geometry} reads them again.
 *
 * <p>Sodium may not be installed, and another version may look different, so its classes are only
 * looked up by name. {@link #check} makes sure that everything is where it is expected.
 */
public final class Sodium {
  /** Bytes for every corner while a pack draws the world, and what Sodium itself writes. */
  static final int WIDE = 32, OWN = 20;

  /** What Sodium hands its shaders with every region: where it is, two times and a number. */
  static final int PUSHED = 20;

  private static final String RENDER = "net.caffeinemc.mods.sodium.client.render.";
  private static final String FORMATS = RENDER + "chunk.vertex.format.";
  private static final String CORNER = FORMATS + "ChunkVertexEncoder$Vertex";

  /** Every class one of the mixins goes into. */
  private static final List<String> HOOKED =
      List.of(
          RENDER + "SodiumWorldRenderer",
          RENDER + "chunk.RenderSectionManager",
          RENDER + "chunk.compile.pipeline.BlockRenderer",
          "net.caffeinemc.mods.sodium.fabric.render.FluidRendererImpl",
          FORMATS + "ChunkMeshFormats",
          FORMATS + "impl.CompactChunkVertex",
          CORNER);

  /** Whether Sodium is there. */
  static final boolean on = FabricLoader.getInstance().isModLoaded("sodium");

  private static boolean checked;
  // Whether a pack wants the wide corners, and whether Sodium writes them.
  private static boolean wanted;
  private static volatile boolean wide;

  /** One corner of a face, which may be written long after its block was built. */
  public interface Corner {
    int metalpearl$block();

    int metalpearl$place();

    void metalpearl$belongs(int block, int place);
  }

  /** Sodium's description of its corners. A second one of the same kind describes the wide ones. */
  public interface Format {
    void metalpearl$widen();
  }

  private Sodium() {}

  static Class<?> type(String name) {
    try {
      return Class.forName(name, true, Sodium.class.getClassLoader());
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Sodium has no " + name, e);
    }
  }

  /** Finds a method that takes and returns plain objects in place of Sodium's own types. */
  static MethodHandle method(String owner, String name, Class<?>... plain) {
    for (var method : type(owner).getDeclaredMethods()) {
      if (!method.getName().equals(name) || method.isBridge()) continue;
      boolean fixed = Modifier.isStatic(method.getModifiers());
      var given = method.getParameterTypes();
      if (given.length != plain.length - 1) continue;
      boolean fits = true;
      for (int i = 0; i < given.length; i++)
        fits &= given[i] == plain[i + 1] || !given[i].isPrimitive() && plain[i + 1] == Object.class;
      if (!fits) continue;
      try {
        method.setAccessible(true);
        var types = new ArrayList<>(Arrays.asList(plain).subList(1, plain.length));
        if (!fixed) types.addFirst(Object.class);
        return MethodHandles.lookup()
            .unreflect(method)
            .asType(MethodType.methodType(plain[0], types));
      } catch (IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    }
    throw new IllegalStateException("Sodium has no " + owner + "." + name);
  }

  static MethodHandle field(String owner, String name, Class<?> plain) {
    try {
      var field = type(owner).getDeclaredField(name);
      field.setAccessible(true);
      var getter = MethodHandles.lookup().unreflectGetter(field);
      return getter.asType(
          Modifier.isStatic(field.getModifiers())
              ? MethodType.methodType(plain)
              : MethodType.methodType(plain, Object.class));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Sodium has no " + owner + "." + name, e);
    }
  }

  static RuntimeException thrown(Throwable e) {
    if (e instanceof Error error) throw error;
    return e instanceof RuntimeException usual ? usual : new IllegalStateException(e);
  }

  /** Only loaded once a pack wants wide corners. */
  private static final class Parts {
    static final MethodHandle COLOR = field(CORNER, "color", int.class);
    static final MethodHandle SHADE = field(CORNER, "ao", float.class);
    static final MethodHandle RELOAD = method(RENDER + "SodiumWorldRenderer", "reload", void.class);
    static final MethodHandle DISTANCE =
        method(RENDER + "chunk.RenderSectionManager", "getRenderDistance", float.class);
    static final String QUAD = RENDER + "model.QuadViewImpl";
    static final MethodHandle PRETENDED = method(QUAD, "shadeDirectionOverride", Direction.class);
    static final MethodHandle LIGHT = method(QUAD, "sodium$getLightFace", Direction.class);
    static final VertexFormat FORMAT = padded();
    // The order matters: the wide ones are made from Sodium's own.
    static final MethodHandle WRITE = write();
    static final Object WRITER = writer();
    static final Object TYPE = type();

    private static VertexFormat padded() {
      try {
        var usual = (VertexFormat) field(FORMATS + "impl.CompactChunkVertex", "VERTEX_FORMAT", Object.class).invoke();
        var out = VertexFormat.builder(usual.getStepRate());
        for (var element : usual.getElements()) out.addAttribute(element.name(), element.format());
        // Sodium's own shader reads by name and passes over this.
        out.addAttribute("mp_Block", GpuFormat.RGB32_UINT);
        var wide = out.build();
        for (var element : usual.getElements())
          if (!wide.getElements().contains(element))
            throw new IllegalStateException("There is a gap before " + element.name());
        return wide;
      } catch (Throwable e) {
        throw thrown(e);
      }
    }

    private static Object usual() {
      try {
        return Sodium.type(FORMATS + "impl.CompactChunkVertex").getConstructor().newInstance();
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }

    private static MethodHandle write() {
      var encoder =
          call(method(FORMATS + "impl.CompactChunkVertex", "getEncoder", Object.class), usual());
      return method(
              FORMATS + "ChunkVertexEncoder",
              "write", long.class, long.class, int.class, Object.class, int.class)
          .bindTo(encoder);
    }

    private static Object writer() {
      try {
        var wide =
            MethodHandles.lookup()
                .findStatic(
                    Sodium.class,
                    "write",
                    MethodType.methodType(
                        long.class, long.class, int.class, Object[].class, int.class));
        return MethodHandleProxies.asInterfaceInstance(
            Sodium.type(FORMATS + "ChunkVertexEncoder"), wide);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }

    private static Object type() {
      var out = usual();
      ((Format) out).metalpearl$widen();
      return out;
    }
  }

  /** The format of wide corners. */
  public static VertexFormat format() {
    return Parts.FORMAT;
  }

  /** What writes wide corners. */
  public static Object writer() {
    return Parts.WRITER;
  }

  /** What Sodium shall write from now on, or null for its own choice. */
  public static Object current() {
    return wide ? Parts.TYPE : null;
  }

  /** Whether Sodium writes what packs read, which is while a pack draws the world. */
  public static boolean wide() {
    return wide;
  }

  /** A pack that draws the world goes on or off. */
  static void want(boolean now) {
    wanted = now;
  }

  /** Sodium is about to look after its terrain. It starts over when its corners change. */
  public static void frame(Object renderer) {
    if (wanted == wide) return;
    wide = wanted;
    try {
      Parts.RELOAD.invokeExact(renderer);
    } catch (Throwable e) {
      throw thrown(e);
    }
  }

  /** How far Sodium draws when nothing hides in fog. */
  public static float distance(Object manager) {
    try {
      return (float) Parts.DISTANCE.invokeExact(manager);
    } catch (Throwable e) {
      throw thrown(e);
    }
  }

  /** The side of the block being built that comes next. */
  public static void side(Object quad) {
    if (!wide) return;
    try {
      var pretended = (Direction) Parts.PRETENDED.invokeExact(quad);
      Tags.block()[2] =
          Tags.side(pretended == null ? (Direction) Parts.LIGHT.invokeExact(quad) : pretended);
    } catch (Throwable e) {
      throw thrown(e);
    }
  }

  /**
   * Has Sodium write the four corners of a face, moves them apart and fills the space between them.
   *
   * @return where the wide corners stop
   */
  private static long write(long start, int material, Object[] corners, int section) {
    int[] now = Tags.block();
    int block = 0, place = 0;
    // A corner made by cutting up a face may not know its block, but the others do.
    for (var corner : corners) {
      var known = (Corner) corner;
      if (known.metalpearl$block() == 0) continue;
      block = known.metalpearl$block();
      place = known.metalpearl$place();
      break;
    }
    if (block == 0) {
      block = packed(now);
      place = now[1];
    }
    try {
      long end = (long) Parts.WRITE.invokeExact(start, material, (Object) corners, section);
      // The last one goes first, so that nothing is lost.
      for (int i = 3; i >= 0; i--) {
        long from = start + i * OWN, to = start + i * WIDE;
        long first = MemoryUtil.memGetLong(from), second = MemoryUtil.memGetLong(from + 8);
        int light = MemoryUtil.memGetInt(from + 16);
        MemoryUtil.memPutLong(to, first);
        MemoryUtil.memPutLong(to + 8, second);
        MemoryUtil.memPutInt(to + 16, light);
        var corner = corners[i];
        MemoryUtil.memPutInt(to + 20, block | i << 26);
        MemoryUtil.memPutInt(to + 24, place);
        float shade = (float) Parts.SHADE.invokeExact(corner);
        MemoryUtil.memPutInt(
            to + 28,
            (int) Parts.COLOR.invokeExact(corner) & 0xffffff
                | Math.clamp(Math.round(shade * 255), 0, 255) << 24);
      }
    } catch (Throwable e) {
      throw thrown(e);
    }
    return start + 4 * WIDE;
  }

  /** The block in 26 bits, two free ones for the corner, the side, and whether it is a liquid. */
  private static int packed(int[] block) {
    return block[0] & 0x83ffffff | block[2] << 28;
  }

  /**
   * Sodium keeps copies of see-through faces and may cut them up when all blocks are done. They still
   * belong to the block that is being built now.
   */
  public static void copied(Corner from, Corner to) {
    if (!wide) return;
    if (from.metalpearl$block() != 0) {
      to.metalpearl$belongs(from.metalpearl$block(), from.metalpearl$place());
      return;
    }
    var now = Tags.block();
    to.metalpearl$belongs(packed(now), now[1]);
  }

  /** Whether Sodium's shaders are meant to draw with this. */
  static boolean draws(RenderPipeline pipeline) {
    return on && pipeline.getLocation().getNamespace().equals("sodium");
  }

  /** Refuses packs if this version of Sodium does not work the way this class expects. */
  static void check() throws PackException {
    if (!on || checked) return;
    try {
      // Loading them is when the hooks look for their places.
      HOOKED.forEach(Sodium::type);
      var missing = Hooks.missingInSodium();
      if (!missing.isEmpty()) throw new IllegalStateException("No place for " + missing);
      if (format().getVertexSize() != WIDE)
        throw new IllegalStateException("Corners take " + format().getVertexSize() + " bytes");
      probe();
      SodiumTerrain.check();
      checked = true;
    } catch (RuntimeException | LinkageError e) {
      throw new PackException(
          "This version of Sodium stores terrain in a way MetalPearl does not know yet. Remove Sodium"
              + " to use packs that draw the world ("
              + e.getMessage()
              + ")",
          e);
    }
  }

  /** Has Sodium write one face and compares every number with what the shader expects. */
  private static void probe() {
    var corners =
        (Object[]) call(method(CORNER, "uninitializedQuad", Object.class));
    float[][] places = {{1.5f, 2.25f, -3.125f}, {1.5f, 15, 8}, {16, 15, 8}, {16, 2.25f, -3.125f}};
    float[][] pictures = {{0.25f, 0.125f}, {0.25f, 0.5f}, {0.75f, 0.5f}, {0.75f, 0.125f}};
    long memory = MemoryUtil.nmemAllocChecked(4 * WIDE);
    try {
      for (int i = 0; i < 4; i++) {
        set(corners[i], "x", places[i][0]);
        set(corners[i], "y", places[i][1]);
        set(corners[i], "z", places[i][2]);
        set(corners[i], "color", 0xff302010);
        set(corners[i], "ao", 1f);
        set(corners[i], "u", pictures[i][0]);
        set(corners[i], "v", pictures[i][1]);
        set(corners[i], "light", 0x00500030);
      }
      long end = (long) Parts.WRITE.invokeExact(memory, 0, (Object) corners, 0xc9);
      if (end != memory + 4 * OWN) throw new IllegalStateException("A face takes " + (end - memory));
      for (int i = 0; i < 4; i++) {
        int high = 0, low = 0;
        for (int axis = 0; axis < 3; axis++) {
          int steps = (int) ((places[i][axis] + 8) * 32768);
          high |= steps >> 10 << axis * 10;
          low |= (steps & 1023) << axis * 10;
        }
        int picture = lean(pictures[i][0], 0.5f) | lean(pictures[i][1], 0.3125f) << 16;
        int[] expected = {high, low, 0xff302010, picture, 0xc9005838};
        for (int n = 0; n < expected.length; n++) {
          int found = MemoryUtil.memGetInt(memory + i * OWN + n * 4L);
          if (found != expected[n])
            throw new IllegalStateException(
                String.format("Corner %d has %08x at %d, not %08x", i, found, n, expected[n]));
        }
      }
    } catch (Throwable e) {
      throw thrown(e);
    } finally {
      MemoryUtil.nmemFree(memory);
    }
  }

  /** Sodium moves the picture's edge one step inwards and notes the way in the highest bit. */
  private static int lean(float at, float middle) {
    int steps = (int) (at * 32768);
    return at < middle ? steps + 1 : steps - 1 | 0x8000;
  }

  private static void set(Object corner, String field, Object value)
      throws ReflectiveOperationException {
    corner.getClass().getField(field).set(corner, value);
  }

  static Object call(MethodHandle handle, Object... values) {
    try {
      return handle.invokeWithArguments(values);
    } catch (Throwable e) {
      throw thrown(e);
    }
  }
}
