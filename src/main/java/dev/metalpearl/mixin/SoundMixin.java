package dev.metalpearl.mixin;

import com.mojang.blaze3d.audio.DeviceTracker;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps the picture moving while macOS lists its sound devices. The game asks for that list about
 * once a second on another thread. Until it is done, OpenAL holds back the question whether the
 * current device is still there, which the game asks on every tick. So that question waits for the
 * first tick after the list. Only this thread starts lists, so none can begin in between.
 */
@Mixin(SoundEngine.class)
abstract class SoundMixin {
  @Shadow @Final private DeviceTracker deviceTracker;

  @Inject(method = "shouldChangeDevice", at = @At("HEAD"), cancellable = true)
  private void metalpearl$later(CallbackInfoReturnable<Boolean> result) {
    // Safe mode leaves the game as it is.
    if (Boolean.getBoolean("metalpearl.safeMode")) return;
    if (deviceTracker instanceof DeviceTrackerAccess tracker && tracker.metalpearl$listing().get())
      result.setReturnValue(false);
  }
}
