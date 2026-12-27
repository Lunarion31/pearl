package dev.pearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import java.nio.*;
import java.util.*;
import java.util.function.*;
import org.lwjgl.PointerBuffer;

/**
 * The render pass the game draws the world into while a pack is on. It forwards everything to a
 * pass over the pack's buffers, and can stop halfway to let the pack see what is drawn so far. A
 * pack that draws to more buffers than Metal takes at once gets one pass after the other, each over
 * a group of them.
 */
final class WorldPass implements RenderPass {
  /** Stands for a pipeline whose draws are left out. */
  static final CompiledRenderPipeline NOTHING =
      new CompiledRenderPipeline() {
        @Override
        public boolean isClosed() {
          return false;
        }

        @Override
        public void close() {}
      };

  /** Something that was set, and whether it is still there. */
  private record Setting(BooleanSupplier there, Runnable work) {}

  private final IntFunction<RenderPass> reopen;
  private final ToIntFunction<CompiledRenderPipeline> groups;
  private final Map<String, Setting> bound = new LinkedHashMap<>();
  private final Map<String, Setting> state = new LinkedHashMap<>();
  private final List<Runnable> late = new ArrayList<>();
  // What tools call the part of the pass that is being drawn. A pass has to end what it begins.
  private final Deque<Supplier<String>> labels = new ArrayDeque<>();
  private RenderPass pass;
  private int group;
  private boolean split;
  private boolean skip;
  // The pipeline in use draws Sodium's terrain.
  private boolean sodium;
  private String kept;

  /**
   * @param pass is over the first group
   * @param reopen continues over a group
   * @param groups finds the group a pipeline draws to, or null if there is only one
   */
  WorldPass(
      RenderPass pass,
      IntFunction<RenderPass> reopen,
      ToIntFunction<CompiledRenderPipeline> groups) {
    this.pass = pass;
    this.reopen = reopen;
    this.groups = groups;
  }

  /** From now on only the renderer itself sets this uniform. */
  void keep(String name) {
    kept = name;
  }

  /** Takes the place of the pass before, which there is none of in this version. */
  WorldPass after(WorldPass before) {
    return this;
  }

  /** Runs other passes in between, once, and continues with the same textures and buffers. */
  void split(Runnable work) {
    if (split) return;
    split = true;
    leave();
    work.run();
    enter(0);
    if (groups == null) bound.clear();
    late.forEach(Runnable::run);
    late.clear();
  }

  private void leave() {
    labels.forEach(label -> pass.popDebugGroup());
    pass.close();
  }

  private void enter(int group) {
    this.group = group;
    pass = reopen.apply(group);
    labels.forEach(pass::pushDebugGroup);
    again(bound);
  }

  /** Keeps a draw for after the split, if that is still to come. */
  boolean late(Runnable draw) {
    return !split && late.add(draw);
  }

  private static void again(Map<String, Setting> settings) {
    settings.values().removeIf(setting -> !setting.there.getAsBoolean());
    settings.values().forEach(setting -> setting.work.run());
  }

  private void bind(String name, BooleanSupplier there, Runnable work) {
    if (!split || groups != null) bound.put(name, new Setting(there, work));
    work.run();
  }

  private void set(String name, BooleanSupplier there, Runnable work) {
    if (groups != null) state.put(name, new Setting(there, work));
    work.run();
  }

  @Override
  public void setUniform(String name, GpuTextureView view, GpuSampler sampler) {
    bind(
        name,
        () -> view == null || !view.isClosed(),
        () -> pass.setUniform(name, view, sampler));
    if (name.equals("Sampler2")) setUniform("lightmap", view, sampler);
    // Sodium's names for the same two.
    if (name.equals("u_LightTex")) setUniform("Sampler2", view, sampler);
    if (name.equals("u_BlockTex")) setUniform("Sampler0", view, sampler);
    if (!name.equals("Sampler0")) return;
    // The game smooths block textures itself in its terrain shader. Packs expect hard pixels.
    var sharp =
        view != null
                && sampler.getMagFilter() == FilterMode.LINEAR
                && view.texture().getMipLevels() > 1
            ? RenderSystem.getSamplerCache()
                .getSampler(
                    sampler.getAddressModeU(),
                    sampler.getAddressModeV(),
                    FilterMode.NEAREST,
                    FilterMode.NEAREST,
                    true)
            : sampler;
    setUniform("gtexture", view, sharp);
    setUniform("tex", view, sharp);
  }

