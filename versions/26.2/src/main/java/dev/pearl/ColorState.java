package dev.pearl;

import com.mojang.blaze3d.pipeline.*;
import java.util.Optional;

/** How a pipeline writes one color. The format comes from the pass, unlike in the game's own. */
public record ColorState(Optional<BlendFunction> blendFunction, int writeMask) {
  public static final int WRITE_NONE = ColorTargetState.WRITE_NONE;
  public static final int WRITE_COLOR = ColorTargetState.WRITE_COLOR;
  public static final int WRITE_ALL = ColorTargetState.WRITE_ALL;

  static ColorState of(ColorTargetState state) {
    return state == null ? null : new ColorState(state.blendFunction(), state.writeMask());
  }
}
