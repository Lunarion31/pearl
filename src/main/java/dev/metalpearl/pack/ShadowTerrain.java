package dev.metalpearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import java.nio.*;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Matrix4fc;

/**
 * Terrain for the shadow map. The game draws each layer of each section by itself, which takes
 * thousands of calls when the sun sees everything around the player. Here one call draws the same
 * few hundred faces again and again, and a table tells the vertex shader which ones they are this
 * time. {@link Geometry} holds the other half of this. {@link GameTerrain} and {@link SodiumTerrain}
 * know where the faces are.
 */
abstract class ShadowTerrain implements AutoCloseable {
  /**
   * Faces per repeat. A part is cut into repeats of the first size. What is left takes the smallest
   * size it fits in, because the GPU works on the unused faces of a repeat too.
   */
  static final int[] SIZES = {256, 128, 64, 32, 16};

  /**
   * Numbers per line of the table, which is two texels: the place of the section, how many faces,
   * the first of them, what they share, and how many vertices of the section come before.
   */
  static final int LINE = 8;

  static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
  static final int TEXEL = BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT.blockSize();

  /**
   * One layer of a section, with its lines of the table.
   *
   * @param whole repeats of the first size
   * @param rest the last repeat, or nothing
   * @param size which size the last repeat has
   */
  record Part(GpuBuffer faces, int[] whole, int[] rest, int size) {}

  /** A section of the world, and where its faces were when they were last looked up. */
  abstract static class Section {
    final Part[] parts = new Part[LAYERS.length];
    // Of its see-through part, if that is drawn by itself.
    int line;

    /** Its first block. */
    abstract BlockPos origin();

    /** Finds its faces again if they are not where they were. Returns whether that was so. */
    abstract boolean look();

    abstract void blockEntities(Consumer<BlockEntity> each);
  }

  /** Grows, and keeps its memory from frame to frame. */
  private static final class Numbers {
    int[] all = new int[1024];
    int size;

    void add(int[] more) {
      if (size + more.length > all.length) all = Arrays.copyOf(all, (size + more.length) * 2);
      System.arraycopy(more, 0, all, size, more.length);
      size += more.length;
    }
  }

  /** Repeats that share a pipeline and a buffer, by size. */
  private static final class Repeats {
    final GpuBuffer faces;
    final Numbers[] lines = new Numbers[SIZES.length];
    final int[] first = new int[SIZES.length];

    Repeats(GpuBuffer faces) {
      this.faces = faces;
      Arrays.setAll(lines, i -> new Numbers());
    }
  }

  private final Map<ChunkSectionLayer, List<Repeats>> repeated =
      new EnumMap<>(ChunkSectionLayer.class);
  private ByteBuffer lines = bytes(0);
  private GpuBuffer table;
  private GpuBufferSlice transform;
  private boolean changed;
  GpuBuffer corners;

  ShadowTerrain() {
    for (var layer : LAYERS) if (repeats(layer)) repeated.put(layer, new ArrayList<>());
  }

  /** Whether the order of faces in this layer does not matter, so few calls can draw it. */
  abstract boolean repeats(ChunkSectionLayer layer);

  /** Something else whenever the world or its terrain was started over. Null if there is none. */
  abstract Object world();

  /** Goes through all sections there are, built or not. */
  abstract void sections(Consumer<Section> each);

  /**
   * Finds out what to draw. Call this outside a render pass.
   *
   * @param near the sections to draw, in this order
   * @param moved the list is not the same as last time
   */
  final void prepare(List<Section> near, boolean moved, Matrix4fc view) {
    int most = Math.max(SIZES[0] * 6, look(near, moved));
    if (changed) upload();
    changed = false;
    corners = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(most);
    transform = transform(view);
  }

  /**
   * Looks at every section and calls {@link #list} if something changed.
   *
   * @return the most corners any see-through part takes from the shared list
   */
  abstract int look(List<Section> near, boolean moved);

  /** What the game's terrain shader reads: the camera's rotation and the size of the atlas. */
  static GpuBufferSlice transform(Matrix4fc view) {
    var atlas = atlas();
    return RenderSystem.getDynamicUniforms()
        .writeTerrainTransform(view, atlas.getWidth(0), atlas.getHeight(0));
  }

  /**
   * Cuts a part into repeats.
   *
   * @param head a line of the table for the start of the part
   * @param texels from one face to the next
   */
  static Part split(GpuBuffer faces, int[] head, int count, int texels) {
    int most = SIZES[0], left = count % most;
    var whole = new int[count / most * LINE];
    for (int i = 0; i < count / most; i++)
      System.arraycopy(line(head, i * most, most, texels), 0, whole, i * LINE, LINE);
    int size = 0;
    while (size + 1 < SIZES.length && SIZES[size + 1] >= left) size++;
    var rest = left == 0 ? new int[0] : line(head, count - left, left, texels);
    return new Part(faces, whole, rest, size);
  }

