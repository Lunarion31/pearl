package dev.metalpearl.mixin;

import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the moment before water. Packs count all mobs as solid, also those with see-through parts. */
@Mixin(LevelRenderer.class)
abstract class TranslucentMixin {
  @Inject(
      method = "executeClassicTransparency",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucent(Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
              shift = At.Shift.AFTER))
  private void metalpearl$solid(CallbackInfo callback) {
    Shaders.solidDone();
  }
}
