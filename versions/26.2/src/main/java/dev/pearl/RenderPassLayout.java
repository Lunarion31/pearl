package dev.pearl;

import com.mojang.blaze3d.GpuFormat;
import java.util.*;

/**
 * The formats a pass draws to.
 *
 * @param formats the colors, and the depth at the end if there is one
 */
public record RenderPassLayout(String name, List<GpuFormat> formats) {
  /** Later versions of the game have passes in several parts. Here there is always one. */
  public record Subpass(RenderPassLayout renderPassLayout) {}

  public static RenderPassLayout simple(String name, GpuFormat first, GpuFormat... rest) {
    var formats = new ArrayList<>(List.of(first));
    formats.addAll(List.of(rest));
    return new RenderPassLayout(name, List.copyOf(formats));
  }

  public Subpass subpass(int index) {
    return new Subpass(this);
  }

  boolean hasDepth() {
    return formats.getLast() == GpuFormat.D32_FLOAT;
  }

  /** The formats in the way {@link Pipeline#bind} takes them. */
  List<GpuFormat> targets() {
    if (hasDepth()) return formats;
    var out = new ArrayList<>(formats);
    out.add(null);
    return out;
  }
}
