package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.pearl.mixin.PipelineCacheAccess;
import java.util.*;
import net.minecraft.client.renderer.*;

/** The game's own pipelines, rebuilt so they fit a pass with more buffers. */
final class Originals implements AutoCloseable {
  private final PipelineBuilder builder = new PipelineBuilder(RenderSystem.getDevice());

  /**
   * @param states how each buffer is written
   * @param resources holds the shaders
   */
  CompiledRenderPipeline make(
      RenderPipeline p,
      List<ColorTargetState> states,
      DepthStencilState depth,
      RenderPassLayout layout,
      PipelineCache resources) {
    var copy =
        new RenderPipeline(
            p.getLocation(),
            p.getShaders(),
            Sodium.draws(p) ? plainFog(p.getShaderDefines()) : p.getShaderDefines(),
            p.getBindGroupLayouts().stream()
                .filter(l -> !Sodium.draws(p) || !FOG_LAYOUTS.contains(l))
                .toList(),
            states.toArray(ColorTargetState[]::new),
            depth,
            p.getPolygonMode(),
            p.isCull(),
            p.getVertexFormatBindings().toArray(VertexFormat[]::new),
            p.getPrimitiveTopology(),
            p.pushConstantSize()) {};
    return builder
        .compilePipeline(
            copy, layout.subpass(0), ((PipelineCacheAccess) resources).pearl$shaders())
        .finishCompile();
  }

  // Sodium goes by the player's setting, but the game's better fog is off while a pack is on.
  private static final Set<String> FOG = Set.of("IMPROVED_FOG", "CLOUDS_IN_FOG");
  private static final List<BindGroupLayout> FOG_LAYOUTS =
      List.of(BindGroupLayouts.SKY_SAMPLER, BindGroupLayouts.CLOUDS_SAMPLER);

  private static ShaderDefines plainFog(ShaderDefines defines) {
    var flags = new LinkedHashSet<>(defines.flags());
    flags.removeAll(FOG);
    return new ShaderDefines(defines.values(), flags);
  }

  /** How a pipeline writes the game's picture. */
  static ColorTargetState color(RenderPipeline pipeline) {
    return pipeline.getColorTargetStates().getFirst();
  }

  /** The same with other tests. */
  static DepthStencilState depth(
      DepthStencilState usual, CompareOp test, boolean write, float scale, float constant) {
    return new DepthStencilState(test, write, scale, constant, usual.stencilTest());
  }

  @Override
  public void close() {
    builder.close();
  }
}
