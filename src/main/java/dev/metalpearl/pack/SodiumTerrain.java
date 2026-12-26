package dev.metalpearl.pack;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.lang.invoke.MethodHandle;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shadows of the terrain Sodium builds. It keeps sections in regions of 8 by 4 by 8, and the corners
 * of a section's faces one after the other in a buffer many regions share.
 */
final class SodiumTerrain extends ShadowTerrain {
  private static final int REGION = 256, SIDES = 7;

  /** Sodium's own objects, looked up by name. */
  private static final class Its {
    static final String RENDER = "net.caffeinemc.mods.sodium.client.render.";
    static final String REGION = RENDER + "chunk.region.RenderRegion";
    static final String DATA = RENDER + "chunk.data.SectionRenderDataUnsafe";
    static final String PASSES = RENDER + "chunk.terrain.DefaultTerrainRenderPasses";

    static final MethodHandle RENDERER =
        Sodium.method(RENDER + "SodiumWorldRenderer", "instanceNullable", Object.class);
    static final MethodHandle MANAGER =
        Sodium.field(RENDER + "SodiumWorldRenderer", "renderSectionManager", Object.class);
    static final MethodHandle REGIONS =
        Sodium.field(RENDER + "chunk.RenderSectionManager", "regions", Object.class);
    static final MethodHandle LOADED =
        Sodium.method(RENDER + "chunk.region.RenderRegionManager", "getLoadedRegions", Collection.class);
    static final MethodHandle X = Sodium.method(REGION, "getOriginX", int.class);
    static final MethodHandle Y = Sodium.method(REGION, "getOriginY", int.class);
    static final MethodHandle Z = Sodium.method(REGION, "getOriginZ", int.class);
    static final MethodHandle RESOURCES = Sodium.method(REGION, "getResources", Object.class);
    static final MethodHandle FACES =
        Sodium.method(REGION + "$DeviceResources", "getGeometryBuffer", GpuBuffer.class);
    static final MethodHandle STORAGE =
        Sodium.method(REGION, "getStorage", Object.class, Object.class);
    static final MethodHandle CULLED =
        Sodium.method(REGION, "getCulledBlockEntities", Object.class, int.class);
    static final MethodHandle GLOBAL =
        Sodium.method(REGION, "getGlobalBlockEntities", Object.class, int.class);
    static final MethodHandle ENTRY =
        Sodium.method(
            RENDER + "chunk.data.SectionRenderDataStorage", "getDataPointer", long.class, int.class);
    static final MethodHandle FIRST =
        Sodium.method(DATA, "getBaseVertex", long.class, long.class);
    static final MethodHandle COUNT =
        Sodium.method(DATA, "getVertexCount", long.class, long.class, int.class);
    static final MethodHandle INDEX =
        Sodium.method(
            RENDER + "chunk.LocalSectionIndex", "pack", int.class, int.class, int.class, int.class);

    /** What Sodium calls each of the game's layers. */
    static final Object[] LAYER =
        Arrays.stream(LAYERS)
            .map(layer -> Sodium.call(Sodium.field(PASSES, layer.name(), Object.class)))
            .toArray();
  }

  /** Eight by four by eight sections, and what is the same for all of them in this frame. */
  private static final class Region {
    final Object region;
    final Section[] sections = new Section[REGION];
    final Object[] storages = new Object[LAYERS.length];
    GpuBuffer faces;
    int frame;

    Region(Object region) throws Throwable {
      this.region = region;
      int x = (int) Its.X.invokeExact(region);
      int y = (int) Its.Y.invokeExact(region);
      int z = (int) Its.Z.invokeExact(region);
      for (int i = 0; i < REGION; i++)
        sections[i] =
            new Section(
                this, i, new BlockPos(x + (i >> 5) * 16, y + (i & 3) * 16, z + (i >> 2 & 7) * 16));
    }

