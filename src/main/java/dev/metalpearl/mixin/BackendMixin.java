package dev.metalpearl.mixin;

import com.mojang.renderpearl.api.device.GpuBackend;
import dev.metalpearl.Metal;
import net.minecraft.client.PreferredGraphicsApi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PreferredGraphicsApi.class)
abstract class BackendMixin {
  @Inject(method = "getBackendsToTry", at = @At("HEAD"), cancellable = true)
  private void select(CallbackInfoReturnable<GpuBackend[]> result) {
    // Only the user can choose Minecraft's own renderer. Metal never falls back by itself.
    if (Boolean.getBoolean("metalpearl.safeMode")) return;
    result.setReturnValue(new GpuBackend[] {new Metal()});
  }
}
