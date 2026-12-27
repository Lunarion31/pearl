package dev.pearl.pack;

import com.mojang.renderpearl.api.commands.RenderPass;
import java.util.function.*;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame;

/** Fills the shadow map. This version of the game draws everything into one pass. */
final class SunPass {
  private SunPass() {}

  /**
   * @param open a pass over the map, which starts empty or goes on
   * @param things mobs and the like. Also those the game calls see-through, which includes every
   *     player's skin. For packs only terrain such as water and stained glass lets light through.
   * @param solid runs between solid and see-through things, or null
   * @param translucent see-through terrain, or null
   */
  static void draw(
      Function<Boolean, RenderPass> open,
      Consumer<RenderPass> opaque,
      PreparedFrame things,
      Runnable solid,
      Consumer<RenderPass> translucent) {
    try (var pass = new WorldPass(open.apply(true), group -> open.apply(false), null)) {
      opaque.accept(pass);
      things.executeSolid(pass);
      things.executeTranslucent(pass);
      if (solid != null) pass.split(solid);
      if (translucent != null) translucent.accept(pass);
    }
  }

  /** Mobs come with the pass they are drawn in, so nobody asks for one. */
  static RenderPass open() {
    return null;
  }
}
