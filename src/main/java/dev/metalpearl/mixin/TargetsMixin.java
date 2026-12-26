package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game never draws to more than five pictures at once and allows no more. Shader packs may ask
 * for eight, which is also what Metal has room for.
 */
@Mixin(RenderPassLayout.Builder.Subpass.class)
abstract class TargetsMixin {
  @ModifyExpressionValue(
      method =
          "withColorAttachment(Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Builder$Attachment;I)Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Builder$Subpass;",
      at = @At(value = "CONSTANT", args = "intValue=4"))
  private int metalpearl$lastTarget(int last) {
    return Math.max(last, 7);
  }
}
