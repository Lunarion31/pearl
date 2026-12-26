package dev.pearl.mixin;

import dev.pearl.Probe;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
abstract class MainMixin {
  @Inject(method = "main", at = @At("HEAD"), cancellable = true)
  private static void pearl$start(String[] args, CallbackInfo callback) {
    if (!Boolean.getBoolean("pearl.triangle")) {
      return;
    }
    Probe.run();
    callback.cancel();
  }
}