  @Override
  public void setUniform(String name, GpuTextureView view) {
    bind(name, () -> !view.isClosed(), () -> pass.setUniform(name, view));
  }

  @Override
  public void setUniform(String name, GpuBuffer buffer) {
    bind(name, () -> !buffer.isClosed(), () -> pass.setUniform(name, buffer));
  }

  @Override
  public void setUniform(String name, GpuBufferSlice slice) {
    if (name.equals(kept)) return;
    if (name.equals("u_Globals")) sodium = true;
    bind(name, () -> !slice.buffer().isClosed(), () -> pass.setUniform(name, slice));
  }

  @Override
  public RenderPassLayout layout() {
    return pass.layout();
  }

  @Override
  public RenderPassLayout.Subpass activeSubpass() {
    return pass.activeSubpass();
  }

  @Override
  public void nextSubpass() {
    pass.nextSubpass();
  }

  @Override
  public void pushDebugGroup(Supplier<String> label) {
    labels.addLast(label);
    pass.pushDebugGroup(label);
  }

  @Override
  public void popDebugGroup() {
    labels.pollLast();
    pass.popDebugGroup();
  }

  @Override
  public void writeTimestamp(GpuQueryPool pool, int index) {
    pass.writeTimestamp(pool, index);
  }

  @Override
  public void setPipeline(CompiledRenderPipeline pipeline) {
    sodium = false;
    skip = pipeline == NOTHING;
    if (skip) return;
    int wanted = groups == null ? 0 : groups.applyAsInt(pipeline);
    if (wanted != group) {
      leave();
      enter(wanted);
      again(state);
    }
    pass.setPipeline(pipeline);
  }

  @Override
  public void pushConstants(ByteBuffer data) {
    if (!skip) pass.pushConstants(data);
  }

  @Override
  public void setViewport(int x, int y, int width, int height) {
    set("viewport", () -> true, () -> pass.setViewport(x, y, width, height));
  }

  @Override
  public void enableScissor(int x, int y, int width, int height) {
    set("scissor", () -> true, () -> pass.enableScissor(x, y, width, height));
  }

  @Override
  public void disableScissor() {
    state.remove("scissor");
    pass.disableScissor();
  }

  @Override
  public void setVertexBuffer(int slot, GpuBufferSlice slice) {
    set(
        "corners " + slot,
        () -> !slice.buffer().isClosed(),
        () -> pass.setVertexBuffer(slot, slice));
    // A pack's shader looks at all four corners of a face, so it reads them by itself.
    if (sodium) setUniform("TerrainVertexBuffer", slice);
  }

  @Override
  public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
    set("order", () -> !buffer.isClosed(), () -> pass.setIndexBuffer(buffer, type));
  }

  @Override
  public void drawIndexed(int count, int instances, int first, int base, int firstInstance) {
    if (!skip) pass.drawIndexed(count, instances, first, base, firstInstance);
  }

  @Override
  public void multiDrawIndexed(IntBuffer draws, int a, int b, int c) {
    if (!skip) pass.multiDrawIndexed(draws, a, b, c);
  }

  @Override
  public void multiDrawIndexed(PointerBuffer offsets, IntBuffer counts, IntBuffer bases, int n) {
    if (!skip) pass.multiDrawIndexed(offsets, counts, bases, n);
  }

  @Override
  public void drawIndexedIndirect(GpuBufferSlice commands, int count) {
    if (!skip) pass.drawIndexedIndirect(commands, count);
  }

  @Override
  public <T> void drawMultipleIndexed(
      Collection<Draw<T>> draws, Collection<String> uniforms, T data) {
    if (!skip) pass.drawMultipleIndexed(draws, uniforms, data);
  }

  @Override
  public void draw(int count, int instances, int first, int firstInstance) {
    if (!skip) pass.draw(count, instances, first, firstInstance);
  }

  @Override
  public void multiDraw(IntBuffer draws, int a, int b, int c) {
    if (!skip) pass.multiDraw(draws, a, b, c);
  }

  @Override
  public void multiDraw(IntBuffer firsts, IntBuffer counts, int n) {
    if (!skip) pass.multiDraw(firsts, counts, n);
  }

  @Override
  public void drawIndirect(GpuBufferSlice commands, int count) {
    if (!skip) pass.drawIndirect(commands, count);
  }

  @Override
  public void close() {
    pass.close();
  }
}
