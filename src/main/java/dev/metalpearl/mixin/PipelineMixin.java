package dev.metalpearl.mixin;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.*;
import dev.metalpearl.pack.Shaders;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hands out the pack's pipelines inside the pack's render pass. */
@Mixin(RenderSystem.class)
abstract class PipelineMixin {
  @Shadow private static PipelineCache currentPipelineCache;

  @Inject(method = "getCompiledPipelineNullable", at = @At("HEAD"), cancellable = true)
  private static void metalpearl$pipeline(
      RenderPipeline pipeline,
      RenderPassLayout.Subpass subpass,
      CallbackInfoReturnable<CompiledRenderPipeline> result) {
    var replaced = Shaders.pipeline(pipeline, subpass, currentPipelineCache);
    if (replaced != null) result.setReturnValue(replaced);
  }
}
