package dev.metalpearl.mixin;

import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.feature.*;
import org.spongepowered.asm.mixin.*;

/** Everything submitted for drawing remembers what it belongs to. */
@Pseudo
@Mixin(
    value = {
      ModelFeatureRenderer.Submit.class,
      ItemFeatureRenderer.Submit.class,
      BlockModelFeatureRenderer.Submit.class,
      MovingBlockFeatureRenderer.Submit.class,
      CustomFeatureRenderer.Submit.class
    },
    targets = {
      "net.fabricmc.fabric.api.client.renderer.v1.render.submit.ExtendedItemSubmit",
      "net.fabricmc.fabric.api.client.renderer.v1.render.submit.ExtendedBlockModelSubmit"
    })
abstract class SubmitMixin implements Tags.Tagged {
  @Unique private final int metalpearl$tag = Tags.current();

  @Override
  public int metalpearl$tag() {
    return metalpearl$tag;
  }
}
