package dev.metalpearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.*;
import dev.metalpearl.*;
import java.nio.ByteBuffer;

/**
 * How far away the middle of the picture is, which packs focus on. The GPU notes it down after a
 * frame, and a later frame reads it without waiting for anything.
 */
final class Focus implements AutoCloseable {
  // Nothing is written yet as long as there is a zero.
  private static final String LOOK =
      """
      #version 450
      layout(local_size_x = 1) in;
      layout(binding = 0) uniform sampler2D seen;
      layout(std430, binding = 0) writeonly buffer Focus { float depth; };
      void main() {
        depth = max(texelFetch(seen, textureSize(seen, 0) / 2, 0).r, 1e-9);
      }
      """;

  private final Memory memory = new Memory(16, true);
  private final Compute look;

  Focus() throws PackException {
    try {
      look = new Compute(Glsl.compile("pack", LOOK, Stage.Role.COMPUTE), 1, 1, 1, 0);
    } catch (Glsl.Failure e) {
      memory.close();
      throw new PackException("focus: " + e.getMessage());
    }
  }

  /** Not inside a render pass. */
  void look(GpuTextureView depth, ByteBuffer values) {
    look.begin(values);
    Compute.read(0, depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    memory.bind(0);
    Compute.dispatch(1, 1, 1);
  }

  /** The depth it saw last, or 0 if there was no time for that yet. */
  float depth() {
    return Float.intBitsToFloat(memory.peek(0));
  }

  @Override
  public void close() {
    look.close();
    memory.close();
  }
}
