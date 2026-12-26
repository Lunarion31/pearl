package dev.metalpearl;

import java.nio.ByteBuffer;

/** Shows other tests what Metal gets to read. */
public final class Pipelines {
  private Pipelines() {}

  /** The Metal code for a shader in SPIR-V. */
  public static String metal(ByteBuffer code, boolean vertex) {
    return Pipeline.translate(
        code.duplicate(), "main", vertex ? Pipeline.corners(code) : Pipeline.FRAGMENT);
  }

  /** The same for a program that draws nothing. */
  public static String compute(ByteBuffer code) {
    return Pipeline.translate(code.duplicate(), "main", Pipeline.COMPUTE);
  }
}
