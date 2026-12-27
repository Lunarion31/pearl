package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.pearl.pack.Shaders;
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
                  "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
  private Matrix4f pearl$projection(Matrix4f matrix) {
    Shaders.projection(matrix);
    return matrix;
  }

  @Inject(
      method = "renderLevel",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
  private void pearl$begin(CallbackInfo callback) {
    Shaders.begin(
        mainRenderTarget, gameRenderState.levelRenderState, gameRenderState.optionsRenderState);
  }

  // Just before the world's depth is cleared for what comes in front of it.
  @Inject(
      method = "renderLevel",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
  private void pearl$world(CallbackInfo callback) {
    Shaders.world(mainRenderTarget);
  }

  @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
  private void pearl$hand(CallbackInfo callback) {
    if (Shaders.handDrawn()) callback.cancel();
  }

  @ModifyExpressionValue(
      method = "renderItemInHand",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/GameRenderer;featureRenderDispatcher:Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;"))
  private FeatureRenderDispatcher pearl$features(FeatureRenderDispatcher features) {
    return Shaders.features(features);
  }

  @Inject(
      method = "render",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V",
              shift = At.Shift.AFTER))
  private void pearl$render(CallbackInfo callback) {
    Shaders.render(mainRenderTarget);
  }
}
