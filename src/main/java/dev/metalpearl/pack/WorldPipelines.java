package dev.metalpearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.metalpearl.Warm;
import dev.metalpearl.mixin.PipelineCacheAccess;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.minecraft.client.renderer.*;

/**
 * Answers the game's pipeline requests while a pack draws the world. Covered geometry gets the
 * pack's shaders, everything else keeps the game's and writes colortex0. Culling and depth tests
 * always follow the game, blending does unless the pack says otherwise. The shadow map holds only
 * what the pack's shaders draw.
 */
final class WorldPipelines implements AutoCloseable {
  private record Key(RenderPipeline pipeline, Place place, RenderPassLayout layout) {}

  private final Pack.World world;
  private final Rules rules;
  private final Map<Integer, Pack.Target> targets;
  // One for each group of the buffers the world is drawn to, see Pack.World. The game's own
  // shaders only draw to the first group.
  private final List<RenderPassLayout> withDepth = new ArrayList<>(), colorOnly = new ArrayList<>();
  // What draws to another group than the first.
  private final Map<CompiledRenderPipeline, Integer> elsewhere = new IdentityHashMap<>();
  private final Map<Key, CompiledRenderPipeline> pack = new HashMap<>();
  private final Map<Key, CompiledRenderPipeline> game = new HashMap<>();
  private final Deque<Key> waiting = new ArrayDeque<>();
  // What helper threads have put together for those that wait.
  private final Map<Key, CompiledRenderPipeline> built = new ConcurrentHashMap<>();
  private boolean closed;
  private final PipelineBuilder builder = new PipelineBuilder(RenderSystem.getDevice());
  private PipelineCache resources;
  private final boolean terrain;
  // The game's pipelines for terrain, by the names Sodium takes over for its own.
  private final Map<String, RenderPipeline> usual = new HashMap<>();
  private boolean fabric;

  WorldPipelines(Pack.World world, Map<Integer, Pack.Target> targets, Rules rules) {
    this.world = world;
    this.rules = rules;
    this.targets = targets;
    var name = world.shadow() ? "metalpearl/pack/shadow" : "metalpearl/pack/world";
    for (var group : world.groups()) {
      var formats = new ArrayList<>(group.stream().map(b -> targets.get(b).format()).toList());
      colorOnly.add(layout(name + " color", formats));
      formats.add(GpuFormat.D32_FLOAT);
      withDepth.add(layout(name, formats));
    }
    for (var pipeline : Geometry.pipelines()) {
      fabric |= pipeline.getShaderDefines().flags().contains(FabricFaces.COLORS);
      var geometry = Geometry.of(pipeline, world.places().getFirst());
      if (geometry != null && geometry.kind() == Geometry.Kind.TERRAIN)
        usual.putIfAbsent(pipeline.getLocation().getPath(), pipeline);
      for (var place : world.places())
        if (world.find(pipeline, place) != null)
          waiting.add(new Key(pipeline, place, withDepth.getFirst()));
    }
    terrain =
        world.programs().keySet().stream()
            .anyMatch(use -> use.geometry().kind() == Geometry.Kind.TERRAIN);
  }

  private static RenderPassLayout layout(String name, List<GpuFormat> formats) {
    return RenderPassLayout.simple(
        name, formats.getFirst(), formats.stream().skip(1).toArray(GpuFormat[]::new));
  }

  /**
   * Whether a pass is one of these. Layouts of the same formats are equal, so a world in one plain
   * buffer would pass for a shadow map, or for the game's own picture.
   */
  boolean owns(RenderPassLayout layout) {
    return Stream.concat(withDepth.stream(), colorOnly.stream()).anyMatch(own -> own == layout);
  }

  /** What a pass over one group of the buffers looks like. */
  RenderPassLayout layout(int group, boolean depth) {
    return (depth ? withDepth : colorOnly).get(group);
  }

  /** The group of buffers a pipeline draws to. */
  int group(CompiledRenderPipeline pipeline) {
    return elsewhere.isEmpty() ? 0 : elsewhere.getOrDefault(pipeline, 0);
  }

  private int group(Key key) {
    return world.group(world.find(key.pipeline, key.place));
  }

  boolean ready() {
    return waiting.isEmpty();
  }

  /** The group of buffers that has to be open for the next {@link #warm}. */
  int next() {
    return waiting.isEmpty() ? 0 : group(waiting.peek());
  }

