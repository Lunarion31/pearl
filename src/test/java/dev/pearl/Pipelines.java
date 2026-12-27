package dev.pearl;

import java.nio.ByteBuffer;

/** Shows other tests what Metal gets to read. */
public final class Pipelines {
  private Pipelines() {}

  /** The Metal code for a shader in SPIR-V. */
  public static String metal(ByteBuffer code, boolean vertex) {
    return Msl.translate(
        code.duplicate(), "main", vertex ? Msl.corners(code) : Msl.FRAGMENT);
  }

  /** The same for a program that draws nothing. */
  public static String compute(ByteBuffer code) {
    return Msl.translate(code.duplicate(), "main", Msl.COMPUTE);
  }
}
