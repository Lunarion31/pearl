package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.pearl.pack.BlockEntities;
import java.util.function.*;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Lets {@link BlockEntities} make render types that differ in their pipeline only. */
@Mixin(RenderType.class)
abstract class RenderTypeMixin implements BlockEntities.Marked {
  @Unique private UnaryOperator<RenderPipeline> pearl$swap;
  @Unique private Function<OitStage, RenderPipeline> pearl$pipelines;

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
                  "Lnet/minecraft/client/renderer/rendertype/RenderSetup;pipelineProvider:Ljava/util/function/Function;"))
  private Function<OitStage, RenderPipeline> pearl$own(
      Function<OitStage, RenderPipeline> usual) {
    var swap = pearl$swap;
    if (swap == null) return usual;
    if (pearl$pipelines == null) pearl$pipelines = stage -> swap.apply(usual.apply(stage));
    return pearl$pipelines;
  }
}
