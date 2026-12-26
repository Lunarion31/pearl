package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.frontend.shaders.PipelineValidator;
import com.mojang.renderpearl.util.*;
import dev.pearl.*;
import java.nio.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.IntStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import org.joml.*;
import org.lwjgl.system.MemoryUtil;

/** One loaded pack on the GPU: its pipelines, its color buffers and their history. */
final class PackRenderer implements AutoCloseable {
  private static final int NOISE = 256;
  private static final long WARM_NANOS = 8_000_000;
  private static final String SOLID = "depthtex1";
  private static final String BARE = "depthtex2";

  private static final String COPY =
      """
      uniform sampler2D colortex0;
      varying vec2 texcoord;
      void main() { gl_FragColor = texture2D(colortex0, texcoord); }
      """;
  // Minecraft stores 1 at the camera and 0 far away. Packs expect the opposite.
  private static final String DEPTH =
      """
      uniform sampler2D depthtex0;
      varying vec2 texcoord;
      void main() { gl_FragColor = vec4(1.0 - texture2D(depthtex0, texcoord).r); }
      """;

  private static final String SAME_DEPTH = DEPTH.replace("1.0 - ", "");

  /**
   * @param stage where the pack's own pictures for this pass are, see {@link Textures#stage}. Our
   *     own passes have none.
   * @param written buffers the stage has written before, so no picture takes their place
   */
  private record Pass(
      Program program,
      String stage,
      Set<Integer> written,
      RenderPassLayout layout,
      CompiledRenderPipeline pipeline,
      Compute compute) {
    Pass after(Set<Integer> written) {
      return new Pass(program, stage, written, layout, pipeline, compute);
    }
  }

  /** What a pack may sample that has no real contents: unused shadow colors, plain materials. */
  private static final Map<String, Vector4f> BLANK =
      Map.of(
          "shadowcolor", new Vector4f(1),
          "normals", new Vector4f(0.5f, 0.5f, 1, 1),
          "specular", new Vector4f(0),
          Program.WHITE + "gtexture", new Vector4f(1),
          Program.WHITE + "tex", new Vector4f(1));

  final Pack pack;
  private final Frame frame;
  private final ByteBuffer values;
  private final List<Pass> passes = new ArrayList<>();
  private final Map<Integer, ColorBuffer> buffers = new TreeMap<>();
  // The pack's own images, in the order of its rules.
  private final List<Image> stores = new ArrayList<>();
  // The memory its programs share, by slot. Some of it follows the size of the screen.
  private final Map<Integer, Memory> memory = new TreeMap<>();
  // What the programs of the world and of the shadow map use without a sampler.
  private final Set<Integer> worldImages, shadowImages, worldMemory, shadowMemory;
  private boolean unset = true;
  private final Map<String, Image> blanks = new HashMap<>();
  private final Map<Textures.Picture, Image> pictures = new IdentityHashMap<>();
  // The game's own textures. It may replace them, so they are looked up for each frame.
  private final Map<Textures.Picture, TextureViewAndSampler> borrowed = new IdentityHashMap<>();
  private final GpuBuffer uniforms;
  private final GpuBuffer handUniforms;
  private final GpuBuffer screenUniforms;
  private final GpuBuffer shadowUniforms;
  private final GpuBuffer blocks;
  private final GpuBuffer tags = texels("Shader pack tags", Tags.COUNT * 16);
  private int tagsVersion = -1;
  private final Image noise = noise();
  private final Map<FilterMode, GpuSampler> comparing = new EnumMap<>(FilterMode.class);
  private final Set<String> worldSamplers = new TreeSet<>();
  private final Set<String> shadowSamplers = new TreeSet<>();
  /** Buffers the world's programs both read and draw to. */
  private final Set<Integer> shared = new TreeSet<>();
  private final boolean begins, prepares;
  final boolean defers;
  /** The pack leaves lines to the game, so they go on top of what the deferred passes made. */
  final boolean lateLines;
  private static final Set<String> SEPARATE =
      Set.of("gbuffers_entities_translucent", "gbuffers_block_translucent");
  /** Mobs, blocks and text with see-through parts come after the deferred passes. */
  final boolean separate;
  private final boolean readsSolidDepth, readsBareDepth;

  /** The pack draws pistons' blocks and falling sand with its own shaders. */
  final boolean movingBlocks;
  final boolean blockEntities;

  /** Those blocks also come without the game's darker sides. */
  final boolean plainSides;

  /** The pack draws the sky with its own shaders, below the horizon too. */
  final boolean wholeSky;

  /** The pack reads what terrain faces belong to, for the picture or for shadows. */
  final boolean drawsTerrain;

  /** When this pack wants particles, see {@link Rules#particles}. */
  final String particles;

  private WorldPipelines world;
  private Shadows shadows;
  private Hands hands;
  private WorldPass worldPass;
  private Pass copy, reverseDepth, copyDepth;
  private Focus focus;
  // Everything, the same before see-through things, and that before the hand.
  private Image depth, solidDepth, bareDepth;
  private boolean solidTaken;
  // What the game would tell its terrain shader. Sodium has no use for it.
  private GpuBufferSlice sodiumView;
  private final Matrix4f hand = new Matrix4f();
  private int width, height;

