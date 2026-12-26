package dev.metalpearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Shadows of the terrain the game itself builds. */
final class GameTerrain extends ShadowTerrain {
  /** A mesh keeps its faces in their place for as long as it is in use. */
  static final class Section extends ShadowTerrain.Section {
    final RenderSection section;
    private SectionMesh mesh;

    Section(RenderSection section) {
      this.section = section;
    }

    @Override
    BlockPos origin() {
      return section.getRenderOrigin();
    }

    @Override
    boolean look() {
      var mesh = section.getSectionMesh();
      if (this.mesh == mesh) return false;
      this.mesh = mesh;
      var dispatcher = dispatcher();
      for (var layer : LAYERS) {
        var draw = mesh.getSectionDraw(layer);
        var place = draw == null ? null : dispatcher.getRenderSectionSlice(mesh, layer);
        Part part = null;
        if (place != null) {
          int count = draw.indexCount() / 6, size = layer.vertexBufferFaceSize();
          long start = place.vertexBufferOffset();
          // The game writes all faces of a layer first and what they share after them.
          long baked = start + (long) count * size;
          var at = origin();
          var head =
              new int[] {
                at.getX(), at.getY(), at.getZ(), 0, (int) (start / TEXEL), (int) (baked / TEXEL), 0, 0
              };
          part =
              layer.translucent()
                  ? new Part(place.vertexBuffer(), null, line(head, 0, count, 0), 0)
                  : split(place.vertexBuffer(), head, count, size / TEXEL);
        }
        parts[layer.ordinal()] = part;
      }
      return true;
    }

    @Override
    void blockEntities(Consumer<BlockEntity> each) {
      section.getSectionMesh().getRenderableBlockEntities().forEach(each);
    }
  }

  /**
   * See-through faces are sorted, so each section keeps its own order of corners. There are three
   * numbers per section: its line in the table, how many corners, and the first one.
   */
  private record Sorted(GpuBuffer faces, GpuBuffer corners, IndexType type, IntArrayList draws) {}

  private final List<Sorted> translucent = new ArrayList<>();
  private ViewArea area;
  private final List<Section> all = new ArrayList<>();

  private static SectionRenderDispatcher dispatcher() {
    return Minecraft.getInstance().levelRenderer.sectionRenderDispatcher();
  }

  @Override
  boolean repeats(ChunkSectionLayer layer) {
    return !layer.translucent();
  }

  @Override
  Object world() {
    return Minecraft.getInstance().levelRenderer.viewArea();
  }

  @Override
  void sections(Consumer<ShadowTerrain.Section> each) {
    var now = Minecraft.getInstance().levelRenderer.viewArea();
    if (now != area) {
      area = now;
      all.clear();
      // The game moves these along with the camera and never replaces them.
      for (var section : now.getSections()) all.add(new Section(section));
    }
    all.forEach(each);
  }

  @Override
  int look(List<ShadowTerrain.Section> near, boolean moved) {
    var dispatcher = dispatcher();
    // The game frees places in its buffers from other threads.
    dispatcher.lock();
    try {
      for (var section : near) moved |= section.look();
      if (moved) list(near);
      // The game sorts these again as the camera moves, so this cannot be kept.
      return sort(dispatcher, near);
    } finally {
      dispatcher.unlock();
    }
  }

  /** Lists the see-through parts. Returns the most corners any takes from the shared list. */
  private int sort(SectionRenderDispatcher dispatcher, List<ShadowTerrain.Section> near) {
    var layer = ChunkSectionLayer.TRANSLUCENT;
    translucent.clear();
    int most = 0;
    for (var section : near) {
      var part = section.parts[layer.ordinal()];
      if (part == null) continue;
      var mesh = ((Section) section).mesh;
      var draw = mesh.getSectionDraw(layer);
      Sorted group;
      int first = 0;
      if (draw.hasCustomIndexBuffer()) {
        var place = dispatcher.getRenderSectionSlice(mesh, layer);
        if (place == null || place.indexBuffer() == null) continue;
        group = sorted(part.faces(), place.indexBuffer(), draw.indexType());
        first = (int) (place.indexBufferOffset() / draw.indexType().bytes);
      } else {
        group = sorted(part.faces(), null, null);
        most = Math.max(most, draw.indexCount());
      }
      group.draws.add(section.line);
      group.draws.add(draw.indexCount());
      group.draws.add(first);
    }
    return most;
  }

  private Sorted sorted(GpuBuffer faces, GpuBuffer corners, IndexType type) {
    for (int i = 0; i < translucent.size(); i++) {
      var group = translucent.get(i);
      if (group.faces == faces && group.corners == corners && group.type == type) return group;
    }
    var added = new Sorted(faces, corners, type, new IntArrayList());
    translucent.add(added);
    return added;
  }

  @Override
  void drawTranslucent(RenderPass pass) {
    bind(pass);
    var shared = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
    pipeline(pass, ChunkSectionLayer.TRANSLUCENT);
    for (var group : translucent) {
      pass.setUniform("TerrainVertexBuffer", group.faces.slice());
      if (group.corners == null) pass.setIndexBuffer(corners, shared.type());
      else pass.setIndexBuffer(group.corners, group.type);
      var draws = group.draws;
      for (int i = 0; i < draws.size(); i += 3)
        pass.drawIndexed(draws.getInt(i + 1), 1, draws.getInt(i + 2), 0, draws.getInt(i));
    }
  }
}
