package dev.pearl.mixin;

import com.mojang.blaze3d.systems.*;
import dev.pearl.Warm;
import dev.pearl.pack.Shaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Points world drawing at the pack's buffers. */
@Mixin(CommandEncoder.class)
abstract class PassMixin {
  @Inject(
      method =
          "createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;",
      at = @At("HEAD"),
      cancellable = true)
  private void pearl$open(
      RenderPassDescriptor descriptor, CallbackInfoReturnable<RenderPass> result) {
    if (!Warm.on()) return;
    var plan = Warm.plan(descriptor);
    var replaced = plan == null ? null : Shaders.open((CommandEncoder) (Object) this, plan);
    if (replaced != null) result.setReturnValue(replaced);
  }
}
