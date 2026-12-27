package dev.pearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.*;
import dev.pearl.Warm;
import java.util.*;
import java.util.function.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.*;
import org.joml.Math;

/**
 * The world as the sun sees it. Depth counts like in OpenGL, from 0 at the sun to 1 far away, so
 * packs can read and compare it as it is.
 */
final class Shadows implements AutoCloseable {
  // Terrain in reach is looked up again after this many frames or when the camera enters another
  // section. The margin covers how far camera and sun can move until then.
  private static final int KEPT = 60;
  private static final float MARGIN = 32;
  // Leaves room for thousands of blocks, far more than the game ever loads.
  private static final float FLAT = 1 / 64f;

  private final Light light;
  private final Rules rules;
  private final List<Integer> attached;
  final WorldPipelines pipelines;
  // Everything, and the same before see-through terrain.
  private final Image depth, solidDepth;
  // Metal makes no smaller copies of depth itself, so packs that want some read these instead.
  private final Map<Image, Image> smaller = new IdentityHashMap<>();
  private final Map<Integer, ColorBuffer> colors = new TreeMap<>();
  // Old packs with a watershadow texture mean solid things only by shadow.
  private final boolean twoOldMaps;

  private final ShadowTerrain terrain = Sodium.on ? new SodiumTerrain() : new GameTerrain();
  private final List<ShadowTerrain.Section> near = new ArrayList<>();
  // The middles of those, from where the camera was when they were looked up.
  private float[] middles = {};
  private Vec3 from;
  // Which of them cast a shadow into the picture, and the list of those.
  private boolean[] shading = {};
  private final List<ShadowTerrain.Section> drawn = new ArrayList<>();
  private boolean fresh;
  private final FrustumIntersection reach = new FrustumIntersection();
  private final Seen seen = new Seen();
  private final float whole;
  private Object world;
  private SectionPos center;
  private int age;

  static WorldPipelines pipelines(Pack pack) {
    return new WorldPipelines(pack.shadow().casters(), pack.shadow().targets(), pack.rules());
  }

  /**
   * @param samplers what the pack reads
   * @param computed whether compute programs write the colors
   */
  Shadows(Pack pack, WorldPipelines pipelines, Set<String> samplers, boolean computed) {
    light = pack.light();
    rules = pack.rules();
    attached = pack.shadow().casters().attached();
    this.pipelines = pipelines;
    whole = rules.wholeShadows(light);
    int size = light.resolution();
    depth = new Image("shadowtex0", GpuFormat.D32_FLOAT, size, size);
    depth.clearDepth(1);
    twoOldMaps = samplers.stream().anyMatch(s -> s.endsWith("watershadow"));
    boolean solid =
        samplers.stream()
            .anyMatch(s -> s.endsWith("shadowtex1") || twoOldMaps && s.matches("(.* )?shadow"));
    solidDepth = solid ? new Image("shadowtex1", GpuFormat.D32_FLOAT, size, size) : null;
    if (solid) solidDepth.clearDepth(1);
    for (var image : new Image[] {depth, solidDepth}) {
      var name = image == depth ? "shadowtex0" : "shadowtex1";
      if (image == null || !light.smaller().contains(name)) continue;
      var copy = new Image(name + " sizes", GpuFormat.R32_FLOAT, size, size, true, false);
      copy.clear(1);
      smaller.put(image, copy);
    }
    pack.shadow()
        .targets()
        .forEach(
            (index, target) ->
                colors.put(
                    index,
                    new ColorBuffer(
                        "shadowcolor",
                        index,
                        target,
                        pack.passes().stream()
                            .anyMatch(
                                p ->
                                    Pack.colorsShadow(p.name())
                                        && p.targets().contains(index)
                                        && !pack.fills(p)),
                        light.smaller().contains("shadowcolor" + index),
                        computed,
                        size,
                        size)));
  }

  /** A color that a pass after the map can draw to, while it reads the other side. */
  ColorBuffer color(int index) {
    return colors.get(index);
  }

  /** Returns null for a color texture no program writes. */
  GpuTextureView view(String sampler) {
    var name = sampler.replace(Program.COMPARED, "");
    if (Pack.shadowDepth(name)) {
      var image =
          name.equals("shadowtex1") || twoOldMaps && name.equals("shadow") ? solidDepth : depth;
      var sizes = sampler.startsWith(Program.COMPARED) ? null : smaller.get(image);
      return sizes == null ? image.view : sizes.read();
    }
    var color = colors.get(Pack.shadowColor(name));
    return color == null ? null : color.front.read();
  }

  /**
   * Makes the smaller copies a pack asks for. Not inside a render pass.
   *
   * @param copy draws a depth texture into a color texture of the same size
   */
  void fillMipmaps(BiConsumer<Image, Image> copy) {
    for (var color : colors.values()) color.front.fillMipmaps();
    smaller.forEach(
        (from, into) -> {
          copy.accept(from, into);
          into.fillMipmaps();
        });
  }

