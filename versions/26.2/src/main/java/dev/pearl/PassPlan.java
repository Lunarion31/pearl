package dev.pearl;

import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.*;
import java.util.function.Supplier;
import org.joml.*;

/** What a pass over a pack's buffers draws to. The colors come first, then the depth. */
public record PassPlan(RenderPassLayout layout, List<Attachment> attachments) {
  /**
   * @param load whether what is there counts
   * @param clearValue what to fill it with first, or null
   */
  public record Attachment(
      GpuTextureView textureView, boolean load, boolean store, ClearValue clearValue) {
    public record ClearValue(Vector4fc color, float depth) {}
  }

  public static Builder builder(Supplier<String> label, RenderPassLayout layout) {
    return new Builder(layout, new ArrayList<>());
  }

  /** The same for a pass the game asks for. */
  static PassPlan of(RenderPassDescriptor asked) {
    var out = new ArrayList<Attachment>();
    for (var color : asked.colorAttachments())
      if (color != null)
        out.add(
            new Attachment(
                color.textureView(),
                true,
                true,
                color.clearValue().map(c -> new Attachment.ClearValue(c, 0)).orElse(null)));
    var depth = asked.depthAttachment();
    if (depth != null)
      out.add(
          new Attachment(
              depth.textureView(),
              true,
              true,
              depth.clearValue().isEmpty()
                  ? null
                  : new Attachment.ClearValue(null, (float) depth.clearValue().getAsDouble())));
    return new PassPlan(null, out);
  }

  public record Builder(RenderPassLayout layout, List<Attachment> attachments) {
    public Builder withAttachment(Attachment attachment) {
      attachments.add(attachment);
      return this;
    }

    public Builder withAttachment(GpuTextureView view) {
      return withAttachment(new Attachment(view, true, true, null));
    }

    public Builder withAttachmentDontLoad(GpuTextureView view) {
      return withAttachment(new Attachment(view, false, true, null));
    }

    public Builder withAttachment(GpuTextureView view, Vector4fc clear) {
      return withAttachment(
          new Attachment(view, false, true, new Attachment.ClearValue(clear, 0)));
    }

    public Builder withAttachment(GpuTextureView view, float clear) {
      return withAttachment(
          new Attachment(view, false, true, new Attachment.ClearValue(null, clear)));
    }

    public PassPlan build() {
      return new PassPlan(layout, attachments);
    }
  }
}
