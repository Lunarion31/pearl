package dev.metalpearl.mixin;

import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import dev.metalpearl.pack.Shaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Points world drawing at the pack's buffers. */
@Mixin(FrontendCommandEncoder.class)
abstract class PassMixin {
  @Inject(
      method =
          "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;",
      at = @At("HEAD"),
      cancellable = true)
  private void metalpearl$open(
      RenderPassDescriptor descriptor, CallbackInfoReturnable<RenderPass> result) {
    var replaced = Shaders.open((CommandEncoder) this, descriptor);
    if (replaced != null) result.setReturnValue(replaced);
  }
}