  /**
   * @param made belongs to the renderer from now on, unless this fails
   */
  PackRenderer(Pack pack, GpuFormat screen, Rehearsal.Made made) throws PackException {
    this.pack = pack;
    frame = new Frame(pack);
    int size = pack.rules().values().size();
    values = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
    uniforms = uniforms(size);
    handUniforms = uniforms(size);
    screenUniforms = uniforms(size);
    shadowUniforms = uniforms(size);
    var states = new int[Block.BLOCK_STATE_REGISTRY.size() + 3 & ~3];
    Arrays.fill(states, Ids.UNKNOWN);
    pack.ids().blocks().forEach((state, id) -> states[state] = id);
    blocks = texels("Shader pack blocks", states.length * 4);
    write(blocks, states);
    write(tags, Tags.table());
    var far = new Image("Shader pack blank shadow", GpuFormat.D32_FLOAT, 1, 1);
    far.clearDepth(1);
    blanks.put("shadow", far);
    for (var filter : FilterMode.values()) comparing.put(filter, Warm.comparing(filter));
    for (var whole : Map.of("u", GpuFormat.RGBA8_UINT, "i", GpuFormat.RGBA8_SINT).entrySet()) {
      var image = new Image("Shader pack blank numbers", whole.getValue(), 1, 1);
      image.clear(1);
      blanks.put(whole.getKey(), image);
    }
    BLANK.forEach(
        (name, color) -> {
          var image = new Image("Shader pack blank " + name, GpuFormat.RGBA8_UNORM, 1, 1);
          image.clear(color);
          blanks.put(name, image);
        });
    // The game binds these itself.
    var bound = Set.of("gtexture", "tex", Program.OVERLAY, Program.GLINT, Program.DISSOLVE);
    worldSamplers.addAll(samplers(pack.world()));
    if (pack.shadow() != null) shadowSamplers.addAll(samplers(pack.shadow().casters()));
    // What has to be there, because the pack brings nothing in its place.
    var textures = pack.rules().textures();
    var needed = new TreeSet<String>();
    pack.world().programs().values().forEach(p -> needed.addAll(textures.others(p)));
    var read = new TreeSet<>(needed);
    pack.passes().forEach(p -> read.addAll(textures.others(p)));
    worldSamplers.removeAll(bound);
    shadowSamplers.removeAll(bound);
    for (var name : worldSamplers)
      if (pack.world().attached().contains(Pack.buffer(name))
          && textures.find(Textures.WORLD, name) == null) shared.add(Pack.buffer(name));
    worldImages = slots(pack.world(), Program::images);
    worldMemory = slots(pack.world(), Program::buffers);
    var casters = pack.shadow() == null ? null : pack.shadow().casters();
    shadowImages = casters == null ? Set.of() : slots(casters, Program::images);
    shadowMemory = casters == null ? Set.of() : slots(casters, Program::buffers);
    begins = has("begin");
    prepares = begins || has("prepare");
    defers = has("deferred");
    separate = defers && pack.world().names().stream().anyMatch(SEPARATE::contains);
    lateLines = defers && !pack.world().covers(Geometry.Kind.LINE);
    particles = pack.rules().particles(defers);
    readsBareDepth = read.contains(BARE);
    // The world and the deferred passes run before there is anything else.
    readsSolidDepth =
        read.contains(SOLID)
            || needed.stream().anyMatch(s -> Pack.depth(s) && !s.equals(BARE))
            || pack.passes().stream()
                .filter(p -> Pack.group(p.name()).equals("deferred"))
                .flatMap(p -> textures.others(p).stream())
                .anyMatch(s -> Pack.depth(s) && !s.equals(BARE));
    movingBlocks = pack.world().covers(Geometry.Kind.BLOCK);
    blockEntities =
        BlockEntities.pipelines().stream().allMatch(p -> pack.world().find(p, Place.WORLD) != null);
    wholeSky = pack.world().covers(Geometry.Kind.SKY);
    drawsTerrain =
        pack.shadow() != null
            || pack.world().programs().keySet().stream()
                .anyMatch(use -> use.geometry().kind() == Geometry.Kind.TERRAIN);
    plainSides = movingBlocks && !pack.rules().on("oldLighting");
    var programs = new ArrayList<>(pack.passes());
    programs.addAll(pack.world().programs().values());
    if (pack.shadow() != null) programs.addAll(pack.shadow().casters().programs().values());
    try {
      for (var program : programs) {
        for (var picture : textures.of(program)) {
          if (picture.game() == null) pictures.computeIfAbsent(picture, PackRenderer::image);
          else if (!borrowed.containsKey(picture)) borrowed.put(picture, borrow(picture));
        }
        for (var name : program.samplers().keySet())
          if (name.startsWith(Program.MISSING)) blanks.computeIfAbsent(name, PackRenderer::blank);
        for (int slot : program.buffers())
          if (!memory.containsKey(slot)) memory.put(slot, memory(slot, 1, 1));
      }
      var first = pack.targets().get(0).format();
      if (!Formats.whole(first))
        copy = pass(Program.internal("copy color", COPY), "", List.of(first), true, NO_BLEND);
      reverseDepth =
          pass(
              Program.internal("reverse depth", DEPTH),
              "",
              List.of(GpuFormat.R32_FLOAT),
              true,
              NO_BLEND);
      if (pack.shadow() != null && pack.light().smaller().stream().anyMatch(Pack::shadowDepth))
        copyDepth =
            pass(
                Program.internal("copy depth", SAME_DEPTH),
                "",
                List.of(GpuFormat.R32_FLOAT),
                true,
                NO_BLEND);
      if (pack.focuses()) focus = new Focus();
      var written = Textures.written(pack.passes());
      for (var program : pack.passes()) {
        var pass = program.compute() != null ? compute(program) : pass(pack, program, screen);
        passes.add(pass.after(written.get(passes.size())));
      }
      world = made.world() == null ? world(pack) : made.world();
      if (pack.shadow() != null)
        shadows =
            new Shadows(
                pack,
                made.shadow() == null ? Shadows.pipelines(pack) : made.shadow(),
                read,
                IntStream.range(0, Pack.SHADOW_COLORS).anyMatch(i -> writes(Store.SHADOWS + i)));
      if (passes.isEmpty() || !passes.getLast().program.name().equals("final"))
        passes.add(pass(Program.internal("final", COPY), "", List.of(screen), false, NO_BLEND));
    } catch (PackException | RuntimeException e) {
      close();
      throw e;
    }
  }

