package dev.pearl;

import static dev.pearl.Commands.*;
import static dev.pearl.Msl.*;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.glsl.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * One of the game's pipelines or a pack's, with a Metal one for each kind of render pass it is used
 * in.
 */
final class Pipeline implements CompiledRenderPipeline, PackPipeline {
  private record Attribute(int location, int slot, int offset, GpuFormat format) {}

  private record Layout(int slot, int stride, int stepRate) {}

  /** Something the shaders read. */
  record Input(String name, int binding, UniformType type, GpuFormat format) {}

  final String name;
  final boolean cull;
  final PrimitiveTopology shape;
  final DepthStencilState depth;

  /** What its shaders read. */
  final List<Input> inputs = new ArrayList<>();

  /** The vertex buffers it reads. */
  final BitSet buffers = new BitSet();

  /** What a pack's pipeline draws to, or null for the game's own. */
  final RenderPassLayout target;

  private final PolygonMode mode;
  // With nulls for colors it leaves alone.
  private final List<ColorState> colors;
  private final List<Layout> layouts = new ArrayList<>();
  private final List<Attribute> attributes = new ArrayList<>();
  private final ByteBuffer vertex, fragment;
  private final Map<List<GpuFormat>, Long> made = new HashMap<>();
  private boolean closed;

  private Pipeline(
      RenderPipeline info,
      List<ColorState> colors,
      DepthStencilState depth,
      ByteBuffer vertex,
      ByteBuffer fragment) {
    name = info.getLocation().toString();
    cull = info.isCull();
    shape = info.getPrimitiveTopology();
    mode = info.getPolygonMode();
    target = null;
    this.colors = colors;
    this.depth = depth;
    this.vertex = vertex;
    this.fragment = fragment;
  }

  /** One that cannot be used. */
  Pipeline(RenderPipeline info) {
    this(info, List.of(), null, null, null);
  }

  /** The game's shaders, writing other buffers in another way. */
  Pipeline(RenderPipeline info, Pipeline same, List<ColorState> colors, DepthStencilState depth) {
    this(info, colors, depth, same.vertex, same.fragment);
    inputs.addAll(same.inputs);
    buffers.or(same.buffers);
    layouts.addAll(same.layouts);
    attributes.addAll(same.attributes);
  }

  Pipeline(PackPipeline.CreateInfo info) {
    name = info.name();
    cull = info.cull();
    shape = info.primitiveTopology();
    mode = info.polygonMode();
    target = info.subpass().renderPassLayout();
    colors = info.colorTargetStates();
    depth = info.depth();
    vertex = copy(info.shaders().getFirst().spv());
    fragment = copy(info.shaders().getLast().spv());
    if (info.pushConstantsSize() != 0) throw new UnsupportedOperationException("Push constants");
    for (var u : info.uniforms())
      inputs.add(new Input(u.name(), u.binding(), u.type(), u.gpuFormat()));
    for (var b : info.vertexBuffers()) {
      buffers.set(b.bufferSlot());
      // Some shaders only look into the buffer by themselves.
      if (info.attribBindings().stream().anyMatch(a -> a.bufferSlot() == b.bufferSlot()))
        layouts.add(new Layout(b.bufferSlot(), b.stride(), b.stepRate()));
    }
    for (var a : info.attribBindings())
      attributes.add(new Attribute(a.location(), a.bufferSlot(), a.offset(), a.format()));
  }

