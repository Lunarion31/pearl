package dev.metalpearl.mixin;

import net.minecraft.client.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ignores the keyboard and mouse so both backends show the same views. */
@Mixin({KeyboardHandler.class, MouseHandler.class})
abstract class TourInput {
  @Inject(
      method = {"keyPress", "charTyped", "onButton", "onScroll", "onMove"},
      at = @At("HEAD"),
      cancellable = true,
      require = 0)
  private void ignore(CallbackInfo ci) {
    ci.cancel();
  }
}
