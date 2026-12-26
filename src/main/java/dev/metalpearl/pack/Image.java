package dev.metalpearl.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.*;
import dev.metalpearl.*;
import org.joml.*;

/** A texture a pack draws to and reads. */
final class Image implements AutoCloseable {
  private static final int USAGE =
      GpuTexture.USAGE_TEXTURE_BINDING
          | GpuTexture.USAGE_RENDER_ATTACHMENT
          | GpuTexture.USAGE_COPY_DST
          | GpuTexture.USAGE_COPY_SRC;

  final GpuTexture texture;

  /** The full size alone, which is all a pass can draw to. */
  final GpuTextureView view;

  private final GpuTextureView withMipmaps;
  private boolean filled;

  Image(String label, GpuFormat format, int width, int height) {
    this(label, format, width, height, false, false);
  }

  /**
   * @param mipmaps it can have smaller copies
   * @param computed compute programs write it
   */
  Image(
      String label,
      GpuFormat format,
      int width,
      int height,
      boolean mipmaps,
      boolean computed) {
    var device = RenderSystem.getDevice();
    // Whole numbers have nothing between them.
    int levels =
        mipmaps && !Formats.whole(format) ? Integer.SIZE - Integer.numberOfLeadingZeros(java.lang.Math.max(width, height)) : 1;
    int usage = computed ? USAGE | Compute.WRITTEN : USAGE;
    texture = device.createTexture(label, usage, format, width, height, 1, levels);
    view = device.createTextureView(texture, 0, 1);
    withMipmaps = levels > 1 ? device.createTextureView(texture) : view;
  }

  /** Takes over a texture that never changes. */
  Image(GpuTexture texture) {
    this.texture = texture;
    view = Warm.view(texture);
    withMipmaps = view;
  }

  /** Makes the smaller copies from the full size. Not inside a render pass. */
  void fillMipmaps() {
    if (withMipmaps == view) return;
    Warm.mipmaps(texture);
    filled = true;
  }

  /** What to draw to. The smaller copies no longer fit afterwards. */
  GpuTextureView written() {
    filled = false;
    return view;
  }

  /** What to read. It has the smaller copies as long as they fit. */
  GpuTextureView read() {
    return filled ? withMipmaps : view;
  }

  /** Takes over what another image of the same kind holds. Not inside a render pass. */
  void copy(Image from) {
    filled = false;
    RenderSystem.getDevice()
        .createCommandEncoder()
        .copyTextureToTexture(
            from.texture, texture, 0, 0, 0, 0, 0, texture.getWidth(0), texture.getHeight(0));
  }

  void clear(float value) {
    clear(new Vector4f(value));
  }

  void clearDepth(float value) {
    RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(texture, value);
  }

  void clear(Vector4fc value) {
    filled = false;
    RenderSystem.getDevice().createCommandEncoder().clearColorTexture(texture, value);
  }

  @Override
  public void close() {
    if (withMipmaps != view) withMipmaps.close();
    view.close();
    texture.close();
  }
}