  static Pipeline of(
      RenderPipeline info, IntermediaryShaderModule first, IntermediaryShaderModule second)
      throws ShaderCompileException {
    var entries = new ArrayList<VulkanBindGroupLayout.Entry>();
    GlslCompiler.addToBindGroup(entries, first, info);
    GlslCompiler.addToBindGroup(entries, second, info);
    var names = new ArrayList<String>();
    var formats = info.getVertexFormatBindings();
    var layouts = new ArrayList<Layout>();
    var attributes = new ArrayList<Attribute>();
    int location = 0;
    for (int slot = 0; slot < formats.length; slot++) {
      if (formats[slot] == null) continue;
      layouts.add(new Layout(slot, formats[slot].getVertexSize(), formats[slot].getStepRate()));
      for (var element : formats[slot].getElements()) {
        names.add(element.name());
        // The game only counts what the shader takes when it hands out locations.
        if (first.inputs().stream().noneMatch(input -> input.name().equals(element.name())))
          continue;
        attributes.add(new Attribute(location++, slot, element.offset(), element.format()));
      }
    }
    first.rebind(names, entries);
    var outputs = first.outputs().stream().map(output -> output.name()).toList();
    second.rebind(outputs, entries);
    // The same count goes wrong between the shaders when the second leaves something out.
    var words = second.spirv().asIntBuffer();
    for (var input : second.inputs())
      words.put(input.locationOffset(), outputs.indexOf(input.name()));
    // Other pipelines bind the same shaders to other places.
    var out =
        new Pipeline(
            info,
            Arrays.stream(info.getColorTargetStates()).map(ColorState::of).toList(),
            info.getDepthStencilState(),
            copy(first.spirv()),
            copy(second.spirv()));
    for (var entry : entries)
      out.inputs.add(
          new Input(
              entry.name(),
              out.inputs.size(),
              switch (entry.type()) {
                case SAMPLED_IMAGE -> UniformType.COMBINED_IMAGE_SAMPLER;
                case UNIFORM_BUFFER -> UniformType.UNIFORM_BUFFER;
                case TEXEL_BUFFER -> UniformType.TEXEL_BUFFER;
              },
              entry.texelBufferFormat()));
    out.layouts.addAll(layouts);
    layouts.forEach(layout -> out.buffers.set(layout.slot));
    out.attributes.addAll(attributes);
    return out;
  }

  private static ByteBuffer copy(ByteBuffer code) {
    return alloc(code.remaining()).put(code.duplicate()).flip();
  }

  public boolean isValid() {
    return vertex != null;
  }

  /**
   * Returns Metal's pipeline for the render pass that is open.
   *
   * @param targets the formats of its colors, with nulls for unused ones, and of its depth
   */
  long bind(List<GpuFormat> targets) {
    var known = made.get(targets);
    if (known != null) return known;
    if (closed) throw new IllegalStateException(name + " is closed");
    try {
      if (mode != PolygonMode.FILL) throw new UnsupportedOperationException("Requires fill mode");
      Metal.command(SHADER, text(vertex, "main", corners(vertex)), 0);
      Metal.command(SHADER, text(fragment, "main", FRAGMENT), 1);
      for (var l : layouts) call(LAYOUT, l.slot, l.stride, l.stepRate);
      for (var a : attributes)
        call(ATTRIBUTE, a.location, a.slot, a.offset, Msl.vertex(a.format));
      for (int slot = 0; slot < Math.max(colors.size(), targets.size() - 1); slot++) {
        var color = slot < colors.size() ? colors.get(slot) : null;
        call(COLOR_TARGET, slot, color == null ? 0 : Integer.reverse(color.writeMask()) >>> 28);
        if (color == null || color.blendFunction().isEmpty()) continue;
        var b = color.blendFunction().get();
        call(
            BLEND,
            blend(b.color().sourceFactor()),
            blend(b.color().destFactor()),
            b.color().op().ordinal(),
            blend(b.alpha().sourceFactor()),
            blend(b.alpha().destFactor()),
            b.alpha().op().ordinal(),
            slot);
      }
      long handle =
          call(
              PIPELINE,
              depth == null ? 7 : new int[] {7, 1, 3, 2, 5, 6, 4, 0}[depth.depthTest().ordinal()],
              depth != null && depth.writeDepth() ? 1 : 0);
      made.put(targets, handle);
      return handle;
    } catch (RuntimeException e) {
      throw new IllegalStateException("Compiling " + name, e);
    }
  }

  /** Gives back Metal's part, on the thread that made it. The next use makes it again. */
  void unbind() {
    made.values().forEach(handle -> call(RELEASE, handle));
    made.clear();
  }

  public boolean isClosed() {
    return closed;
  }

  public void close() {
    unbind();
    closed = true;
  }
}
