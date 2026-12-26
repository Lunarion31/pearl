package dev.metalpearl.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes which mob is being submitted. */
@Mixin(EntityRenderDispatcher.class)
abstract class EntityMixin {
  @Inject(method = "submit", at = @At("HEAD"))
  private void metalpearl$start(
      EntityRenderState state,
      CameraRenderState camera,
      double x,
      double y,
      double z,
      PoseStack pose,
      SubmitNodeCollector collector,
      CallbackInfo callback) {
    Tags.entity(state.entityType);
  }

  @Inject(method = "submit", at = @At("RETURN"))
  private void metalpearl$end(CallbackInfo callback) {
    Tags.entity(null);
  }
}
