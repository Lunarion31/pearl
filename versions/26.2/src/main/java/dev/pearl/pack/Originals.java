package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.CompareOp;
import dev.pearl.*;
import java.util.List;

/** The game's own pipelines, rebuilt so they fit a pass with more buffers. */
final class Originals implements AutoCloseable {
  /**
   * @param states how each buffer is written
   */
  PackPipeline make(
      RenderPipeline p,
      List<ColorState> states,
      DepthStencilState depth,
      RenderPassLayout layout,
      Object resources) {
    var made = Warm.original(p, states, depth);
    return made == null ? WorldPass.NOTHING : made;
  }

  /** How a pipeline writes the game's picture. */
  static ColorTargetState color(RenderPipeline pipeline) {
    return pipeline.getColorTargetStates()[0];
  }

  /** The same with other tests. */
  static DepthStencilState depth(
      DepthStencilState usual, CompareOp test, boolean write, float scale, float constant) {
    return new DepthStencilState(test, write, scale, constant);
  }

  @Override
  public void close() {}
}
