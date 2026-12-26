package dev.metalpearl.mixin;

import dev.metalpearl.Probe;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
abstract class MainMixin {
  @Inject(method = "main", at = @At("HEAD"), cancellable = true)
  private static void metalpearl$start(String[] args, CallbackInfo callback) {
    if (!Boolean.getBoolean("metalpearl.triangle")) {
      return;
    }
    Probe.run();
    callback.cancel();
  }
}
