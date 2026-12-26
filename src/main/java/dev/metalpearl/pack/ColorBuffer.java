package dev.metalpearl.pack;

import org.joml.*;

/**
 * One of a pack's color buffers. The world is drawn to the front. Full-screen passes read the front
 * and write the back, then the two trade places.
 */
final class ColorBuffer implements AutoCloseable {
  final int index;
  final Pack.Target target;
  private final Vector4fc usual;
  // Some pass draws only a part of it, so what the back holds shows through.
  private final boolean partial;
  Image front, back;

  ColorBuffer(
      int index,
      Pack.Target target,
      boolean partial,
      boolean mipmaps,
      boolean computed,
      int width,
      int height) {
    this("colortex", index, target, partial, mipmaps, computed, width, height);
  }

  /**
   * @param kind colortex or shadowcolor. The latter starts out white.
   */
  ColorBuffer(
      String kind,
      int index,
      Pack.Target target,
      boolean partial,
      boolean mipmaps,
      boolean computed,
      int width,
      int height) {
    this.index = index;
    this.target = target;
    this.partial = partial;
    boolean shadow = kind.equals("shadowcolor");
    // The old gdepth buffer is white, which counts as far away. The first one shows the fog.
    usual = shadow ? new Vector4f(1) : index == 0 ? null : new Vector4f(index == 1 ? 1 : 0);
    var name = kind + index;
    front = new Image(name + " a", target.format(), width, height, mipmaps, computed);
    back = new Image(name + " b", target.format(), width, height, mipmaps, computed);
    var start = target.clear() ? empty(new Vector4f(0)) : new Vector4f(0);
    front.clear(start);
    back.clear(start);
  }

  /**
   * What an untouched pixel holds. The first buffer starts as the sky's fog color. A pack can ask
   * for something else.
   */
  Vector4fc empty(Vector4fc fog) {
    return target.color() != null ? target.color() : usual != null ? usual : fog;
  }

  /**
   * Starts a frame for a buffer that does not keep its contents.
   *
   * @param drawn something else fills or clears the front
   */
  void begin(boolean drawn, Vector4fc fog) {
    if (!target.clear()) return;
    if (!drawn) front.clear(empty(fog));
    if (partial) back.clear(empty(fog));
  }

  void swap() {
    var written = back;
    back = front;
    front = written;
  }

  @Override
  public void close() {
    front.close();
    back.close();
  }
}
