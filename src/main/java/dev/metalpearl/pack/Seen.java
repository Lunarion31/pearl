package dev.metalpearl.pack;

import org.joml.*;
import org.joml.Math;

/**
 * Where something has to be to cast its shadow into the picture: in what the camera sees, or on the
 * way from there to the sun. Places count from the camera, in blocks.
 *
 * <p>The four sides of the picture bound what the camera sees. A side the sun shines in through does
 * not bound anything on the way to the sun. Each such side makes way for the planes through the edges
 * it has with the others, which run along the light.
 */
final class Seen {
  // Packs also read the map around a spot to blur the edges of shadows.
  private static final float BLUR = 16;
  private static final int SIDES = 4;
  private static final int PLANE = 5;

  // Numbers of each: the direction to the inside, how far inside the camera is, and how much further
  // a cube reaches than its middle, for each block of half its size.
  private final float[] planes = new float[(SIDES + SIDES) * PLANE];
  private int size;

  /**
   * @param picture turns places into the picture, like in OpenGL
   * @param sun the direction to the sun, or to the moon at night
   */
  void set(Matrix4fc picture, Vector3fc sun) {
    var sides = new Vector4f[SIDES];
    var towards = new float[SIDES];
    size = 0;
    for (int i = 0; i < SIDES; i++) {
      sides[i] = picture.frustumPlane(i, new Vector4f());
      towards[i] = sun.dot(sides[i].x, sides[i].y, sides[i].z);
      if (towards[i] >= 0) add(sides[i]);
    }
    for (int i = 0; i < SIDES; i++)
      for (int j = 0; j < SIDES; j++)
        if (towards[i] > 0 && towards[j] < 0)
          add(
              sides[i]
                  .mul(-towards[j], new Vector4f())
                  .add(sides[j].mul(towards[i], new Vector4f())));
  }

  private void add(Vector4f plane) {
    float length = Vector3f.length(plane.x, plane.y, plane.z);
    // Opposite sides of a very narrow picture leave nothing to go by.
    if (!(length > 1e-4f)) return;
    planes[size++] = plane.x / length;
    planes[size++] = plane.y / length;
    planes[size++] = plane.z / length;
    planes[size++] = plane.w / length + BLUR;
    planes[size++] = (Math.abs(plane.x) + Math.abs(plane.y) + Math.abs(plane.z)) / length;
  }

  /** Whether a cube may cast a shadow into the picture, by its middle and half its size. */
  boolean shades(float x, float y, float z, float half) {
    for (int i = 0; i < size; i += PLANE)
      if (planes[i] * x + planes[i + 1] * y + planes[i + 2] * z + planes[i + 3]
          < -half * planes[i + 4]) return false;
    return true;
  }
}
