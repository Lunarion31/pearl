package dev.pearl;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.platform.PolygonMode;
import java.util.List;

/**
 * Something to draw with that knows all of its bindings. This version of the game only has names
 * for its own shaders, so packs bring theirs this way. Later versions call it a compiled pipeline.
 */
public interface PackPipeline extends AutoCloseable {
  boolean isClosed();

  @Override
  void close();

  /**
   * @param shaders the vertex or mesh shader and the fragment shader
   * @param subpass what a pass has to look like
   */
  record CreateInfo(
      String name,
      List<SpvModule> shaders,
      List<VertexBuffer> vertexBuffers,
      List<AttribBinding> attribBindings,
      List<Uniform> uniforms,
      int pushConstantsSize,
      DepthStencilState depth,
      PolygonMode polygonMode,
      boolean cull,
      List<ColorState> colorTargetStates,
      PrimitiveTopology primitiveTopology,
      RenderPassLayout.Subpass subpass) {
    public record VertexBuffer(int bufferSlot, int stride, int stepRate) {}

    public record AttribBinding(int bufferSlot, int location, int offset, GpuFormat format) {}

    public record Uniform(String name, int set, int binding, UniformType type, GpuFormat gpuFormat) {}
  }
}