  /** Metal does not promise to smooth plain depth on every GPU, only the result of comparing it. */
  static FilterMode filter(String sampler, Light light) {
    boolean compared = sampler.startsWith(Program.COMPARED);
    // Neither does it smooth whole numbers, which go by their type and name.
    if (Pack.shadowDepth(sampler) && !compared || sampler.indexOf(' ') > 0 && !compared)
      return FilterMode.NEAREST;
    var name = sampler.replace(Program.COMPARED, "");
    var texture =
        switch (name) {
          case "shadow", "watershadow" -> "shadowtex0";
          case "shadowcolor" -> "shadowcolor0";
          default -> name;
        };
    return light.sharp().contains(texture) ? FilterMode.NEAREST : FilterMode.LINEAR;
  }

  /** Compiles waiting pipelines until the time runs out. */
  void warm(long until) throws PackException {
    try (var pass =
        RenderSystem.getDevice().createCommandEncoder().createRenderPass(target(false))) {
      pipelines.warm(until);
    }
  }

  private RenderPassDescriptor target(boolean clear) {
    var out =
        RenderPassDescriptor.builder(() -> "Shader pack shadows", pipelines.layout(0, true));
    for (int index : attached) {
      var color = colors.get(index);
      if (clear && color.target.clear())
        out.withAttachment(color.front.written(), color.empty(new Vector4f(1)));
      else out.withAttachment(color.front.written());
    }
    if (clear) out.withAttachment(depth.view, 1);
    else out.withAttachment(depth.view);
    return out.build();
  }

  /**
   * Draws the map from the game's own terrain and mobs, with the sun as the camera.
   *
   * @param ready runs once everything is ready to draw, before the pass
   * @param bind adds what the pack's programs read
   */
  void draw(
      LevelRenderState level, Frame frame, Runnable ready, UnaryOperator<RenderPass> bind) {
    var mc = Minecraft.getInstance();
    var world = terrain.world();
    if (mc.level == null || world == null) return;
    var camera = level.cameraRenderState.pos;
    reach(reach, frame.shadowProjection, frame.shadowView);
    seen.set(frame.picture(), sun(frame.shadowView));
    collect(world, camera);
    terrain.prepare(drawn, choose(camera), frame.shadowView);
    var submitted = new SubmitNodeStorage();
    submit(level, camera, submitted);

    // Those nothing draws to are filled by the passes after the map.
    colors.forEach((index, color) -> color.begin(attached.contains(index), new Vector4f(1)));
    var encoder = RenderSystem.getDevice().createCommandEncoder();
    var view = RenderSystem.getModelViewStack();
    view.pushMatrix();
    view.set(frame.shadowView);
    try (var things = mc.gameRenderer.featureRenderDispatcher().prepareFrame(submitted)) {
      ready.run();
      SunPass.draw(
          clear -> bind.apply(encoder.createRenderPass(target(clear))),
          rules.on("shadowTerrain") ? terrain::drawOpaque : pass -> {},
          things,
          solidDepth == null ? null : () -> keep(encoder),
          rules.on("shadowTranslucent") ? terrain::drawTranslucent : null);
    } finally {
      view.popMatrix();
    }
  }

  /** Notes how deep everything solid is. */
  private void keep(CommandEncoder encoder) {
    int size = light.resolution();
    encoder.copyTextureToTexture(depth.texture, solidDepth.texture, 0, 0, 0, 0, 0, size, size);
  }

  /**
   * Sections in reach of the map, nearest first, including those not built yet. Shadows the camera
   * does not see now are ready when it turns.
   */
  List<ShadowTerrain.Section> sections() {
    if (terrain.world() != world) {
      // Another world, or none.
      near.clear();
      drawn.clear();
      world = null;
    }
    return near;
  }

  /**
   * Everything within the four sides of the map, however far towards the sun or away from it. Packs
   * squeeze depth to make room for more than the usual range, and only their shaders know how much.
   * The GPU cuts off what is still outside.
   */
  static void reach(FrustumIntersection out, Matrix4fc projection, Matrix4fc view) {
    out.set(new Matrix4f().scaling(1, 1, FLAT).mul(projection).mul(view));
  }

  /** Whether a section with this middle, seen from the camera, belongs into the map. */
  static boolean casts(FrustumIntersection reach, float drawn, Vector3f middle) {
    return Math.abs(middle.get(middle.maxComponent())) < drawn + MARGIN
        && reach.testSphere(middle, MARGIN);
  }

  /** The direction to the sun, from a view that looks away from it. */
  static Vector3f sun(Matrix4fc view) {
    return view.positiveZ(new Vector3f());
  }

  /** Looks up what is in reach, now and then. */
  private void collect(Object world, Vec3 camera) {
    var center = SectionPos.of(camera);
    if (world == this.world && center.equals(this.center) && ++age < KEPT) return;
    this.world = world;
    this.center = center;
    age = 0;
    near.clear();
    terrain.sections(
        section -> {
          if (casts(reach, light.drawn(), middle(section, camera))) near.add(section);
        });
    var found = near.toArray(ShadowTerrain.Section[]::new);
    near.clear();
    for (int i : nearest(found.length, i -> middle(found[i], camera).lengthSquared()))
      near.add(found[i]);
    from = camera;
    fresh = true;
    if (shading.length < near.size()) {
      shading = new boolean[near.size() * 5 / 4];
      middles = new float[shading.length * 3];
    }
    for (int i = 0; i < near.size(); i++) {
      var middle = middle(near.get(i), camera);
      for (int axis = 0; axis < 3; axis++) middles[i * 3 + axis] = middle.get(axis);
    }
  }

