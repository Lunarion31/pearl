package dev.pearl;

import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.*;
import java.util.List;

/** A pass over a pack's buffers. It takes what the game's own do, and what only packs need. */
public class PackPass extends RenderPass {
  private static final Runnable NOTHING = () -> {};

  private final RenderPassLayout layout;

  /** One that others stand behind. */
  protected PackPass(PackPass pass) {
    super(encoder(), Metal.current(), List.of(), NOTHING, area(null));
    layout = pass.layout;
  }

  private PackPass(PassPlan plan) {
    super(encoder(), Metal.current(), List.of(), encoder()::submitRenderPass, area(plan));
    layout = plan.layout();
  }

  /** Starts to draw. Only one pass can be open. */
  public static PackPass open(PassPlan plan) {
    encoder().open(plan, area(plan));
    return new PackPass(plan);
  }

  private static RenderPass.RenderArea area(PassPlan plan) {
    if (plan == null) return encoder().area();
    var view = plan.attachments().getFirst().textureView();
    return new RenderPass.RenderArea(0, 0, view.getWidth(0), view.getHeight(0));
  }

  static Encoder encoder() {
    return Metal.current().encoder();
  }

  public RenderPassLayout layout() {
    return layout;
  }

  public RenderPassLayout.Subpass activeSubpass() {
    return layout.subpass(0);
  }

  public void setPipeline(PackPipeline pipeline) {
    encoder().setPipeline(pipeline);
  }

  public void setUniform(String name, GpuTextureView view, GpuSampler sampler) {
    encoder().bindTexture(name, view, sampler);
  }

  @Override
  public void bindTexture(String name, GpuTextureView view, GpuSampler sampler) {
    setUniform(name, view, sampler);
  }

  public void setViewport(int x, int y, int width, int height) {
    encoder().setViewport(x, y, width, height);
  }
}