  /** Compiles waiting pipelines until the time runs out. Needs an open pass, see {@link #next}. */
  void warm(long until) throws PackException {
    if (terrain) Sodium.check();
    // Sodium builds terrain from Fabric API's faces itself.
    if (!Sodium.on) FabricFaces.check(fabric);
    int group = next();
    while (!waiting.isEmpty() && next() == group && System.nanoTime() < until) {
      var key = waiting.poll();
      var same = same(key);
      var made = same == null ? compile(key) : same;
      pack.put(key, made);
      if (group != 0) elsewhere.put(made, group);
    }
  }

  /** Work for helper threads, each pipeline once. {@link #warm} is quick after that. */
  List<Rehearsal.Job> rehearsals() {
    var seen = new HashMap<RenderPipeline, Set<Program>>();
    var jobs = new ArrayList<Rehearsal.Job>();
    for (var key : waiting)
      if (seen.computeIfAbsent(
              key.pipeline, k -> Collections.newSetFromMap(new IdentityHashMap<>()))
          .add(world.find(key.pipeline, key.place)))
        jobs.add(
            () -> {
              var pipeline = build(key);
              Warm.rehearse(pipeline);
              built.put(key, pipeline);
            });
    return jobs;
  }

  /** Many packs draw the hand like the rest of the world. */
  private CompiledRenderPipeline same(Key key) {
    var program = world.find(key.pipeline, key.place);
    for (var place : world.places()) {
      var made = pack.get(new Key(key.pipeline, place, key.layout));
      if (made != null && world.find(key.pipeline, place) == program) return made;
    }
    return null;
  }

  CompiledRenderPipeline get(
      RenderPipeline pipeline, Place place, RenderPassLayout layout, PipelineCache current) {
    // The pass that is open may be over another group. What to draw decides, see WorldPass.
    layout = layout(0, withDepth.contains(layout));
    boolean sodium = Sodium.draws(pipeline);
    var known = sodium ? usual.get(pipeline.getLocation().getPath()) : pipeline;
    var ready = known == null ? null : pack.get(new Key(known, place, layout));
    // Until Sodium has started over, its faces lack what the pack reads.
    if (ready != null) return sodium && !Sodium.wide() ? WorldPass.NOTHING : ready;
    // The game's own shaders write colors, which mean nothing among whole numbers.
    if (world.shadow() || Formats.whole(targets.get(0).format())) return WorldPass.NOTHING;
    if (resources != current) {
      // A resource reload may have brought other game shaders.
      closeAll(game);
      resources = current;
    }
    return game.computeIfAbsent(
        new Key(pipeline, Place.WORLD, layout), k -> original(pipeline, k.layout));
  }

  private CompiledRenderPipeline compile(Key key) throws PackException {
    var pipeline = built.remove(key);
    if (pipeline == null) pipeline = build(key);
    try {
      Warm.compile(pipeline);
      return pipeline;
    } catch (RuntimeException e) {
      pipeline.close();
      throw new PackException(
          world.find(key.pipeline, key.place).name() + ": " + Shaders.reason(e), e);
    }
  }

  /** Puts a pipeline together. Metal has not seen it then. */
  private CompiledRenderPipeline build(Key key) throws PackException {
    var program = world.find(key.pipeline, key.place);
    var geometry = program.geometry();
    var buffers = new ArrayList<CompiledRenderPipeline.CreateInfo.VertexBuffer>();
    var attributes = new ArrayList<CompiledRenderPipeline.CreateInfo.AttribBinding>();
    if (!geometry.inputs().isEmpty()) {
      var format = key.pipeline.getVertexFormatBinding(0);
      buffers.add(
          new CompiledRenderPipeline.CreateInfo.VertexBuffer(
              0, format.getVertexSize(), format.getStepRate()));
      int location = 0;
      for (var input : geometry.inputs()) {
        var name = input.split(" ")[1];
        boolean tag = name.equals(Geometry.TAG);
        var element = format.getElement(tag ? "Normal" : name);
        attributes.add(
            new CompiledRenderPipeline.CreateInfo.AttribBinding(
                0, location++, element.offset(), tag ? GpuFormat.RGBA8_UINT : element.format()));
      }
    }
    return PackRenderer.compile(
        program,
        buffers,
        attributes,
        geometry.buffers(),
        geometry.pushed(),
        world.shadow() ? fromSun(key.pipeline) : depth(key.pipeline, hides(key, geometry)),
        // Something may be loaded only up to its front, and that still blocks the light.
        key.pipeline.isCull() && !world.shadow(),
        states(key.pipeline, group(key), program.targets(), program.name()),
        key.pipeline.getPrimitiveTopology(),
        layout(group(key), true));
  }

