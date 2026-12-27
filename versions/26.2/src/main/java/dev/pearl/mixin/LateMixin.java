package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.pearl.pack.Shaders;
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
      "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executePhase(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;)V";

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 1))
  private void pearl$models(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.separate(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 3))
  private void pearl$names(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.separate(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 4))
  private void pearl$texts(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.separate(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 6))
  private void pearl$outlines(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.lateLines(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 7))
  private void pearl$shapes(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.lateLines(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 8))
  private void pearl$items(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, Shaders.separate(), () -> draw.call(frame, phase, context));
  }

  @WrapOperation(
      method = "executeTranslucent",
      at = @At(value = "INVOKE", target = PHASE, ordinal = 9))
  private void pearl$cracks(
      FeatureRenderDispatcher.PreparedFrame frame,
      FeatureRenderPhase<?> phase,
      FeatureFrameContext context,
      Operation<Void> draw) {
    Shaders.late(null, true, () -> draw.call(frame, phase, context));
  }
}
