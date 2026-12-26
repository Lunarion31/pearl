package dev.metalpearl.mixin;

import dev.metalpearl.pack.Shaders;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out the dark edges of the screen if the pack asks for it. */
@Mixin(Hud.class)
abstract class VignetteMixin {
  @Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true)
  private void metalpearl$vignette(CallbackInfo callback) {
    if (Shaders.hides("vignette")) callback.cancel();
  }
}
