package dev.pearl.pack;

import dev.pearl.PackPass;
import java.util.function.*;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame;

/** Fills the shadow map. The game opens a pass for every kind of thing, see {@link #open}. */
final class SunPass {
  private static Function<Boolean, PackPass> now;

  private SunPass() {}

  /**
   * @param open a pass over the map, which starts empty or goes on
   * @param things mobs and the like. Also those the game calls see-through, which includes every
   *     player's skin. For packs only terrain such as water and stained glass lets light through.
   * @param solid runs between solid and see-through things, or null
   * @param translucent see-through terrain, or null
   */
  static void draw(
      Function<Boolean, PackPass> open,
      Consumer<PackPass> opaque,
      PreparedFrame things,
      Runnable solid,
      Consumer<PackPass> translucent) {
    try (var pass = new WorldPass(open.apply(true), null, null)) {
      opaque.accept(pass);
    }
    now = open;
    try {
      things.executeSolid();
      things.executeTranslucent();
      if (solid != null) solid.run();
      if (translucent == null) return;
      try (var pass = open()) {
        translucent.accept(pass);
      }
    } finally {
      now = null;
    }
  }

  /** Goes on in the map, instead of the pass the game asks for. */
  static PackPass open() {
    return now == null ? null : new WorldPass(now.apply(false), null, null);
  }
}