  static WorldPipelines world(Pack pack) {
    return new WorldPipelines(pack.world(), pack.targets(), pack.rules());
  }

  private boolean has(String group) {
    return pack.passes().stream().anyMatch(p -> Pack.group(p.name()).equals(group));
  }

  private static Set<Integer> slots(Pack.World world, Function<Program, Set<Integer>> of) {
    var out = new TreeSet<Integer>();
    world.programs().values().forEach(p -> out.addAll(of.apply(p)));
    return out;
  }

  // Shaders may ask for memory the pack gives no size for. OpenGL lets that pass.
  private static final Storage LITTLE = new Storage(1 << 16, 0, 0, null);

  private Memory memory(int slot, int width, int height) {
    var storage = pack.rules().storages().getOrDefault(slot, LITTLE);
    long size = storage.size(width, height);
    var out = new Memory(size == 0 ? LITTLE.bytes() : size + 15 & ~15L);
    if (storage.contents() != null && storage.contents().capacity() > 0)
      out.fill(storage.contents());
    return out;
  }

  /** Something for a texture that does not exist, by its type and name. */
  private static Image blank(String missing) {
    var words = missing.split(" ");
    var name = "Shader pack " + missing;
    var type = words[1];
    if (type.equals("sampler2DShadow")) {
      var out = new Image(name, GpuFormat.D32_FLOAT, 1, 1);
      out.clearDepth(1);
      return out;
    }
    var format =
        type.startsWith("u")
            ? GpuFormat.RGBA8_UINT
            : type.startsWith("i") ? GpuFormat.RGBA8_SINT : GpuFormat.RGBA8_UNORM;
    if (type.endsWith("3D"))
      return new Image(Warm.volume(name, format, 1, 1, 1, ByteBuffer.allocateDirect(4)));
    var out = new Image(name, format, 1, 1);
    out.clear(
        switch (words[2]) {
          case "normals" -> new Vector4f(0.5f, 0.5f, 1, 1);
          case "gtexture", "tex" -> new Vector4f(1);
          case "specular" -> new Vector4f(0);
          default -> new Vector4f(0, 0, 0, Formats.whole(format) ? 0 : 1);
        });
    return out;
  }

  /** Finds one of the game's textures. Not inside a render pass. */
  private TextureViewAndSampler borrow(Textures.Picture picture) {
    var mc = Minecraft.getInstance();
    var name = picture.game();
    var samplers = RenderSystem.getSamplerCache();
    if (name.matches("minecraft:dynamic/light_?map_1"))
      return new TextureViewAndSampler(
          mc.gameRenderer.lightmap(), samplers.getClampToEdge(FilterMode.LINEAR));
    // The game has no maps for its materials.
    var map = name.endsWith("_n.png") ? "normals" : name.endsWith("_s.png") ? "specular" : null;
    var id = Identifier.tryParse(name);
    if (map == null
        && id != null
        && (id.getPath().startsWith("textures/atlas/")
            || mc.getResourceManager().getResource(id).isPresent())) {
      var handle = mc.getTextureManager().getTexture(id);
      return new TextureViewAndSampler(handle.textureView(), handle.sampler());
    }
    return new TextureViewAndSampler(
        blanks.get(map == null ? "specular" : map).view,
        samplers.getClampToEdge(FilterMode.NEAREST));
  }

  private static Set<String> samplers(Pack.World world) {
    var out = new TreeSet<String>();
    world.programs().values().forEach(p -> out.addAll(p.samplers().keySet()));
    return out;
  }

  private static GpuBuffer uniforms(int size) {
    return RenderSystem.getDevice()
        .createBuffer(
            () -> "Shader pack uniforms",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE,
            size);
  }

  static GpuBuffer texels(String name, int size) {
    return RenderSystem.getDevice()
        .createBuffer(
            () -> name, GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, size);
  }