  /**
   * The numbers below a count, by a distance that is not negative. There are thousands of sections,
   * so each distance is worked out once and not for every comparison.
   */
  static int[] nearest(int count, IntToDoubleFunction distance) {
    var keys = new long[count];
    for (int i = 0; i < count; i++)
      keys[i] = (long) Float.floatToIntBits((float) distance.applyAsDouble(i)) << 32 | i;
    Arrays.sort(keys);
    return Arrays.stream(keys).mapToInt(key -> (int) key).toArray();
  }

  /** Picks what casts a shadow into the picture. Returns whether that is not the same as before. */
  private boolean choose(Vec3 camera) {
    float x = (float) (from.x - camera.x);
    float y = (float) (from.y - camera.y);
    float z = (float) (from.z - camera.z);
    boolean changed = fresh;
    fresh = false;
    for (int i = 0; i < near.size(); i++) {
      boolean now =
          shades(middles[i * 3] + x, middles[i * 3 + 1] + y, middles[i * 3 + 2] + z, 8);
      changed |= now != shading[i];
      shading[i] = now;
    }
    if (!changed) return false;
    drawn.clear();
    for (int i = 0; i < near.size(); i++) if (shading[i]) drawn.add(near.get(i));
    return true;
  }

  /** Whether a cube is worth drawing, by its middle seen from the camera and half its size. */
  private boolean shades(float x, float y, float z, float half) {
    return seen.shades(x, y, z, half)
        || whole > 0 && Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) < whole + half;
  }

  private static Vector3f middle(ShadowTerrain.Section section, Vec3 camera) {
    var at = section.origin();
    return new Vector3f(
        (float) (at.getX() + 8 - camera.x),
        (float) (at.getY() + 8 - camera.y),
        (float) (at.getZ() + 8 - camera.z));
  }

  /** A pack may leave out all mobs, or all but the player and what they ride. */
  private Iterable<Entity> casters(Minecraft mc) {
    if (rules.on("shadowEntities")) return mc.level.entitiesForRendering();
    if (!rules.on("shadowPlayer") || mc.player == null) return List.of();
    var ridden = mc.player.getRootVehicle();
    return ridden == mc.player ? List.of(mc.player) : List.of(mc.player, ridden);
  }

  /** Mobs and block entities, also those behind the camera and the player's own body. */
  private void submit(LevelRenderState level, Vec3 camera, SubmitNodeStorage things) {
    var mc = Minecraft.getInstance();
    var pose = new PoseStack();
    var time = mc.getDeltaTracker();
    var state = level.cameraRenderState;
    var entities = mc.levelRenderer.entityRenderDispatcher();
    for (var entity : casters(mc)) {
      // A new entity has no last position to move from yet.
      if (entity.tickCount == 0
          || entity.isSpectator()
          || !entity.shouldRender(camera.x, camera.y, camera.z)) continue;
      var box = entity.getBoundingBox().inflate(0.5).move(-camera.x, -camera.y, -camera.z);
      if (!reach.testAab(
          (float) box.minX,
          (float) box.minY,
          (float) box.minZ,
          (float) box.maxX,
          (float) box.maxY,
          (float) box.maxZ)) continue;
      var middle = box.getCenter();
      double size = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
      if (!shades((float) middle.x, (float) middle.y, (float) middle.z, (float) size / 2)) continue;
      boolean moves = !mc.level.tickRateManager().isEntityFrozen(entity);
      var drawn = entities.extractEntity(entity, time.getGameTimeDeltaPartialTick(moves));
      drawn.nameTag = null;
      drawn.scoreText = null;
      drawn.shadowPieces.clear();
      entities.submit(
          drawn,
          state,
          drawn.x - camera.x,
          drawn.y - camera.y,
          drawn.z - camera.z,
          pose,
          things);
    }
    if (!rules.on("shadowBlockEntities")) return;
    var blocks = mc.levelRenderer.blockEntityRenderDispatcher();
    for (var section : drawn)
      section.blockEntities(
          block -> {
            var drawn = blocks.tryExtractRenderState(block, Game.partial(level), null, false);
            if (drawn == null) return;
            var at = drawn.blockPos;
            pose.pushPose();
            pose.translate(at.getX() - camera.x, at.getY() - camera.y, at.getZ() - camera.z);
            blocks.submit(drawn, pose, things, state);
            pose.popPose();
          });
  }

  @Override
  public void close() {
    pipelines.close();
    terrain.close();
    depth.close();
    if (solidDepth != null) solidDepth.close();
    smaller.values().forEach(Image::close);
    colors.values().forEach(ColorBuffer::close);
  }
}
