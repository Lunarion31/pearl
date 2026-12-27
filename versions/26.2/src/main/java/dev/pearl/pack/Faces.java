package dev.pearl.pack;

import org.lwjgl.system.MemoryUtil;

/**
 * What terrain keeps for packs in this version. A corner has two numbers for its light, of which
 * only the lower halves are in use. The four corners of a face have room for 8 bytes there, which
 * hold the block like in later versions. Terrain is also never see-through by the color of its
 * corners, so alpha holds how dark the game makes them. The game's own shader is told to look away,
 * see Corners.
 */
public final class Faces {
  private static final int CORNER = 28, LIGHT = 24;

  private Faces() {}

  /** Draws blocks for terrain, and not for something that moves. */
  public interface Terrain {
    void pearl$terrain();
  }

  /** What a corner holds, with both bytes where they go in the light. */
  private static int part(int corner, int first, int second) {
    int both = (corner < 2 ? first : second) >>> (corner & 1) * 16;
    return (both & 0xff) << 8 | (both & 0xff00) << 16;
  }

  /** The same for a corner of a liquid that is built on this thread. */
  public static int part(int corner) {
    var block = Tags.block();
    return part(corner, block[0], block[1]);
  }

  /** Writes the block into the last four corners of a buffer. */
  public static void mark(long last, int side) {
    var block = Tags.block();
    int first = block[0] | side << 29;
    for (int corner = 0; corner < 4; corner++) {
      long at = last - (3 - corner) * CORNER + LIGHT;
      MemoryUtil.memPutInt(
          at, MemoryUtil.memGetInt(at) & 0xff00ff | part(corner, first, block[1]));
    }
  }

  public static int shaded(int color, int shade) {
    return color & 0xffffff | shade << 24;
  }
}