  private static void write(GpuBuffer buffer, int[] values) {
    var bytes = ByteBuffer.allocateDirect(values.length * 4).order(ByteOrder.nativeOrder());
    bytes.asIntBuffer().put(values);
    RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(), bytes);
  }

  /** Everything the next pass draws has its number by now. */
  private void uploadTags() {
    if (tagsVersion == Tags.version()) return;
    tagsVersion = Tags.version();
    write(tags, Tags.table());
  }

  private static final List<Optional<BlendFunction>> NO_BLEND = List.of(Optional.empty());

  /** What draws one of the pack's full-screen passes. The caller closes it. */
  static CompiledRenderPipeline pipeline(Pack pack, Program program, GpuFormat screen)
      throws PackException {
    return pass(pack, program, screen).pipeline;
  }

  private static Pass pass(Pack pack, Program program, GpuFormat screen) throws PackException {
    boolean last = program.name().equals("final");
    var targets = Pack.colorsShadow(program.name()) ? pack.shadow().targets() : pack.targets();
    var formats =
        last ? List.of(screen) : drawn(program).stream().map(t -> targets.get(t).format()).toList();
    var blends =
        last
            ? NO_BLEND
            : drawn(program).stream()
                .map(
                    t ->
                        Formats.whole(targets.get(t).format())
                            ? Optional.<BlendFunction>empty()
                            : pack.rules().blend(program.name(), t, Optional.empty()))
                .toList();
    return pass(program, Textures.stage(program.name()), formats, !last, blends);
  }

  /** Metal wants something to draw to, also for programs that only write images or memory. */
  private static List<Integer> drawn(Program program) {
    return program.targets().isEmpty() ? List.of(0) : program.targets();
  }

  private static Pass pass(
      Program program,
      String stage,
      List<GpuFormat> formats,
      boolean alpha,
      List<Optional<BlendFunction>> blends)
      throws PackException {
    var layout =
        RenderPassLayout.simple(
            "pearl/pack/" + program.name(),
            formats.getFirst(),
            formats.stream().skip(1).toArray(GpuFormat[]::new));
    // The screen keeps its own alpha, which Minecraft's interface still blends against.
    int written =
        program.targets().isEmpty()
            ? ColorTargetState.WRITE_NONE
            : alpha ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_COLOR;
    var states = blends.stream().map(blend -> new ColorTargetState(blend, written)).toList();
    var pipeline =
        compile(
            program,
            List.of(),
            List.of(),
            List.of(),
            0,
            null,
            false,
            states,
            PrimitiveTopology.TRIANGLE_STRIP,
            layout);
    return new Pass(program, stage, Set.of(), layout, pipeline, null);
  }

  private static Pass compute(Program program) throws PackException {
    var size = program.compute().size();
    try {
      var compute =
          new Compute(
              program.fragment(), size.get(0), size.get(1), size.get(2), program.compute().shared());
      return new Pass(program, Textures.stage(program.name()), Set.of(), null, null, compute);
    } catch (RuntimeException e) {
      throw new PackException(program.name() + ": " + Shaders.reason(e), e);
    }
  }

  static CompiledRenderPipeline compile(
      Program program,
      List<CompiledRenderPipeline.CreateInfo.VertexBuffer> vertexBuffers,
      List<CompiledRenderPipeline.CreateInfo.AttribBinding> attributes,
      List<CompiledRenderPipeline.CreateInfo.Uniform> buffers,
      int pushed,
      DepthStencilState depth,
      boolean cull,
      List<ColorTargetState> states,
      PrimitiveTopology topology,
      RenderPassLayout layout)
      throws PackException {
    var device = RenderSystem.getDevice();
    var name = "pearl/pack/" + program.name();
    var inputs = new ArrayList<CompiledRenderPipeline.CreateInfo.Uniform>();
    program.samplers()
        .forEach(
            (sampler, binding) ->
                inputs.add(
                    new CompiledRenderPipeline.CreateInfo.Uniform(
                        sampler, 0, binding, UniformType.COMBINED_IMAGE_SAMPLER, null)));
    inputs.add(
        new CompiledRenderPipeline.CreateInfo.Uniform(
            "mp_Uniforms", 0, Program.BLOCK, UniformType.UNIFORM_BUFFER, null));
    inputs.addAll(buffers);
    try (var vertex = module(name, program.vertex(), ShaderType.VERTEX);
        var fragment = module(name, program.fragment(), ShaderType.FRAGMENT)) {
      var info =
          new CompiledRenderPipeline.CreateInfo(
              name,
              List.of(vertex, fragment),
              vertexBuffers,
              attributes,
              inputs,
              pushed,
              depth,
              PolygonMode.FILL,
              cull,
              states,
              topology,
              layout.subpass(0));
      // The game's own check knows only flat textures of colors and depth, and no mesh shaders.
      if (program.mesh()
          || !program.images().isEmpty()
          || !program.buffers().isEmpty()
          || program.geometry() != null && program.geometry().corners()
          || program.samplers().keySet().stream()
              .anyMatch(
                  s ->
                      s.indexOf(' ') > 0
                          && !s.startsWith(Program.COMPARED)
                          && !s.startsWith(Program.WHITE)))
        return Warm.pipeline(info);
      PipelineValidator.validatePipelineCreateInfo(device.getDeviceInfo(), info);
      var pipeline = device.compilePipeline(info).finishCompile();
      if (pipeline == null) throw new PackException(program.name() + " was refused, see the log");
      return pipeline;
    } catch (ShaderCompileException e) {
      throw new PackException(program.name() + ": " + e.getMessage(), e);
    }
  }

  /** Minecraft frees the bytes when the module closes, so each module gets its own copy. */
  private static SpvModule module(String name, ByteBuffer code, ShaderType type)
      throws ShaderCompileException {
    var bytes = MemoryUtil.memAlloc(code.remaining()).put(code.duplicate()).flip();
    try {
      return RenderSystem.getDevice().createSpvModule(name, bytes, type, "main");
    } catch (ShaderCompileException | RuntimeException e) {
      MemoryUtil.memFree(bytes);
      throw e;
    }
  }

  private static Image noise() {
    var texels = ByteBuffer.allocateDirect(NOISE * NOISE * 4).order(ByteOrder.nativeOrder());
    texels.asIntBuffer().put(new java.util.Random(0).ints(NOISE * NOISE).toArray());
    return image(
        new Textures.Picture(NOISE, NOISE, 0, GpuFormat.RGBA8_UNORM, texels, true, true));
  }

  private static Image image(Textures.Picture picture) {
    var name = "Shader pack picture";
    int width = picture.width();
    int height = picture.height();
    var texels = picture.texels().duplicate().clear();
    if (picture.volume())
      return new Image(
          Warm.volume(name, picture.format(), width, height, picture.depth(), texels));
    var image = new Image(name, picture.format(), width, height);
    RenderSystem.getDevice()
        .createCommandEncoder()
        .writeToTexture(image.texture, texels, 0, 0, 0, 0, width, height);
    return image;
  }

  private void resize(int width, int height) {
    if (this.width == width && this.height == height) return;
    closeTargets();
    pack.targets()
        .forEach(
            (i, t) -> {
              var size = pack.rules().size(i);
              boolean mipmaps = pack.passes().stream().anyMatch(p -> p.mipmaps().contains(i));
              boolean computed = writes(Store.COLORS + i);
              buffers.put(
                  i,
                  new ColorBuffer(
                      i, t, pack.both(i), mipmaps, computed, size.width(width), size.height(height)));
            });
    depth = depth("depthtex0", width, height);
    if (readsSolidDepth) solidDepth = depth(SOLID, width, height);
    if (readsBareDepth) bareDepth = depth(BARE, width, height);
    for (var store : pack.rules().stores())
      stores.add(
          new Image(
              Compute.texture(
                  store.name(),
                  store.format(),
                  store.width(width),
                  store.height(height),
                  store.depth())));
    pack.rules()
        .storages()
        .forEach(
            (slot, storage) -> {
              if (!storage.relative() || !memory.containsKey(slot)) return;
              memory.remove(slot).close();
              memory.put(slot, memory(slot, width, height));
            });
    unset = true;
    this.width = width;
    this.height = height;
  }

  /** Whether any program writes this image. */
  private boolean writes(int slot) {
    return worldImages.contains(slot)
        || shadowImages.contains(slot)
        || pack.passes().stream().anyMatch(p -> p.images().contains(slot));
  }

  /**
   * What programs find at a slot, see {@link Program#images}.
   *
   * @param read finds the buffers that a program reads by their names
   */
  private GpuTextureView image(int slot, Function<String, GpuTextureView> read) {
    var name = Store.name(slot);
    if (name != null) return read.apply(name);
    int own = Store.own(slot);
    if (own >= 0) return stores.get(own).view;
    return Store.color(slot)
        ? buffers.get(slot - Store.COLORS).front.written()
        : shadows.color(slot - Store.SHADOWS).front.view;
  }

  /** Binds what the shaders of the open render pass use without a sampler. */
  private void bindImages(
      Set<Integer> slots, Set<Integer> buffers, Function<String, GpuTextureView> read) {
    for (int slot : slots) Compute.drawInto(slot, image(slot, read));
    for (int slot : buffers) memory.get(slot).bind(slot);
  }

  private static Image depth(String name, int width, int height) {
    var image = new Image(name, GpuFormat.R32_FLOAT, width, height);
    image.clear(1);
    return image;
  }

  /**
   * Compiles world pipelines for a few milliseconds and returns whether all are done. Metal needs
   * an open pass with the right buffers for that. Nothing is drawn.
   */
  boolean warm(RenderTarget main) throws PackException {
    long until = System.nanoTime() + WARM_NANOS;
    if (shadows != null && !shadows.pipelines.ready()) {
      shadows.warm(until);
      return false;
    }
    if (world.ready()) return true;
    resize(main.width, main.height);
    try (var pass =
        RenderSystem.getDevice()
            .createCommandEncoder()
            .createRenderPass(loaded(world.next(), main.getDepthTextureView()))) {
      world.warm(until);
    }
    return world.ready();
  }

  /**
   * Reads the camera, draws the shadow map, clears the buffers and runs the prepare passes. The world
   * is drawn right after this.
   *
   * @param trial the pack is not in use yet, so its shadow map stays empty
   */
  void begin(RenderTarget main, LevelRenderState level, Matrix4fc drawn, boolean trial) {
    resize(main.width, main.height);
    borrowed.replaceAll((picture, last) -> borrow(picture));
    solidTaken = false;
    frame.update(level, drawn);
    if (Sodium.on) sodiumView = ShadowTerrain.transform(level.cameraRenderState.viewRotationMatrix);
    frame.write(values, level, width, height, focus == null ? 0 : focus.depth());
    upload(uniforms);
    frame.hand(level, width, height).get(hand);
    Frame.drawn(values, hand, new Matrix4f());
    upload(screenUniforms);
    hand.set(Frame.pressed(hand));
    Frame.drawn(values, hand, new Matrix4f());
    upload(handUniforms);
    if (trial) return;
    if (unset) run("setup", null, Map.of());
    unset = false;
    for (var store : pack.rules().stores())
      if (store.clear()) Compute.wipe(stores.get(store.slot() - Store.OWN).texture);
    var fog = level.cameraRenderState.fogData.color;
    if (begins) {
      clear(fog);
      run("begin", null, Map.of());
    }
    if (shadows != null) {
      frame.drawnFromSun(values);
      upload(shadowUniforms);
      shadows.draw(level, frame, this::uploadTags, this::bindShadow);
      shadows.fillMipmaps(this::copyDepth);
    }
    if (run("shadowcomp", null, Map.of()) && shadows != null) shadows.fillMipmaps(this::copyDepth);
    if (!begins) clear(fog);
    if (prepares) run("prepare", null, Map.of());
  }

  /** The world's own pass clears what it draws to, unless something has to be there before. */
  private void clear(Vector4fc fog) {
    for (var buffer : buffers.values())
      buffer.begin(!prepares && pack.world().groups().getFirst().contains(buffer.index), fog);
  }

  private void upload(GpuBuffer buffer) {
    try (var mapped = buffer.map(false, true)) {
      mapped.data().put(0, values, 0, values.capacity());
    }
  }

  /** Replaces a pass the game opens over its own color texture. */
  RenderPass open(CommandEncoder encoder, RenderPassDescriptor asked, Place place) {
    var attachments = asked.attachments();
    boolean withDepth = attachments.size() > 1;
    var depth = withDepth ? attachments.get(1) : null;
    var view = withDepth ? depth.textureView() : null;
    var clear = attachments.getFirst().clearValue();
    uploadTags();
    var pass =
        new WorldPass(
            bind(encoder.createRenderPass(cleared(0, clear, depth)), place),
            group -> bind(encoder.createRenderPass(loaded(group, view)), place),
            pack.world().groups().size() == 1 ? null : world::group);
    // Sodium has the game pass on its own numbers by this name, which are others.
    if (sodiumView != null) pass.keep("TerrainUniform");
    if (place == Place.WORLD) worldPass = pass;
    return pass;
  }

  private RenderPassDescriptor cleared(
      int group,
      RenderPassDescriptor.Attachment.ClearValue clear,
      RenderPassDescriptor.Attachment depth) {
    var layout = world.layout(group, depth != null);
    var out = RenderPassDescriptor.builder(() -> "Shader pack world", layout);
    for (int index : pack.world().groups().get(group)) {
      var buffer = buffers.get(index);
      var view = buffer.front.written();
      if (clear == null || prepares || !buffer.target.clear()) out.withAttachment(view);
      else out.withAttachment(view, buffer.empty(clear.color()));
    }
    if (depth != null) out.withAttachment(depth);
    return out.build();
  }

  /** Continues over what the buffers already hold. */
  private RenderPassDescriptor loaded(int group, GpuTextureView depth) {
    return cleared(
        group,
        null,
        depth == null ? null : new RenderPassDescriptor.Attachment(depth, true, true, null));
  }

  /** Binds what the pack's programs read besides the textures the game sets. */
  private RenderPass bind(RenderPass pass, Place place) {
    var values =
        switch (place) {
          case HAND, HAND_WATER -> handUniforms;
          case SCREEN -> screenUniforms;
          default -> uniforms;
        };
    pass.setUniform("mp_Uniforms", values.slice());
    pass.setUniform(Geometry.BLOCKS, blocks.slice());
    pass.setUniform(Geometry.TAGS, tags.slice());
    if (sodiumView != null) pass.setUniform("TerrainUniform", sodiumView);
    for (var name : worldSamplers)
      if (!setPicture(pass, pack.rules().textures().find(Textures.WORLD, name), name))
        set(pass, name, worldInput(name));
    bindImages(worldImages, worldMemory, this::worldInput);
    return pass;
  }

  /** The shadow map cannot be read while it is drawn, so programs that ask see an empty one. */
  private RenderPass bindShadow(RenderPass pass) {
    pass.setUniform("mp_Uniforms", shadowUniforms.slice());
    pass.setUniform(Geometry.BLOCKS, blocks.slice());
    pass.setUniform(Geometry.TAGS, tags.slice());
    for (var name : shadowSamplers)
      if (!setPicture(pass, pack.rules().textures().find(Textures.WORLD, name), name))
        set(pass, name, shadowInput(name));
    bindImages(shadowImages, shadowMemory, this::shadowInput);
    return pass;
  }

  private GpuTextureView shadowInput(String name) {
    return Pack.shadow(name) ? blankShadow(name) : input(name);
  }

  private GpuTextureView blankShadow(String name) {
    if (Pack.shadowDepth(name)) return blanks.get("shadow").view;
    return blanks.get(name.indexOf(' ') < 0 ? "shadowcolor" : name.substring(0, 1)).view;
  }

  /** Sections that may cast shadows, seen or not. */
  List<ShadowTerrain.Section> casters() {
    return shadows == null ? List.of() : shadows.sections();
  }

  /** A buffer cannot be read while it is drawn to, so those show their other copy. */
  private GpuTextureView worldInput(String name) {
    int index = Pack.buffer(name);
    if (index >= 0 && pack.world().attached().contains(index))
      return buffers.get(index).back.read();
    if (!Pack.depth(name)) return input(name);
    return (name.equals(BARE) ? bareDepth : solidDepth).view;
  }

  /**
   * Everything but water and the like is drawn. The hand joins, and the deferred passes see it all.
   * Water shaders then look through to what is behind.
   *
   * @param drawHand draws one kind of hand into the pack's buffers
   */
  void solidDone(RenderTarget main, Consumer<Place> drawHand) {
    if (worldPass == null || !defers && !readsSolidDepth && !readsBareDepth) return;
    worldPass.split(
        () -> {
          if (readsBareDepth) keepDepth(main, bareDepth);
          drawHand.accept(Place.HAND);
          if (readsSolidDepth) keepDepth(main, solidDepth);
          solidTaken = true;
          var now = readsSolidDepth ? solidDepth : depth;
          run("deferred", null, Map.of("depthtex0", now.view, "gdepthtex", now.view));
          // Water reads what those passes left, such as how far away the clouds are.
          for (int index : shared) buffers.get(index).back.copy(buffers.get(index).front);
        });
  }

  /** Whether the pack still has deferred passes to run, so this has to wait. */
  boolean late(RenderPass pass, Runnable draw) {
    return defers && worldPass != null && pass == worldPass && worldPass.late(draw);
  }

  private void keepDepth(RenderTarget main, Image into) {
    draw(reverseDepth, List.of(into.view), Map.of("depthtex0", main.getDepthTextureView()));
  }

  private void copyDepth(Image from, Image into) {
    draw(copyDepth, List.of(into.written()), Map.of("depthtex0", from.view));
  }

  /** The game's own way of drawing a hand, with tools the world is not using. */
  Hands hands() {
    if (hands == null) hands = new Hands();
    return hands;
  }

  void drawHand(Place place, LevelRenderState level, RenderTarget main) {
    hands().draw(place == Place.HAND_WATER, level, main, hand);
  }

  CompiledRenderPipeline pipeline(
      RenderPipeline asked, Place place, RenderPassLayout layout, PipelineCache resources) {
    if (shadows != null && shadows.pipelines.owns(layout))
      return shadows.pipelines.get(asked, place, layout, resources);
    if (!world.owns(layout)) return null;
    if (shadows != null && Geometry.spot(asked) || wholeSky && Geometry.dark(asked))
      return WorldPass.NOTHING;
    return world.get(asked, place == Place.SCREEN ? Place.HAND_WATER : place, layout, resources);
  }

  /** Everything is drawn but what covers the eyes. The game clears its depth buffer for that. */
  void world(RenderTarget main, Consumer<Place> drawHand) {
    if (!solidTaken) drawHand.accept(Place.HAND);
    drawHand.accept(Place.HAND_WATER);
    keepDepth(main, depth);
  }

  /**
   * Runs the last passes over the finished world and writes the result to the given color texture.
   *
   * @param trial nothing was drawn into the pack's buffers, so all passes run over the game's
   *     picture
   */
  void render(RenderTarget main, GpuTextureView output, boolean trial) {
    worldPass = null;
    if (width != main.width || height != main.height) return;
    if (trial) {
      for (var buffer : buffers.values()) buffer.begin(buffer.index == 0, new Vector4f(0));
      var color = buffers.get(0).front.written();
      if (copy != null)
        draw(copy, List.of(color), Map.of("colortex0", main.getColorTextureView()));
      run("prepare", null, Map.of());
      run("deferred", null, Map.of());
    } else if (focus != null) focus.look(depth.view, values.duplicate().clear());
    run("composite", null, Map.of());
    run("final", output, Map.of());
    if (hands != null) hands.endFrame();
  }

  /**
   * Runs one of the {@link Pack#GROUPS} and returns whether it has any passes. Only the final pass
   * has an output of its own.
   */
  private boolean run(String group, GpuTextureView output, Map<String, GpuTextureView> inputs) {
    boolean any = false;
    // Packs may ask for buffers to trade places before the first pass.
    flip(group + "_pre", List.of());
    for (var pass : passes) {
      var name = pass.program.name();
      if (!Pack.group(name).equals(group)) continue;
      any = true;
      for (int index : pass.program.mipmaps())
        if (buffers.containsKey(index)) buffers.get(index).front.fillMipmaps();
      if (pass.compute != null) {
        run(pass, inputs);
        continue;
      }
      if (output != null) {
        draw(pass, List.of(output), inputs);
        continue;
      }
      var written = pass.program.targets();
      boolean shadow = Pack.colorsShadow(name);
      IntFunction<ColorBuffer> buffer = shadow ? shadows::color : buffers::get;
      draw(
          pass,
          drawn(pass.program).stream().map(b -> buffer.apply(b).back.written()).toList(),
          inputs);
      if (shadow) written.forEach(b -> shadows.color(b).swap());
      else flip(name, written);
    }
    return any;
  }

  /** Runs a compute program. It writes the same copies it reads, so nothing trades places. */
  private void run(Pass pass, Map<String, GpuTextureView> inputs) {
    var program = pass.program;
    pass.compute.begin(values.duplicate().clear());
    try {
      bind(pass, inputs);
    } catch (RuntimeException e) {
      // Nothing else can be drawn before this one has ended.
      Compute.dispatch(0, 0, 0);
      throw e;
    }
    Compute.dispatch(
        program.compute().groups(0, width),
        program.compute().groups(1, height),
        program.compute().groups(2, 1));
  }

  private void bind(Pass pass, Map<String, GpuTextureView> inputs) {
    var program = pass.program;
    program.samplers()
        .forEach(
            (name, binding) -> {
              var picture = picture(pass, name);
              if (picture != null) {
                Compute.read(binding, view(picture), sampler(picture));
                return;
              }
              var view = inputs.containsKey(name) ? inputs.get(name) : input(name);
              Compute.read(binding, view, sampler(name, view.mipLevels() > 1));
            });
    for (int slot : program.images()) Compute.write(slot, image(slot, this::input));
    for (int slot : program.buffers()) memory.get(slot).bind(slot);
  }

  private void flip(String pass, List<Integer> written) {
    for (var buffer : buffers.values())
      if (pack.rules().flips(pass, buffer.index, written.contains(buffer.index))) buffer.swap();
  }

  private void draw(Pass pass, List<GpuTextureView> outputs, Map<String, GpuTextureView> inputs) {
    var descriptor =
        RenderPassDescriptor.builder(() -> "Shader pack " + pass.program.name(), pass.layout);
    var area = pack.rules().area(pass.program.name());
    // The final pass leaves alpha alone, so it needs what the screen already holds. A pass over a
    // part of its buffers keeps the rest, and one that draws nothing keeps everything.
    if (pass.program.name().equals("final")
        || !pack.fills(pass.program)
        || pass.program.targets().isEmpty())
      outputs.forEach(descriptor::withAttachment);
    else outputs.forEach(descriptor::withAttachmentDontLoad);
    try (var draw =
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(descriptor.build())) {
      draw.setPipeline(pass.pipeline);
      if (!area.equals(Rules.Area.ALL)) {
        int width = outputs.getFirst().getWidth(0);
        int height = outputs.getFirst().getHeight(0);
        int x = java.lang.Math.min((int) (area.x() * width), width - 1);
        int y = java.lang.Math.min((int) (area.y() * height), height - 1);
        draw.setViewport(
            x,
            y,
            java.lang.Math.clamp(java.lang.Math.round(area.scale() * width), 1, width - x),
            java.lang.Math.clamp(java.lang.Math.round(area.scale() * height), 1, height - y));
      }
      draw.setUniform("mp_Uniforms", uniforms.slice());
      for (var name : pass.program.samplers().keySet())
        if (!setPicture(draw, picture(pass, name), name))
          set(draw, name, inputs.containsKey(name) ? inputs.get(name) : input(name));
      bindImages(pass.program.images(), pass.program.buffers(), this::input);
      draw.draw(4, 1, 0, 0);
    }
  }

  private Textures.Picture picture(Pass pass, String name) {
    if (pass.written.contains(Pack.buffer(name))) return null;
    return pack.rules().textures().find(pass.stage, name);
  }

  /** Returns false if the pack brings nothing to take the place of this texture. */
  private boolean setPicture(RenderPass pass, Textures.Picture picture, String name) {
    if (picture == null) return false;
    pass.setUniform(name, view(picture), sampler(picture));
    return true;
  }

  private GpuTextureView view(Textures.Picture picture) {
    return picture.game() == null ? pictures.get(picture).view : borrowed.get(picture).view();
  }

  private GpuSampler sampler(Textures.Picture picture) {
    if (picture.game() != null) return borrowed.get(picture).sampler();
    var filter = picture.smooth() ? FilterMode.LINEAR : FilterMode.NEAREST;
    var samplers = RenderSystem.getSamplerCache();
    return picture.repeat() ? samplers.getRepeat(filter) : samplers.getClampToEdge(filter);
  }

  private void set(RenderPass pass, String name, GpuTextureView view) {
    pass.setUniform(name, view, sampler(name, view.mipLevels() > 1));
  }

  private GpuSampler sampler(String name, boolean mipmaps) {
    var samplers = RenderSystem.getSamplerCache();
    if (Pack.shadow(name)) {
      var filter = Shadows.filter(name, pack.light());
      return name.startsWith(Program.COMPARED)
          ? comparing.get(filter)
          : samplers.getClampToEdge(filter, mipmaps);
    }
    if (name.equals("noisetex")) return samplers.getRepeat(FilterMode.LINEAR);
    if (name.startsWith(Program.MISSING + "sampler2DShadow"))
      return comparing.get(FilterMode.NEAREST);
    // A type before the name means whole numbers or something that does not exist.
    if (name.indexOf(' ') > 0) return samplers.getClampToEdge(FilterMode.NEAREST);
    return samplers.getClampToEdge(
        Pack.depth(name) ? FilterMode.NEAREST : FilterMode.LINEAR, mipmaps);
  }

  private GpuTextureView input(String name) {
    if (name.equals("noisetex")) return noise.view;
    if (name.equals("lightmap")) return Minecraft.getInstance().gameRenderer.lightmap();
    if (Pack.shadow(name)) {
      var view = shadows == null ? null : shadows.view(name);
      return view == null ? blankShadow(name) : view;
    }
    if (blanks.containsKey(name)) return blanks.get(name).view;
    // Without a stop between solid and see-through things, all of these are the same.
    if (solidTaken && name.equals(SOLID)) return solidDepth.view;
    if (solidTaken && name.equals(BARE)) return bareDepth.view;
    if (Pack.depth(name)) return depth.view;
    return buffers.get(Pack.buffer(name)).front.read();
  }

  private void closeTargets() {
    buffers.values().forEach(ColorBuffer::close);
    buffers.clear();
    stores.forEach(Image::close);
    stores.clear();
    for (var image : new Image[] {depth, solidDepth, bareDepth}) if (image != null) image.close();
    depth = solidDepth = bareDepth = null;
  }

  @Override
  public void close() {
    closeTargets();
    for (var pass : passes) {
      if (pass.pipeline != null) pass.pipeline.close();
      if (pass.compute != null) pass.compute.close();
    }
    if (copy != null) copy.pipeline.close();
    if (reverseDepth != null) reverseDepth.pipeline.close();
    if (copyDepth != null) copyDepth.pipeline.close();
    if (focus != null) focus.close();
    if (world != null) world.close();
    if (shadows != null) shadows.close();
    if (hands != null) hands.close();
    comparing.values().forEach(GpuSampler::close);
    blanks.values().forEach(Image::close);
    pictures.values().forEach(Image::close);
    memory.values().forEach(Memory::close);
    noise.close();
    uniforms.close();
    handUniforms.close();
    screenUniforms.close();
    shadowUniforms.close();
    blocks.close();
    tags.close();
  }
}
