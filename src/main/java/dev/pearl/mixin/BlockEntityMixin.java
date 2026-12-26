package dev.pearl.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.pearl.pack.Tags;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes which block entity is being submitted, such as a chest or a sign. */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityMixin {
  @Inject(method = "submit", at = @At("HEAD"))
  private void pearl$start(
      BlockEntityRenderState state,
      PoseStack pose,
      SubmitNodeCollector collector,
      CameraRenderState camera,
      CallbackInfo callback) {
    Tags.blockEntity(((BlockEntityState) state).pearl$state());
  }

  @Inject(method = "submit", at = @At("RETURN"))
  private void pearl$end(CallbackInfo callback) {
    Tags.blockEntity(null);
  }
}
