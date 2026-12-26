package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.feature.*;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/**
 * Cracks lie on top of a finished block. The deferred passes of a pack may paint over all that is
 * there before them, so these wait. Mobs and text wait only for packs that bring programs of their
 * own for what can be seen through, outlines and debug shapes only if the pack has none for lines.
 */
@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
abstract class LateMixin {
  private static final String PHASE =
      "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executePhase(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;Lcom/mojang/renderpearl/api/commands/RenderPass;)V";

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 1))
  private void metalpearl$models(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.separate(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 2))
  private void metalpearl$names(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.separate(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 3))
  private void metalpearl$texts(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.separate(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 5))
  private void metalpearl$outlines(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.lateLines(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 6))
  private void metalpearl$shapes(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.lateLines(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 7))
  private void metalpearl$items(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, Shaders.separate(), () -> draw.call(frame, phase, context, pass));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 8))
  private void metalpearl$cracks(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      RenderPass pass,
      Operation<Void> draw) {
    Shaders.late(pass, true, () -> draw.call(frame, phase, context, pass));
  }
}