  static int[] line(int[] head, int first, int faces, int texels) {
    var line = head.clone();
    line[3] = faces;
    line[4] += first * texels;
    line[6] = first * 4;
    return line;
  }

  /** Puts the table together: first what is drawn in few calls, then the see-through parts. */
  final void list(List<Section> near) {
    changed = true;
    int size = 0;
    for (var all : repeated.values())
      for (var repeats : all) for (var lines : repeats.lines) lines.size = 0;
    for (var section : near) {
      for (var layer : LAYERS) {
        var part = section.parts[layer.ordinal()];
        if (part == null) continue;
        size += part.rest.length;
        var all = repeated.get(layer);
        if (all == null) continue;
        size += part.whole.length;
        var repeats = repeats(all, part.faces);
        repeats.lines[0].add(part.whole);
        repeats.lines[part.size].add(part.rest);
      }
    }
    if (lines.capacity() < size * Integer.BYTES) lines = bytes(size * 2 * Integer.BYTES);
    var out = lines.clear().asIntBuffer();
    for (var all : repeated.values()) {
      all.removeIf(repeats -> Arrays.stream(repeats.lines).allMatch(lines -> lines.size == 0));
      for (var repeats : all)
        for (int i = 0; i < SIZES.length; i++) {
          repeats.first[i] = out.position() / LINE;
          out.put(repeats.lines[i].all, 0, repeats.lines[i].size);
        }
    }
    if (!repeats(ChunkSectionLayer.TRANSLUCENT))
      for (var section : near) {
        var part = section.parts[ChunkSectionLayer.TRANSLUCENT.ordinal()];
        if (part == null) continue;
        section.line = out.position() / LINE;
        out.put(part.rest);
      }
    lines.limit(out.position() * Integer.BYTES);
  }

  /** There are only a few buffers, so this is faster than a map. */
  private static Repeats repeats(List<Repeats> all, GpuBuffer faces) {
    for (int i = 0; i < all.size(); i++) if (all.get(i).faces == faces) return all.get(i);
    var added = new Repeats(faces);
    all.add(added);
    return added;
  }

  private void upload() {
    int size = lines.limit();
    if (size == 0) return;
    if (table == null || table.size() < size) {
      if (table != null) table.close();
      table = PackRenderer.texels("Shader pack sections", lines.capacity());
    }
    RenderSystem.getDevice()
        .createCommandEncoder()
        .writeToBuffer(table.slice(0, size), lines.duplicate());
  }

  final void drawOpaque(RenderPass pass) {
    bind(pass);
    for (var layer : LAYERS) if (!layer.translucent()) draw(pass, layer);
  }

  void drawTranslucent(RenderPass pass) {
    bind(pass);
    draw(pass, ChunkSectionLayer.TRANSLUCENT);
  }

  private void draw(RenderPass pass, ChunkSectionLayer layer) {
    var all = repeated.get(layer);
    if (all.isEmpty()) return;
    pass.setIndexBuffer(
        corners, RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).type());
    pipeline(pass, layer);
    for (var repeats : all) {
      pass.setUniform("TerrainVertexBuffer", repeats.faces.slice());
      for (int i = 0; i < SIZES.length; i++) {
        int count = repeats.lines[i].size / LINE;
        if (count > 0) pass.drawIndexed(SIZES[i] * 6, count, 0, 0, repeats.first[i]);
      }
    }
  }

  static void pipeline(RenderPass pass, ChunkSectionLayer layer) {
    pass.setPipeline(
        RenderSystem.getCompiledPipeline(
            layer.pipeline(false, false, false, false, null, false), pass.activeSubpass()));
  }

  /** The same as the game binds for its terrain, and the table. */
  final void bind(RenderPass pass) {
    RenderSystem.bindDefaultUniforms(pass);
    var samplers = RenderSystem.getSamplerCache();
    pass.setUniform("TerrainUniform", transform);
    pass.setUniform("Sampler0", atlas(), samplers.getClampToEdge(FilterMode.NEAREST, true));
    pass.setUniform(
        "Sampler2",
        Minecraft.getInstance().gameRenderer.lightmap(),
        samplers.getClampToEdge(FilterMode.LINEAR));
    if (table != null) pass.setUniform(Geometry.SECTIONS, table.slice());
  }

  private static GpuTextureView atlas() {
    return Minecraft.getInstance()
        .getTextureManager()
        .getTexture(TextureAtlas.LOCATION_BLOCKS)
        .textureView();
  }

  private static ByteBuffer bytes(int size) {
    return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
  }

  @Override
  public void close() {
    if (table != null) table.close();
  }
}
