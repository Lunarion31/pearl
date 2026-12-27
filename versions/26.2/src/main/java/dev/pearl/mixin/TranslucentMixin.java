package dev.pearl.mixin;

import dev.pearl.pack.Shaders;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the moment before water. Packs count all mobs as solid, also those with see-through parts. */
@Mixin(LevelRenderer.class)
abstract class TranslucentMixin {
  @Inject(
      method = "lambda$addMainPass$0",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucent()V",
              shift = At.Shift.AFTER))
  private void pearl$solid(CallbackInfo callback) {
    Shaders.solidDone();
  }
}
