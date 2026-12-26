package dev.metalpearl.mixin;

import dev.metalpearl.pack.Sodium;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sodium starts over at this point when the view distance changes, so packs may ask for it too. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
abstract class SodiumWorldMixin {
  @Inject(
      method =
          "setupTerrain(Lnet/minecraft/client/Camera;Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;Lnet/caffeinemc/mods/sodium/client/util/FogParameters;ZZLorg/joml/Matrix4f;)V",
      at = @At("HEAD"),
      require = 0,
      expect = 0)
  private void metalpearl$sodiumFrame(CallbackInfo callback) {
    Sodium.frame(this);
  }
}