  /** The game's own pipeline, rebuilt so it fits a pass with more buffers. */
  private CompiledRenderPipeline original(RenderPipeline p, RenderPassLayout layout) {
    var copy =
        new RenderPipeline(
            p.getLocation(),
            p.getShaders(),
            Sodium.draws(p) ? plainFog(p.getShaderDefines()) : p.getShaderDefines(),
            p.getBindGroupLayouts().stream()
                .filter(l -> !Sodium.draws(p) || !FOG_LAYOUTS.contains(l))
                .toList(),
            states(p, 0, List.of(0), "").toArray(ColorTargetState[]::new),
            depth(p, false),
            p.getPolygonMode(),
            p.isCull(),
            p.getVertexFormatBindings().toArray(VertexFormat[]::new),
            p.getPrimitiveTopology(),
            p.pushConstantSize()) {};
    return builder
        .compilePipeline(
            copy, layout.subpass(0), ((PipelineCacheAccess) resources).metalpearl$shaders())
        .finishCompile();
  }

  // Sodium goes by the player's setting, but the game's better fog is off while a pack is on.
  private static final Set<String> FOG = Set.of("IMPROVED_FOG", "CLOUDS_IN_FOG");
  private static final List<BindGroupLayout> FOG_LAYOUTS =
      List.of(BindGroupLayouts.SKY_SAMPLER, BindGroupLayouts.CLOUDS_SAMPLER);

  private static ShaderDefines plainFog(ShaderDefines defines) {
    var flags = new LinkedHashSet<>(defines.flags());
    flags.removeAll(FOG);
    return new ShaderDefines(defines.values(), flags);
  }

  /** Buffers a program leaves alone are masked. The game's own programs have no name here. */
  private List<ColorTargetState> states(
      RenderPipeline pipeline, int group, List<Integer> drawn, String program) {
    var usual = pipeline.getColorTargetStates().getFirst();
    return world.groups().get(group).stream()
        .map(
            b ->
                new ColorTargetState(
                    Formats.whole(targets.get(b).format())
                        ? Optional.empty()
                        : rules.blend(program, b, usual.blendFunction()),
                    drawn.contains(b) ? usual.writeMask() : ColorTargetState.WRITE_NONE))
        .toList();
  }

  /**
   * Some layers, such as enchantment glint, redraw a surface and only accept the very same depth.
   * The first layer may now come from another shader, so they get a little room instead.
   *
   * @param hides whether it covers what is behind it even if the game thinks otherwise
   */
  private static DepthStencilState depth(RenderPipeline pipeline, boolean hides) {
    var depth = pipeline.getDepthStencilState();
    if (depth != null && hides)
      return new DepthStencilState(
          depth.depthTest(),
          true,
          depth.depthBiasScaleFactor(),
          depth.depthBiasConstant(),
          depth.stencilTest());
    if (depth == null || depth.depthTest() != CompareOp.EQUAL) return depth;
    return new DepthStencilState(
        CompareOp.GREATER_THAN_OR_EQUAL, depth.writeDepth(), 1, 10, depth.stencilTest());
  }

  /** Rain and the glow around a beacon's beam only do if the pack says so. */
  private boolean hides(Key key, Geometry geometry) {
    return switch (geometry.kind()) {
      case BEAM -> rules.on("beacon.beam.depth");
      case PARTICLE ->
          rules.on("rain.depth") && key.pipeline.getLocation().getPath().contains("weather");
      default -> false;
    };
  }

  /** The shadow map counts depth like OpenGL, so nearer is less. */
  private static DepthStencilState fromSun(RenderPipeline pipeline) {
    var depth = pipeline.getDepthStencilState();
    if (depth == null) return null;
    var test =
        switch (depth.depthTest()) {
          case GREATER_THAN -> CompareOp.LESS_THAN;
          case LESS_THAN -> CompareOp.GREATER_THAN;
          case LESS_THAN_OR_EQUAL -> CompareOp.GREATER_THAN_OR_EQUAL;
          case GREATER_THAN_OR_EQUAL, EQUAL -> CompareOp.LESS_THAN_OR_EQUAL;
          default -> depth.depthTest();
        };
    return new DepthStencilState(
        test,
        depth.writeDepth(),
        -depth.depthBiasScaleFactor(),
        -depth.depthBiasConstant(),
        depth.stencilTest());
  }

  private static void closeAll(Map<Key, CompiledRenderPipeline> pipelines) {
    pipelines.values().stream()
        .filter(Objects::nonNull)
        .distinct()
        .forEach(CompiledRenderPipeline::close);
    pipelines.clear();
  }

  @Override
  public void close() {
    if (closed) return;
    closed = true;
    closeAll(built);
    closeAll(pack);
    closeAll(game);
    builder.close();
  }
}
