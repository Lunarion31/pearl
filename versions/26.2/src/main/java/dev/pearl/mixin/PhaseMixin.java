package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.pearl.pack.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/**
 * The game sorts what it draws into solid things and several kinds of see-through ones. Packs want
 * some of them on the other side of their deferred passes, see {@link LateMixin}.
 */
@Mixin(SubmitNodeCollection.class)
abstract class PhaseMixin {
  @Unique
  private static final String PHASE =
      ":Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;";

  @Unique private static final String OWN = "Lnet/minecraft/client/renderer/SubmitNodeCollection;";

  @Shadow @Final public SimpleFeatureRenderPhase translucentCustomGeometry;
  @Shadow @Final public SimpleFeatureRenderPhase afterTerrain;
  @Shadow @Final public SimpleFeatureRenderPhase breakingOverlay;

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
      at = @At(value = "FIELD", target = OWN + "translucentCustomGeometry" + PHASE))
  private SimpleFeatureRenderPhase pearl$lightning(
      SimpleFeatureRenderPhase usual,
      PoseStack pose,
      RenderType type,
      SubmitNodeCollector.CustomGeometryRenderer renderer) {
    boolean bolt = type == RenderTypes.lightning() || type == RenderTypes.dragonRays();
    return bolt && Shaders.separate() ? breakingOverlay : usual;
  }

  @ModifyExpressionValue(
      method = "submitQuadParticleGroup",
      at = @At(value = "FIELD", target = OWN + "solid" + PHASE))
  private SimpleFeatureRenderPhase pearl$solid(SimpleFeatureRenderPhase usual) {
    return switch (Shaders.particles()) {
      case "before" -> translucentCustomGeometry;
      case "after" -> afterTerrain;
      default -> usual;
    };
  }

  @ModifyExpressionValue(
      method = "submitQuadParticleGroup",
      at = @At(value = "FIELD", target = OWN + "afterTerrain" + PHASE))
  private SimpleFeatureRenderPhase pearl$seeThrough(SimpleFeatureRenderPhase usual) {
    return Shaders.particles().equals("before") ? translucentCustomGeometry : usual;
  }
}
