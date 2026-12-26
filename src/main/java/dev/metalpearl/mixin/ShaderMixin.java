package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the shader pack where the frame is. Without a pack these hooks change nothing. */
@Mixin(GameRenderer.class)
abstract class ShaderMixin {
  @Shadow @Final private GameRenderState gameRenderState;
  @Shadow @Final private RenderTarget mainRenderTarget;

  @ModifyArg(
      method = "renderLevel",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
  private Matrix4f metalpearl$projection(Matrix4f matrix) {
    Shaders.projection(matrix);
    return matrix;
  }

  @Inject(
      method = "renderLevel",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V"))
  private void metalpearl$begin(CallbackInfo callback) {
    Shaders.begin(
        mainRenderTarget, gameRenderState.levelRenderState, gameRenderState.optionsRenderState);
  }

  // Just before the world's depth is cleared for what comes in front of it.
  @Inject(
      method = "render3dHud",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/renderpearl/api/commands/CommandEncoder;clearDepthTexture(Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V"))
  private void metalpearl$world(CallbackInfo callback) {
    Shaders.world(mainRenderTarget);
  }

  @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
  private void metalpearl$hand(CallbackInfo callback) {
    if (Shaders.handDrawn()) callback.cancel();
  }

  @ModifyExpressionValue(
      method = "renderItemInHand",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/GameRenderer;featureRenderDispatcher:Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;"))
  private FeatureRenderDispatcher metalpearl$features(FeatureRenderDispatcher features) {
    return Shaders.features(features);
  }

  @Inject(
      method = "render",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel()V",
              shift = At.Shift.AFTER))
  private void metalpearl$render(CallbackInfo callback) {
    Shaders.render(mainRenderTarget);
  }
}
