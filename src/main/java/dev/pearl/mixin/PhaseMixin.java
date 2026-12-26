package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.pearl.pack.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game sorts what it draws into solid things and several kinds of see-through ones. Packs want
 * some of them on the other side of their deferred passes, see {@link LateMixin}.
 */
@Mixin(SubmitNodeCollection.class)
abstract class PhaseMixin {
  @Shadow @Final public SimpleFeatureRenderPhase translucentCustomGeometry;
  @Shadow @Final public SimpleFeatureRenderPhase afterTerrain;
  @Shadow @Final public SimpleFeatureRenderPhase shapeOutlines;
  @Shadow @Final public SimpleFeatureRenderPhase translucentGizmos;
  @Shadow @Final public SimpleFeatureRenderPhase breakingOverlay;

  @ModifyExpressionValue(
      method = {"submitBreakingBlockModel", "submitCrumblingOverlay"},
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;solid:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$cracks(SimpleFeatureRenderPhase usual) {
    return Shaders.defers() ? breakingOverlay : usual;
  }

  @ModifyExpressionValue(
      method = "submitShapeOutline",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;solid:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$outlines(SimpleFeatureRenderPhase usual) {
    return Shaders.lateLines() ? shapeOutlines : usual;
  }

  @ModifyExpressionValue(
      method = "submitGizmoPrimitives",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;solid:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$shapes(SimpleFeatureRenderPhase usual) {
    return Shaders.lateLines() ? translucentGizmos : usual;
  }

  /** Chests and the like go to a program of their own. */
  @ModifyVariable(
      method = {"submitModel", "submitCustomGeometry"},
      at = @At("HEAD"),
      argsOnly = true)
  private RenderType pearl$block(RenderType usual) {
    return BlockEntities.type(usual);
  }

  /** Lightning is a see-through mob to packs, but not to the game. */
  @ModifyExpressionValue(
      method = "submitCustomGeometry",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;translucentCustomGeometry:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$lightning(
      SimpleFeatureRenderPhase usual,
      PoseStack pose,
      RenderType type,
      SubmitNodeCollector.CustomGeometryRenderer renderer) {
    boolean bolt = type == RenderTypes.lightning() || type == RenderTypes.dragonRays();
    return bolt && Shaders.separate() ? breakingOverlay : usual;
  }

  /** Letters without a background count as solid for the game, but they are drawn see-through. */
  @Inject(method = "canRenderAsSolid", at = @At("HEAD"), cancellable = true)
  private static void pearl$text(CallbackInfoReturnable<Boolean> result) {
    if (Shaders.separate()) result.setReturnValue(false);
  }

  @ModifyExpressionValue(
      method = "submitQuadParticleGroup",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;solid:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$solid(SimpleFeatureRenderPhase usual) {
    return switch (Shaders.particles()) {
      case "before" -> translucentCustomGeometry;
      case "after" -> afterTerrain;
      default -> usual;
    };
  }

  @ModifyExpressionValue(
      method = "submitQuadParticleGroup",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/SubmitNodeCollection;afterTerrain:Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;"))
  private SimpleFeatureRenderPhase pearl$seeThrough(SimpleFeatureRenderPhase usual) {
    return Shaders.particles().equals("before") ? translucentCustomGeometry : usual;
  }
}
