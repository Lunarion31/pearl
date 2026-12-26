package dev.metalpearl.mixin;

import dev.metalpearl.pack.Sodium;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sodium leaves out what the game's fog hides, but packs have fog of their own. */
@Pseudo
@Mixin(
    targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",
    remap = false)
abstract class SodiumFogMixin {
  @Inject(
      method = "getSearchDistance(Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)F",
      at = @At("HEAD"),
      cancellable = true,
      require = 0,
      expect = 0)
  private void metalpearl$sodiumFog(@Coerce Object fog, CallbackInfoReturnable<Float> result) {
    if (Sodium.wide()) result.setReturnValue(Sodium.distance(this));
  }
}
