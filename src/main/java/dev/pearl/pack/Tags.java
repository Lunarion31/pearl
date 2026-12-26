package dev.pearl.pack;

import java.util.*;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.system.MemoryUtil;

/**
 * Tells a pack which mob, block entity or item a vertex belongs to. The game draws many of them at
 * once, so a uniform cannot. Each combination of ids gets a number below 256 instead, which fits a
 * byte the game leaves unused in every vertex, and a table on the GPU turns it back into ids.
 *
 * <p>Things pass through twice: they are submitted one by one, which is when it is known what they
 * are, and turned into vertices later. Both happen on the render thread.
 */
public final class Tags {
  static final int COUNT = 256;

  /** Something submitted for drawing that remembers its number. */
  public interface Tagged {
    int pearl$tag();
  }

  /** An item model that remembers its item. */
  public interface Itemized {
    void pearl$item(Item item);
  }

  /**
   * What terrain keeps for the block being built: its state, its place in the section, and with
   * Sodium the side of the next face.
   */
  private static final ThreadLocal<int[]> BLOCK = ThreadLocal.withInitial(() -> new int[3]);

  /** Terrain is built on other threads, so this is never changed, only replaced. */
  private static volatile Map<Integer, ChunkSectionLayer> layers = Map.of();

  private record Tag(int entity, int blockEntity, int item, int block) {}

  private static final Map<Tag, Integer> numbers = new HashMap<>();
  private static final List<Tag> tags = new ArrayList<>();
  private static Ids ids;
  private static boolean blocks;
  private static boolean full;
  private static int version;

  private static int entity, blockEntity, item;
  private static boolean inBlockEntity;
  private static int current;
  private static int writing;

  private Tags() {}

  /**
   * A frame starts.
   *
   * @param now the ids of the pack in use, or null
   * @param movingBlocks the pack draws moving blocks itself. Their vertices have no unused byte, so
   *     the number shares one with the light, which the game's own shader would not expect.
   */
  static void begin(Ids now, boolean movingBlocks) {
    if (now != ids || full) {
      ids = now;
      full = false;
      numbers.clear();
      tags.clear();
      number(new Tag(Ids.UNKNOWN, Ids.UNKNOWN, Ids.UNKNOWN, Ids.UNKNOWN));
    }
    blocks = movingBlocks;
    entity = blockEntity = item = Ids.UNKNOWN;
    inBlockEntity = false;
    current = writing = 0;
  }

  /** Changes whenever the table does. */
  static int version() {
    return version;
  }

  static int[] table() {
    var out = new int[COUNT * 4];
    Arrays.fill(out, Ids.UNKNOWN);
    int at = 0;
    for (var tag : tags) {
      out[at++] = tag.entity;
      out[at++] = tag.blockEntity;
      out[at++] = tag.item;
      out[at++] = tag.block;
    }
    return out;
  }

  private static int number(Tag tag) {
    var known = numbers.get(tag);
    if (known != null) return known;
    if (tags.size() == COUNT) {
      // The table starts over next frame. Until then this one thing reads as unknown.
      full = true;
      return 0;
    }
    numbers.put(tag, tags.size());
    tags.add(tag);
    version++;
    return tags.size() - 1;
  }

  private static void changed() {
    current = number(new Tag(entity, blockEntity, item, Ids.UNKNOWN));
  }

  /** Everything submitted from here on belongs to this mob, or to none. */
  public static void entity(EntityType<?> type) {
    if (ids == null) return;
    entity = type == null ? Ids.UNKNOWN : ids.entity(type);
    changed();
  }

  public static void blockEntity(BlockState state) {
    if (ids == null) return;
    inBlockEntity = state != null;
    blockEntity = state == null ? Ids.UNKNOWN : ids.block(state);
    changed();
  }

  /** Whether what is submitted now belongs to a block with a model of its own. */
  static boolean inBlockEntity() {
    return inBlockEntity;
  }

  public static void item(Item now) {
    if (ids == null) return;
    item = now == null ? Ids.UNKNOWN : ids.item(now);
    changed();
  }

  /** The number for something submitted now. */
  public static int current() {
    return current;
  }

  /** The vertices of this submitted thing come next. */
  public static void write(Object submitted, BlockState moving) {
    writing = ids != null && submitted instanceof Tagged tagged ? tagged.pearl$tag() : 0;
    if (moving == null) return;
    var tag = ids == null || !blocks || writing >= tags.size() ? null : tags.get(writing);
    writing =
        tag == null
            ? 0
            : number(new Tag(tag.entity, tag.blockEntity, tag.item, ids.block(moving)));
  }

  public static void written() {
    writing = 0;
  }

  /** The number for the vertex being written. */
  public static int writing() {
    return writing;
  }

  /** The same for a vertex without a normal, which only the pack's own shaders may see. */
  public static int writingBlock() {
    return blocks ? writing : 0;
  }

  /** What terrain faces built on this thread belong to. The array stays the same per thread. */
  public static int[] block() {
    return BLOCK.get();
  }

  /**
   * @param now which blocks go to another layer from here on, by their state
   * @return whether that changed, and all terrain has to be built again
   */
  static boolean layers(Map<Integer, ChunkSectionLayer> now) {
    if (now.equals(layers)) return false;
    layers = now;
    return true;
  }

  /** Where the pack wants a face of the block being built on this thread. Liquids stay. */
  public static ChunkSectionLayer layer(ChunkSectionLayer usual) {
    var moved = layers;
    if (moved.isEmpty()) return usual;
    int state = BLOCK.get()[0];
    return state < 0 ? usual : moved.getOrDefault(state, usual);
  }

  /** How the game shades a face by its direction: 0 down, 1 up, 2 north and south, 3 west and east. */
  public static int side(BakedQuad face) {
    // Liquids have no material, and the shader does not ask for their side.
    var material = face.materialInfo();
    var pretended = material == null ? null : material.shadeDirectionOverride();
    return side(pretended == null ? face.direction() : pretended);
  }

  static int side(Direction direction) {
    int side = direction.ordinal();
    return side < 2 ? side : side / 2 + 1;
  }

  /**
   * Writes the block into a terrain face.
   *
   * @param at the last number the game writes, with the 8 unused bytes behind it
   */
  public static void face(long at, int[] block, int side) {
    MemoryUtil.memPutInt(at + 4, block[0] | side << 29);
    MemoryUtil.memPutInt(at + 8, block[1]);
  }

  /** The shader unpacks this again, see Geometry. The face's side goes in between. */
  public static void building(int state, boolean fluid, int x, int y, int z, int light) {
    var block = BLOCK.get();
    block[0] = state | (fluid ? 1 << 31 : 0);
    block[1] = x & 15 | (y & 15) << 4 | (z & 15) << 8 | light << 12;
  }
}
