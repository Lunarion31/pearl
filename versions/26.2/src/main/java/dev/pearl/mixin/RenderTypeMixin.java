package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.pearl.pack.BlockEntities;
import java.util.function.UnaryOperator;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Lets {@link BlockEntities} make render types that differ in their pipeline only. */
@Mixin(RenderType.class)
abstract class RenderTypeMixin implements BlockEntities.Marked {
  @Unique private UnaryOperator<RenderPipeline> pearl$swap;

  @Override
  public void pearl$swap(UnaryOperator<RenderPipeline> pipelines) {
    pearl$swap = pipelines;
  }

  @ModifyExpressionValue(
      method = "prepare",
      at =
          @At(
              value = "FIELD",
              target =
                  "Lnet/minecraft/client/renderer/rendertype/RenderSetup;pipeline:Lcom/mojang/blaze3d/pipeline/RenderPipeline;"))
  private RenderPipeline pearl$own(RenderPipeline usual) {
    return pearl$swap == null ? usual : pearl$swap.apply(usual);
  }
}