    void look(int now) throws Throwable {
      if (frame == now) return;
      frame = now;
      var resources = (Object) Its.RESOURCES.invokeExact(region);
      faces = resources == null ? null : (GpuBuffer) Its.FACES.invokeExact(resources);
      for (int i = 0; i < storages.length; i++)
        storages[i] =
            faces == null ? null : (Object) Its.STORAGE.invokeExact(region, Its.LAYER[i]);
    }
  }

  private static final class Section extends ShadowTerrain.Section {
    final Region region;
    final int index;
    final BlockPos origin;
    // Of each layer, the first corner and how many.
    final long[] first = new long[LAYERS.length], count = new long[LAYERS.length];

    Section(Region region, int index, BlockPos origin) {
      this.region = region;
      this.index = index;
      this.origin = origin;
    }

    @Override
    BlockPos origin() {
      return origin;
    }

    @Override
    boolean look() {
      boolean changed = false;
      try {
        region.look(frames);
        for (int layer = 0; layer < LAYERS.length; layer++) {
          var storage = region.storages[layer];
          long first = 0, count = 0;
          if (storage != null) {
            long entry = (long) Its.ENTRY.invokeExact(storage, index);
            first = (long) Its.FIRST.invokeExact(entry);
            for (int side = 0; side < SIDES; side++)
              count += (long) Its.COUNT.invokeExact(entry, side);
          }
          var part = parts[layer];
          if (count == this.count[layer]
              && (count == 0 || first == this.first[layer] && part.faces() == region.faces))
            continue;
          changed = true;
          this.first[layer] = first;
          this.count[layer] = count;
          parts[layer] =
              count == 0
                  ? null
                  : split(
                      region.faces,
                      new int[] {
                        origin.getX(), origin.getY(), origin.getZ(), 0, (int) first, 0, 0, 0
                      },
                      (int) (count / 4),
                      4);
        }
      } catch (Throwable e) {
        throw Sodium.thrown(e);
      }
      return changed;
    }

    @Override
    void blockEntities(Consumer<BlockEntity> each) {
      try {
        for (var some :
            new Object[] {
              (Object) Its.CULLED.invokeExact(region.region, index),
              (Object) Its.GLOBAL.invokeExact(region.region, index)
            })
          if (some instanceof BlockEntity[] blocks) for (var block : blocks) each.accept(block);
      } catch (Throwable e) {
        throw Sodium.thrown(e);
      }
    }
  }

  private static int frames;

  private Object world;
  private Map<Object, Region> regions = new IdentityHashMap<>();

  /** Makes sure that Sodium has all of this and numbers its sections as expected. */
  static void check() {
    for (int i = 0; i < REGION; i++)
      if (!Sodium.call(Its.INDEX, i >> 5, i & 3, i >> 2 & 7).equals(i))
        throw new IllegalStateException("Section " + i + " is somewhere else");
  }

  @Override
  boolean repeats(ChunkSectionLayer layer) {
    // Shadows of see-through faces do not depend on their order.
    return true;
  }

  @Override
  Object world() {
    try {
      var renderer = (Object) Its.RENDERER.invokeExact();
      return !Sodium.wide() || renderer == null
          ? null
          : (Object) Its.MANAGER.invokeExact(renderer);
    } catch (Throwable e) {
      throw Sodium.thrown(e);
    }
  }

  @Override
  void sections(Consumer<ShadowTerrain.Section> each) {
    var now = world();
    if (now != world) regions.clear();
    world = now;
    var kept = new IdentityHashMap<Object, Region>();
    try {
      var manager = (Object) Its.REGIONS.invokeExact(now);
      for (var region : (Collection<?>) Its.LOADED.invokeExact(manager)) {
        var known = regions.get(region);
        if (known == null) known = new Region(region);
        kept.put(region, known);
        for (var section : known.sections) each.accept(section);
      }
    } catch (Throwable e) {
      throw Sodium.thrown(e);
    }
    regions = kept;
  }

  @Override
  int look(List<ShadowTerrain.Section> near, boolean moved) {
    frames++;
    for (var section : near) moved |= section.look();
    if (moved) list(near);
    return 0;
  }
}
