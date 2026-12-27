package dev.pearl.pack;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.*;
import dev.pearl.*;
import java.nio.IntBuffer;
import java.util.*;
import java.util.function.*;
import org.lwjgl.PointerBuffer;

/**
 * One of the many render passes the game draws the world in while a pack is on, over the pack's
 * buffers. A pack that draws to more buffers than Metal takes at once gets one pass after the
 * other, each over a group of them.
 */
final class WorldPass extends PackPass {
  /** Stands for a pipeline whose draws are left out. */
  static final PackPipeline NOTHING =
      new PackPipeline() {
        @Override
        public boolean isClosed() {
          return false;
        }

        @Override
        public void close() {}
      };

  /** What all passes of a frame know together. */
  private static final class Frame {
    final List<Runnable> late = new ArrayList<>();
    boolean split;
  }

  private final IntFunction<PackPass> reopen;
  private final ToIntFunction<PackPipeline> groups;
  private final Map<String, Runnable> settings = new LinkedHashMap<>();
  private Frame frame = new Frame();
  private PackPass pass;
  private int group;
  private boolean skip = true;
  private String kept;

  /**
   * @param pass is over the first group
   * @param reopen continues over a group
   * @param groups finds the group a pipeline draws to, or null if there is only one
   */
  WorldPass(PackPass pass, IntFunction<PackPass> reopen, ToIntFunction<PackPipeline> groups) {
    super(pass);
    this.pass = pass;
    this.reopen = reopen;
    this.groups = groups;
  }

  /** From now on only the renderer itself sets this uniform. */
  void keep(String name) {
    kept = name;
  }

  /** Takes the place of the pass before in this frame, or of none. */
  WorldPass after(WorldPass before) {
    if (before != null) frame = before.frame;
    return this;
  }

  /** Runs other passes, once. This one is closed by now. */
  void split(Runnable work) {
    if (frame.split) return;
    frame.split = true;
    work.run();
    frame.late.forEach(Runnable::run);
    frame.late.clear();
  }

  /** Keeps a draw for after the split, if that is still to come. */
  boolean late(Runnable draw) {
    return !frame.split && frame.late.add(draw);
  }

  private void set(String name, Runnable work) {
    if (groups != null) settings.put(name, work);
    work.run();
  }

  private void bind(String name, GpuTextureView view, GpuSampler sampler) {
    set(name, () -> super.setUniform(name, view, sampler));
  }

  @Override
  public void setUniform(String name, GpuTextureView view, GpuSampler sampler) {
    bind(name, view, sampler);
    if (name.equals("Sampler2")) bind("lightmap", view, sampler);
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
    bind("gtexture", view, sharp);
    bind("tex", view, sharp);
  }

  @Override
  public void setUniform(String name, GpuBuffer buffer) {
    set(name, () -> super.setUniform(name, buffer));
  }

  @Override
  public void setUniform(String name, GpuBufferSlice slice) {
    if (!name.equals(kept)) set(name, () -> super.setUniform(name, slice));
  }

  @Override
  public void setPipeline(RenderPipeline asked) {
    var chosen = Shaders.pipeline(asked, activeSubpass(), Warm.resources());
    setPipeline(chosen == null ? NOTHING : chosen);
  }

  @Override
  public void setPipeline(PackPipeline pipeline) {
    skip = pipeline == NOTHING;
    if (skip) return;
    int wanted = groups == null ? 0 : groups.applyAsInt(pipeline);
    if (wanted != group) {
      pass.close();
      group = wanted;
      pass = reopen.apply(group);
      settings.values().forEach(Runnable::run);
    }
    super.setPipeline(pipeline);
  }

  @Override
  public void setViewport(int x, int y, int width, int height) {
    set("viewport", () -> super.setViewport(x, y, width, height));
  }

  @Override
  public void enableScissor(int x, int y, int width, int height) {
    set("scissor", () -> super.enableScissor(x, y, width, height));
  }

  @Override
  public void disableScissor() {
    settings.remove("scissor");
    super.disableScissor();
  }

  @Override
  public void setVertexBuffer(int slot, GpuBufferSlice slice) {
    set("corners " + slot, () -> super.setVertexBuffer(slot, slice));
  }

  @Override
  public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
    set("order", () -> super.setIndexBuffer(buffer, type));
  }

  @Override
  public void drawIndexed(int count, int instances, int first, int base, int firstInstance) {
    if (!skip) super.drawIndexed(count, instances, first, base, firstInstance);
  }

  @Override
  public void multiDrawIndexed(IntBuffer draws, int instances, int firstInstance, int n) {
    if (!skip) super.multiDrawIndexed(draws, instances, firstInstance, n);
  }

  @Override
  public void multiDrawIndexed(PointerBuffer offsets, IntBuffer counts, IntBuffer bases, int n) {
    if (!skip) super.multiDrawIndexed(offsets, counts, bases, n);
  }

  @Override
  public void drawIndexedIndirect(GpuBufferSlice commands, int count) {
    if (!skip) super.drawIndexedIndirect(commands, count);
  }

  @Override
  public <T> void drawMultipleIndexed(
      Collection<Draw<T>> draws,
      GpuBuffer indices,
      IndexType type,
      Collection<String> uniforms,
      T data) {
    if (!skip) super.drawMultipleIndexed(draws, indices, type, uniforms, data);
  }

  @Override
  public void draw(int count, int instances, int first, int firstInstance) {
    if (!skip) super.draw(count, instances, first, firstInstance);
  }

  @Override
  public void multiDraw(IntBuffer draws, int instances, int firstInstance, int n) {
    if (!skip) super.multiDraw(draws, instances, firstInstance, n);
  }

  @Override
  public void multiDraw(IntBuffer firsts, IntBuffer counts, int n) {
    if (!skip) super.multiDraw(firsts, counts, n);
  }

  @Override
  public void drawIndirect(GpuBufferSlice commands, int count) {
    if (!skip) super.drawIndirect(commands, count);
  }

  @Override
  public void close() {
    super.close();
    pass.close();
  }
}
