package dev.metalpearl.mixin;

import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out the water texture in front of the eyes if the pack asks for it. */
@Mixin(ScreenEffectRenderer.class)
abstract class OverlayMixin {
  @Inject(method = "submitWater", at = @At("HEAD"), cancellable = true)
  private static void metalpearl$water(CallbackInfo callback) {
    if (Shaders.hides("underwaterOverlay")) callback.cancel();
  }
}
